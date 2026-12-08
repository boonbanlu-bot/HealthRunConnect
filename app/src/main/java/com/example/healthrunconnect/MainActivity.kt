package com.example.healthrunconnect

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val vm: HealthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()

            val permissionLauncher = rememberLauncherForActivityResult(
                PermissionController.createRequestPermissionResultContract()
            ) { vm.refresh() }

            AppTheme {
                DashboardScreen(
                    state = state,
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
                    onRefresh = vm::refresh,
                    onShare = { shareToChatGpt(buildChatGptPrompt(it)) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // ผู้ใช้อาจเพิ่ม/เพิกถอนสิทธิ์ใน Health Connect แล้วกลับมาที่แอป
        vm.refresh()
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

private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
private const val EMPTY = "—"

@Composable
private fun DashboardScreen(
    state: UiState,
    onConnect: () -> Unit,
    onRefresh: () -> Unit,
    onShare: (Dashboard) -> Unit
) {
    val data = state.data
    val loading = state.status is Status.Loading

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("HealthRun Connect", style = MaterialTheme.typography.headlineMedium)
                Text("Running & Health Dashboard", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
                    Text("เชื่อมต่อ Health Connect")
                }
                OutlinedButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text("รีเฟรชข้อมูล")
                }
                OutlinedButton(
                    onClick = { data?.let(onShare) },
                    enabled = data != null && !loading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ส่งไป ChatGPT")
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(state.status.toText(), style = MaterialTheme.typography.bodySmall)
                if (state.missingOptionalPermissions) {
                    Text(
                        "ยังไม่ได้อนุญาตบางสิทธิ์ (Heart Rate / HRV / VO₂max) ข้อมูลส่วนนั้นจะแสดงเป็น —",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item { MetricCard("Heart Rate (เฉลี่ยขณะวิ่ง)", data?.avgBpmDuringRuns?.let { fmt(it, 0) } ?: EMPTY, "bpm") }
            item {
                MetricCard(
                    "HRV (RMSSD)", data?.latestHrv?.let { fmt(it.value, 1) } ?: EMPTY, "ms",
                    caption = data?.latestHrv?.let { "ล่าสุด ${it.date}" }
                )
            }
            item {
                MetricCard(
                    "VO₂max", data?.latestVo2?.let { fmt(it.value, 1) } ?: EMPTY, "mL/kg/min",
                    caption = data?.latestVo2?.let { "ล่าสุด ${it.date}" }
                )
            }
            item { MetricCard("ระยะทางวิ่งรวม 30 วัน", data?.let { fmt(it.totalKm, 2) } ?: EMPTY, "km") }
            item { MetricCard("สรุปวันนี้", data?.today?.text() ?: EMPTY, "") }
            item { MetricCard("สรุปเดือนนี้", data?.thisMonth?.text() ?: EMPTY, "") }

            item { Text("ประวัติการวิ่ง 30 วันล่าสุด", style = MaterialTheme.typography.titleLarge) }

            if (data == null || data.runs.isEmpty()) {
                item { Text("ยังไม่มีข้อมูลการวิ่ง หรือยังไม่ได้อนุญาตสิทธิ์") }
            } else {
                items(data.runs, key = { it.id }) { run ->
                    ListItem(
                        headlineContent = {
                            Text("${run.startedAt.format(DATE_TIME_FMT)} • ${fmt(run.km, 2)} km")
                        },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    formatDuration(run.durationSec),
                                    formatPace(run.durationSec, run.km),
                                    run.avgBpm?.let { "$it bpm" }
                                ).joinToString(" • ")
                            )
                        }
                    )
                }
            }

            item {
                Text(
                    "หมายเหตุ: ข้อมูลจะแสดงตามที่แอปต้นทางบันทึกลง Health Connect และสิทธิ์ที่อนุญาต",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, unit: String, caption: String? = null) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineMedium)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(unit, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (caption != null) Text(caption, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun Status.toText(): String = when (this) {
    Status.Idle -> "ยังไม่ได้เชื่อมต่อ Health Connect"
    Status.Loading -> "กำลังอ่านข้อมูล…"
    Status.Ready -> "เชื่อมต่อสำเร็จ • อ่านข้อมูลย้อนหลัง 30 วัน"
    Status.ProviderMissing -> "ไม่พบ Health Connect หรือยังไม่พร้อมใช้งานบนอุปกรณ์นี้"
    Status.UpdateRequired -> "ต้องอัปเดต Health Connect ก่อนใช้งาน"
    Status.PermissionNeeded -> "กรุณาอนุญาตสิทธิ์อ่านข้อมูลการวิ่งและระยะทาง"
    is Status.Error -> "อ่านข้อมูลไม่สำเร็จ: ${message ?: "โปรดลองอีกครั้ง"}"
}

private fun PeriodSummary.text() = "$runs ครั้ง • ${fmt(km, 2)} km"

private fun fmt(v: Double, digits: Int): String = String.format(Locale.US, "%.${digits}f", v)

private fun formatDuration(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return if (h > 0) "$h ชม. $m นาที" else "$m นาที"
}

/** pace แบบ นาที:วินาที ต่อ กม. เช่น 5:42 /km */
private fun formatPace(durationSec: Long, km: Double): String? {
    if (km < 0.05 || durationSec <= 0) return null
    val p = (durationSec / km).roundToInt()
    return String.format(Locale.US, "%d:%02d /km", p / 60, p % 60)
}
