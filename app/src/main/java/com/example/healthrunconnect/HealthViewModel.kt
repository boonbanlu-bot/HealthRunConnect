package com.example.healthrunconnect

import android.app.Application
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Status {
    data object Idle : Status
    data object Loading : Status
    data object Ready : Status
    data object ProviderMissing : Status
    data object UpdateRequired : Status
    data object PermissionNeeded : Status
    data class Error(val message: String?) : Status
}

data class UiState(
    val status: Status = Status.Idle,
    val data: Dashboard? = null,
    val missingOptionalPermissions: Boolean = false,
    /** เวลาที่ซิงค์ข้อมูลล่าสุด (epoch ms) */
    val lastSyncMs: Long? = null,
    /** true = กำลังแสดงข้อมูลที่บันทึกไว้ในเครื่อง รอซิงค์ใหม่จาก Health Connect */
    val fromCache: Boolean = false
)

class HealthViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = HealthRepository(app)
    private val auth = GoogleAuth(app)

    private val _account = MutableStateFlow(auth.savedAccount())
    /** บัญชี Google ที่ล็อกอินอยู่ (null = ยังไม่ล็อกอิน) */
    val account: StateFlow<GoogleAccount?> = _account.asStateFlow()
    private val _authMessage = MutableStateFlow<String?>(null)
    val authMessage: StateFlow<String?> = _authMessage.asStateFlow()
    private val _signingIn = MutableStateFlow(false)
    val signingIn: StateFlow<Boolean> = _signingIn.asStateFlow()

    fun signIn(activityContext: android.content.Context) {
        if (_signingIn.value) return
        _signingIn.value = true
        _authMessage.value = null
        viewModelScope.launch {
            when (val r = auth.signIn(activityContext)) {
                is SignInResult.Success -> _account.value = r.account
                SignInResult.Cancelled -> Unit
                is SignInResult.Failure -> _authMessage.value = r.message
            }
            _signingIn.value = false
        }
    }

    fun signOut() {
        viewModelScope.launch {
            auth.signOut()
            _account.value = null
            _authMessage.value = null
        }
    }
    private val prefs = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
    private val _rangeDays = MutableStateFlow(prefs.getInt(KEY_RANGE, HealthRepository.WINDOW_DAYS))
    /** ช่วงข้อมูลที่แสดง (วัน), 0 = ทั้งหมด */
    val rangeDays: StateFlow<Int> = _rangeDays.asStateFlow()

    fun setRange(days: Int) {
        if (days == _rangeDays.value) return
        _rangeDays.value = days
        prefs.edit().putInt(KEY_RANGE, days).apply()
        viewModelScope.launch {
            // แสดงข้อมูลที่บันทึกไว้ของช่วงใหม่ทันที แล้วซิงค์ทับ
            repo.cachedDashboard(days)?.let { c ->
                _state.update { it.copy(data = c.dashboard, lastSyncMs = c.savedAtMs, fromCache = true) }
            }
            refresh()
        }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null

    private val _detail = MutableStateFlow<DetailState?>(null)
    val detail: StateFlow<DetailState?> = _detail.asStateFlow()
    private var detailJob: Job? = null

    fun sdkStatus(): Int = repo.sdkStatus()

    init {
        // แสดงข้อมูลที่บันทึกไว้ในเครื่องทันที แล้วให้ refresh() ซิงค์ข้อมูลใหม่ทับ
        viewModelScope.launch {
            val cached = repo.cachedDashboard(_rangeDays.value) ?: return@launch
            _state.update {
                if (it.data != null || (it.status !is Status.Idle && it.status !is Status.Loading)) it
                else it.copy(
                    status = if (it.status is Status.Loading) it.status else Status.Ready,
                    data = cached.dashboard,
                    lastSyncMs = cached.savedAtMs,
                    fromCache = true
                )
            }
        }
    }

    /** ลบข้อมูลที่บันทึกไว้ในเครื่อง (ไม่กระทบข้อมูลใน Health Connect) */
    fun clearLocalData() {
        viewModelScope.launch {
            repo.clearLocalData()
            _state.update { it.copy(fromCache = false, lastSyncMs = null) }
            refresh()
        }
    }

    fun openActivity(run: RunItem) {
        detailJob?.cancel()
        _detail.value = DetailState.Loading(run)
        detailJob = viewModelScope.launch {
            try {
                _detail.value = DetailState.Ready(repo.loadDetail(run, repo.grantedPermissions()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _detail.value = DetailState.Error(run, e.localizedMessage)
            }
        }
    }

    /** โหลดรายละเอียดกิจกรรมที่เปิดอยู่ใหม่ (เช่น หลังผู้ใช้อนุญาตให้ดูเส้นทาง) */
    fun reloadDetail() {
        _detail.value?.run?.let { openActivity(it) }
    }

    fun closeActivity() {
        detailJob?.cancel()
        _detail.value = null
    }

    /**
     * โหลดข้อมูลใหม่จาก Health Connect
     * silent = true (ใช้ตอนรีเฟรชอัตโนมัติ): ไม่แสดงแถบโหลด, ไม่ยกเลิกงานที่กำลังโหลดอยู่,
     * และถ้าอ่านพลาดชั่วคราวจะคงข้อมูลเดิมไว้บนหน้าจอ แทนที่จะขึ้นข้อผิดพลาด
     */
    fun refresh(silent: Boolean = false) {
        if (silent && job?.isActive == true) return
        job?.cancel()
        job = viewModelScope.launch {
            val keep = if (silent) _state.value.data else null
            when (repo.sdkStatus()) {
                HealthConnectClient.SDK_AVAILABLE -> Unit
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                    _state.value = UiState(Status.UpdateRequired)
                    return@launch
                }
                else -> {
                    _state.value = UiState(Status.ProviderMissing)
                    return@launch
                }
            }

            if (keep == null) _state.update { it.copy(status = Status.Loading) }
            try {
                val granted = repo.grantedPermissions()
                if (!granted.containsAll(HealthPerms.core)) {
                    _state.value = UiState(Status.PermissionNeeded)
                    return@launch
                }
                val data = repo.load(granted, _rangeDays.value)
                _state.value = UiState(
                    status = Status.Ready,
                    data = data,
                    missingOptionalPermissions = !granted.containsAll(HealthPerms.all),
                    lastSyncMs = System.currentTimeMillis(),
                    fromCache = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // รีเฟรชอัตโนมัติพลาด: คงข้อมูลเดิมไว้ รอรอบถัดไป
                if (keep == null) _state.update { it.copy(status = Status.Error(e.localizedMessage)) }
            }
        }
    }
}

private const val KEY_RANGE = "range_days"
