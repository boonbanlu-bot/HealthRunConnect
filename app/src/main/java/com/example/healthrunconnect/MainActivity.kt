package com.example.healthrunconnect

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.contracts.ExerciseRouteRequestContract
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vm: HealthViewModel by viewModels()

    /** เนื้อหาที่รอเขียนลงไฟล์หลังผู้ใช้เลือกตำแหน่งบันทึก */
    private var pendingExport: String? = null

    private fun writeExport(uri: Uri?) {
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return
        val ok = try {
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
        } catch (_: Exception) {
            false
        }
        Toast.makeText(this, if (ok) "บันทึกไฟล์ลงเครื่องแล้ว" else "บันทึกไฟล์ไม่สำเร็จ", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ไอคอนแถบระบบสีสว่าง ให้เข้ากับธีมมืด
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        // คงการเชื่อมต่อกับ Health Connect ขณะเปิดแอป: รีเฟรชเงียบ ๆ ทุก 2 นาทีเมื่อแอปอยู่หน้าจอ
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    delay(AUTO_REFRESH_MS)
                    vm.refresh(silent = true)
                }
            }
        }
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            val detail by vm.detail.collectAsStateWithLifecycle()
            val rangeDays by vm.rangeDays.collectAsStateWithLifecycle()
            val account by vm.account.collectAsStateWithLifecycle()
            val authMessage by vm.authMessage.collectAsStateWithLifecycle()
            val signingIn by vm.signingIn.collectAsStateWithLifecycle()

            val permissionLauncher = rememberLauncherForActivityResult(
                PermissionController.createRequestPermissionResultContract()
            ) { vm.refresh() }

            val routeLauncher = rememberLauncherForActivityResult(ExerciseRouteRequestContract()) {
                vm.reloadDetail()
            }

            val saveCsvLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("text/csv")
            ) { writeExport(it) }
            val saveJsonLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { writeExport(it) }
            val today = java.time.LocalDate.now()

            AppTheme {
                MainScreen(
                    state = state,
                    detail = detail,
                    rangeDays = rangeDays,
                    account = account,
                    authMessage = authMessage,
                    signingIn = signingIn,
                    onSignIn = { vm.signIn(this@MainActivity) },
                    onSignOut = vm::signOut,
                    onRangeChange = vm::setRange,
                    onOpenActivity = vm::openActivity,
                    onCloseActivity = vm::closeActivity,
                    onClearLocalData = vm::clearLocalData,
                    onSaveCsv = { runs ->
                        // BOM นำหน้าเพื่อให้ Excel เปิดภาษาไทยได้ถูกต้อง
                        pendingExport = "\uFEFF" + buildHistoryCsv(runs)
                        saveCsvLauncher.launch("healthrun-history-$today.csv")
                    },
                    onSaveJson = { dashboard ->
                        pendingExport = LocalStore(applicationContext).exportJson(dashboard)
                        saveJsonLauncher.launch("healthrun-data-$today.json")
                    },
                    onRequestRoute = { sessionId -> routeLauncher.launch(sessionId) },
                    onConnect = {
                        when (vm.sdkStatus()) {
                            HealthConnectClient.SDK_AVAILABLE -> permissionLauncher.launch(HealthPerms.all)
                            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                                openHealthConnectInStore()
                                vm.refresh()
                            }
                            else -> vm.refresh()
                        }
                    },
                    onRefresh = { vm.refresh() },
                    onShareCsv = { name, csv -> shareCsv(name, csv, "ส่งต่อไฟล์ CSV") }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // ผู้ใช้อาจเพิ่ม/เพิกถอนสิทธิ์ใน Health Connect แล้วกลับมาที่แอป
        vm.refresh(silent = true)
    }

    private companion object {
        const val AUTO_REFRESH_MS = 2 * 60 * 1000L
    }

    private fun openHealthConnectInStore() {
        val uri = Uri.parse(
            "market://details?id=${HealthRepository.HEALTH_CONNECT_PACKAGE}&url=healthconnect%3A%2F%2Fonboarding"
        )
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setPackage("com.android.vending")
                    data = uri
                    putExtra("overridePackage", "com.google.android.googlequicksearchbox")
                }
            )
        } catch (_: ActivityNotFoundException) {
            // ไม่มี Play Store บนอุปกรณ์นี้
        }
    }
}
