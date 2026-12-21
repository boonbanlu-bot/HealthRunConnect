package com.example.healthrunconnect

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("วันนี้", Icons.Filled.Home),
    HISTORY("ประวัติ", Icons.Filled.DateRange),
    PROGRESS("สถิติ", Icons.Filled.Star),
    ALL("ทั้งหมด", Icons.AutoMirrored.Filled.List),
    VO2("VO₂max", Icons.Filled.Favorite)
}

private val THAI_DAYS = listOf("จ.", "อ.", "พ.", "พฤ.", "ศ.", "ส.", "อา.")
private val THAI_MONTHS = listOf(
    "มกราคม", "กุมภาพันธ์", "มีนาคม", "เมษายน", "พฤษภาคม", "มิถุนายน",
    "กรกฎาคม", "สิงหาคม", "กันยายน", "ตุลาคม", "พฤศจิกายน", "ธันวาคม"
)
private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
private const val EMPTY = "—"

@Composable
fun MainScreen(
    state: UiState,
    detail: DetailState?,
    rangeDays: Int,
    account: GoogleAccount?,
    authMessage: String?,
    signingIn: Boolean,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onRangeChange: (Int) -> Unit,
    onOpenActivity: (RunItem) -> Unit,
    onCloseActivity: () -> Unit,
    onRequestRoute: (sessionId: String) -> Unit,
    onClearLocalData: () -> Unit,
    onSaveCsv: (List<RunItem>) -> Unit,
    onSaveJson: (Dashboard) -> Unit,
    onConnect: () -> Unit,
    onRefresh: () -> Unit,
    onShareCsv: (fileName: String, csv: String) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    if (detail != null) {
        BackHandler(onBack = onCloseActivity)
        ActivityDetailScreen(detail, onCloseActivity, onShareCsv, onRequestRoute)
        return
    }
    val data = state.data
    val loading = state.status is Status.Loading
    val rangeText = rangeLabel(rangeDays)

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Header(loading, syncText(state), onRefresh)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(30 to "30 วัน", 90 to "90 วัน", 365 to "1 ปี", 0 to "ทั้งหมด").forEach { (days, label) ->
                    FilterChip(
                        selected = rangeDays == days,
                        onClick = { onRangeChange(days) },
                        label = { Text(label) }
                    )
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { AccountCard(account, authMessage, signingIn, onSignIn, onSignOut) }
                if (state.status !is Status.Ready || state.missingOptionalPermissions) {
                    item { ConnectCard(state, onConnect) }
                }
                when (tab) {
                    Tab.TODAY -> item { TodayTab(data, onOpenActivity, rangeText) }
                    Tab.HISTORY -> {
                        item { SectionTitle("ประวัติการวิ่ง $rangeText") }
                        if (data == null || data.runs.isEmpty()) {
                            item { Text("ยังไม่มีข้อมูลการวิ่ง") }
                        } else {
                            item { PaceTrend(data.runs) }
                            items(data.runs, key = { it.id }) { RunCard(it) { onOpenActivity(it) } }
                        }
                    }
                    Tab.PROGRESS -> item { ProgressTab(data, rangeText) }
                    Tab.ALL -> item { AllDataTab(data?.allData) }
                    Tab.VO2 -> item { Vo2Tab(data?.vo2History, rangeText, onShareCsv) }
                }
                item { SaveToDeviceCard(data, loading, onSaveCsv, onSaveJson) }
                item {
                    TextButton(onClick = onClearLocalData, modifier = Modifier.fillMaxWidth()) {
                        Text("ล้างข้อมูลที่บันทึกในเครื่อง")
                    }
                }
            }

        }
    }
}

@Composable
private fun Header(loading: Boolean, subtitle: String?, onRefresh: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "HealthRun",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onRefresh, enabled = !loading) {
            Icon(Icons.Filled.Refresh, contentDescription = "รีเฟรชข้อมูล")
        }
    }
}

@Composable
private fun AccountCard(
    account: GoogleAccount?,
    message: String?,
    signingIn: Boolean,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            if (account == null) {
                Text("บัญชี", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "เข้าสู่ระบบด้วยบัญชี Google (ไม่บังคับ)",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (message != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = onSignIn, enabled = !signingIn, modifier = Modifier.fillMaxWidth()) {
                    Text(if (signingIn) "กำลังเข้าสู่ระบบ…" else "เข้าสู่ระบบด้วย Google")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            account.name.firstOrNull()?.uppercase() ?: "G",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account.name, fontWeight = FontWeight.Bold)
                        Text(
                            account.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onSignOut) { Text("ออกจากระบบ") }
                }
            }
        }
    }
}

/** บันทึกข้อมูลที่ดึงมาเป็นไฟล์ในเครื่อง (ผู้ใช้เลือกโฟลเดอร์/ชื่อไฟล์เอง) */
@Composable
private fun SaveToDeviceCard(
    data: Dashboard?,
    loading: Boolean,
    onSaveCsv: (List<RunItem>) -> Unit,
    onSaveJson: (Dashboard) -> Unit
) {
    CardColumn {
        Text("บันทึกข้อมูลลงเครื่อง", style = MaterialTheme.typography.titleMedium)
        Text(
            "เลือกตำแหน่งไฟล์เองได้ (เช่น Downloads, Google Drive)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { data?.let { onSaveCsv(it.runs) } },
            enabled = data != null && data.runs.isNotEmpty() && !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("ประวัติการวิ่ง (.csv)") }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { data?.let(onSaveJson) },
            enabled = data != null && !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("ข้อมูลทั้งหมดที่ดึงมา (.json)") }
    }
}

/** ข้อความสถานะการซิงค์ใต้ชื่อแอป เช่น "ซิงค์ล่าสุด 08:46" */
private fun syncText(state: UiState): String? {
    val ms = state.lastSyncMs ?: return null
    val time = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.US))
    return if (state.fromCache) "ข้อมูลที่บันทึกไว้ในเครื่อง • $time • กำลังซิงค์…" else "ซิงค์ล่าสุด $time"
}

@Composable
private fun ConnectCard(state: UiState, onConnect: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (state.status is Status.Ready) {
                    "ยังไม่ได้อนุญาตบางสิทธิ์ (ข้อมูลสุขภาพบางประเภทจะยังไม่แสดง)"
                } else state.status.toText()
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onConnect) { Text("เชื่อมต่อ Health Connect") }
        }
    }
}

@Composable
private fun TodayTab(
    data: Dashboard?,
    onOpen: (RunItem) -> Unit,
    rangeText: String
) {
    val today = LocalDate.now()
    var selectedDay by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    var monthStart by rememberSaveable { mutableStateOf(today.withDayOfMonth(1).toEpochDay()) }
    val month = LocalDate.ofEpochDay(monthStart)
    val selected = LocalDate.ofEpochDay(selectedDay)
    val isCurrentMonth = month == today.withDayOfMonth(1)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // หัวเดือน + ปุ่มเลื่อนเดือน
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { monthStart = month.minusMonths(1).toEpochDay() }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "เดือนก่อนหน้า")
            }
            Text(
                "${THAI_MONTHS[month.monthValue - 1]} ${month.year + 543}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { monthStart = month.plusMonths(1).toEpochDay() },
                enabled = !isCurrentMonth
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "เดือนถัดไป")
            }
        }

        Row(Modifier.fillMaxWidth()) {
            THAI_DAYS.forEach {
                Text(
                    it,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ตารางวันของเดือน (เริ่มวันจันทร์)
        val lead = month.dayOfWeek.value - 1
        val cells: List<LocalDate?> = List(lead) { null } +
            (1..month.lengthOfMonth()).map { month.withDayOfMonth(it) }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (0..6).forEach { i ->
                    val day = week.getOrNull(i)
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val isSelected = day == selected
                        val future = day.isAfter(today)
                        val ran = data?.runs?.any { it.date == day } == true
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = !future) { selectedDay = day.toEpochDay() },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier
                                    .padding(top = 4.dp)
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.onSurface
                                            day == today -> MaterialTheme.colorScheme.surfaceVariant
                                            else -> Color.Transparent
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${day.dayOfMonth}",
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.surface
                                        future -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                            // จุดบอกว่าวันนั้นมีการวิ่ง
                            Box(
                                Modifier
                                    .padding(vertical = 3.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (ran) MaterialTheme.colorScheme.primary else Color.Transparent)
                            )
                        }
                    }
                }
            }
        }

        val dayRuns = data?.runs?.filter { it.date == selected }.orEmpty()
        Text(
            "${selected.dayOfMonth} ${THAI_MONTHS[selected.monthValue - 1]} ${selected.year + 543}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        if (dayRuns.isEmpty()) {
            Text(
                if (data == null) "ยังไม่มีข้อมูล" else "ไม่มีการวิ่งในวันนี้ (แสดงข้อมูล $rangeText)",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            dayRuns.forEach { run -> RunCard(run) { onOpen(run) } }
        }
    }
}

@Composable
private fun ProgressTab(data: Dashboard?, rangeText: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("ระยะทางวิ่งรวม $rangeText", data?.let { fmt(it.totalKm, 2) } ?: EMPTY, "km")
        MetricCard("สรุปวันนี้", data?.today?.text() ?: EMPTY)
        MetricCard("สรุปเดือนนี้", data?.thisMonth?.text() ?: EMPTY)
        MetricCard("Heart Rate (เฉลี่ยขณะวิ่ง)", data?.avgBpmDuringRuns?.let { fmt(it, 0) } ?: EMPTY, "bpm")
        MetricCard(
            "HRV (RMSSD)", data?.latestHrv?.let { fmt(it.value, 1) } ?: EMPTY, "ms",
            caption = data?.latestHrv?.let { "ล่าสุด ${it.date}" }
        )
        MetricCard(
            "VO₂max", data?.latestVo2?.let { fmt(it.value, 1) } ?: EMPTY, "mL/kg/min",
            caption = data?.latestVo2?.let { "ล่าสุด ${it.date}" }
        )
    }
}

@Composable
private fun AllDataTab(all: AllData?) {
    if (all == null) {
        Text("ยังไม่มีข้อมูล กรุณาเชื่อมต่อ Health Connect")
        return
    }
    val withData = all.groups.count { it.count > 0 }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("ข้อมูลทั้งหมด ${rangeLabel(all.windowDays)}")
        Text(
            "มีข้อมูล $withData จาก ${all.groups.size} ประเภทที่อนุญาตแล้ว • แตะการ์ดเพื่อดูรายการ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        all.groups.forEach { MetricGroupCard(it) }
        if (all.notGranted.isNotEmpty()) {
            CardColumn {
                Text("ยังไม่ได้อนุญาต", style = MaterialTheme.typography.titleMedium)
                Text(
                    all.notGranted.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MetricGroupCard(group: MetricGroup) {
    var expanded by rememberSaveable(group.label) { mutableStateOf(false) }
    val canExpand = group.entries.isNotEmpty()
    ElevatedCard(
        Modifier.fillMaxWidth().clickable(enabled = canExpand) { expanded = !expanded }
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    group.label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    (if (group.truncated) "≥ " else "") + "${group.count} รายการ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when {
                group.error != null -> Text(
                    "อ่านไม่สำเร็จ: ${group.error}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                group.entries.isEmpty() -> Text(
                    "ไม่มีข้อมูลในช่วงนี้",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    val latest = group.entries.first()
                    Text(latest.text, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "ล่าสุด ${latest.time.format(DATE_TIME_FMT)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                group.entries.forEach { e ->
                    Text("${e.time.format(DATE_TIME_FMT)} • ${e.text}", style = MaterialTheme.typography.bodyMedium)
                }
                if (group.count > group.entries.size) {
                    Text(
                        "แสดง ${group.entries.size} รายการล่าสุดจากทั้งหมด ${group.count}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable
private fun RunCard(run: RunItem, onClick: () -> Unit) {
    CardColumn(onClick) {
        Text("${run.startedAt.format(DATE_TIME_FMT)} • ${fmt(run.km, 2)} km", fontWeight = FontWeight.Bold)
        Text(
            listOfNotNull(
                formatDuration(run.durationSec),
                formatPace(run.durationSec, run.km),
                run.avgBpm?.let { "$it bpm" }
            ).joinToString(" • "),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MetricCard(title: String, value: String, unit: String = "", caption: String? = null) {
    CardColumn {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            if (unit.isEmpty()) value else "$value $unit",
            style = MaterialTheme.typography.headlineSmall
        )
        if (caption != null) Text(caption, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CardColumn(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

private fun Status.toText(): String = when (this) {
    Status.Idle -> "ยังไม่ได้เชื่อมต่อ Health Connect"
    Status.Loading -> "กำลังอ่านข้อมูล…"
    Status.Ready -> "เชื่อมต่อสำเร็จ"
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

@Composable
private fun ActivityDetailScreen(
    state: DetailState,
    onBack: () -> Unit,
    onShareCsv: (fileName: String, csv: String) -> Unit,
    onRequestRoute: (sessionId: String) -> Unit
) {
    val run = state.run
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                }
                Text(
                    run.startedAt.format(DATE_TIME_FMT),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            when (state) {
                is DetailState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is DetailState.Error -> Text(
                    "อ่านรายละเอียดไม่สำเร็จ: ${state.message ?: "โปรดลองอีกครั้ง"}",
                    modifier = Modifier.padding(16.dp)
                )
                is DetailState.Ready -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) { item { ActivityDetailBody(state.detail, onShareCsv, onRequestRoute) } }
            }
        }
    }
}

@Composable
private fun ActivityDetailBody(
    d: ActivityDetail,
    onShareCsv: (fileName: String, csv: String) -> Unit,
    onRequestRoute: (sessionId: String) -> Unit
) {
    val km = d.km ?: d.run.km.takeIf { it > 0 }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("ระยะเวลา (Duration)", formatDurationHms(d.durationSec))
        MetricCard("พลังงานที่เผาผลาญ (Energy burned)", energyText(d), caption = energyCaption(d))
        MetricCard("ระยะทาง (Distance)", km?.let { fmt(it, 2) } ?: EMPTY, "km")
        MetricCard("ก้าวเดิน (Steps)", d.steps?.toString() ?: EMPTY)
        MetricCard("Pace เฉลี่ย (Avg)", km?.let { formatPace(d.durationSec, it) } ?: EMPTY)
        MetricCard(
            "Heart rate สูงสุด (Max)", d.maxBpm?.toString() ?: EMPTY, "bpm",
            caption = d.avgBpm?.let { "เฉลี่ย $it bpm" }
        )

        MetricCard(
            "VO₂max", d.vo2?.let { fmt(it.value, 1) } ?: EMPTY, "mL/kg/min",
            caption = d.vo2?.let { "วัดเมื่อ ${it.date}" }
        )

        SectionTitle("เส้นทางวิ่ง (GPS)")
        when {
            d.route.size >= 2 -> CardColumn {
                RouteMap(d.route)
                Text(
                    "${d.route.size} พิกัด • วงกลมเขียว = จุดเริ่ม, แดง = จุดจบ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            d.routeConsentRequired -> CardColumn {
                Text("กิจกรรมนี้มีเส้นทาง GPS แต่ต้องอนุญาตให้แอปดูก่อน")
                Spacer(Modifier.height(8.dp))
                Button(onClick = { onRequestRoute(d.run.id) }) { Text("อนุญาตดูเส้นทาง") }
            }
            else -> Text(
                "ไม่มีข้อมูลพิกัด GPS ของกิจกรรมนี้",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionTitle("Pace ตลอดการวิ่ง")
        val pace = d.pace.downsample(500)
        if (pace.size < 2) {
            Text("ไม่มีข้อมูลความเร็วหรือ GPS เพียงพอสำหรับวาดกราฟ", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            CardColumn {
                // แกน Y เก็บเป็นค่าลบของ pace เพื่อให้ช่วงที่เร็วกว่าอยู่ด้านบน
                LineChart(
                    xs = pace.map { it.seconds },
                    ys = pace.map { -it.paceSec },
                    startLabel = "0:00",
                    endLabel = formatDurationHms(d.durationSec),
                    yDigits = 0,
                    yFormat = { formatPaceSec(-it) }
                )
                Text(
                    "pace (นาที:วินาที /km) ตามเวลา • ด้านบน = เร็วกว่า",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionTitle("Heart rate ตลอดการวิ่ง")
        val hr = d.hr.downsample(600)
        if (hr.size < 2) {
            Text("ไม่มีข้อมูลหัวใจเพียงพอสำหรับวาดกราฟ", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val t0 = d.run.startedAt.toInstant()
            val zm = d.zoneMaxBpm?.toDouble()
            val zoneColors = listOf(
                Color(0xFF9CA3AF), Color(0xFF60A5FA), Color(0xFF34D399), Color(0xFFFBBF24), Color(0xFFF87171)
            )
            val cuts = listOf(0.0, 0.6, 0.7, 0.8, 0.9, 10.0)
            CardColumn {
                LineChart(
                    xs = hr.map { java.time.Duration.between(t0, it.time).seconds.toDouble() },
                    ys = hr.map { it.bpm.toDouble() },
                    startLabel = "0:00",
                    endLabel = formatDurationHms(d.durationSec),
                    yDigits = 0,
                    bands = if (zm == null) emptyList() else zoneColors.indices.map {
                        ChartBand(cuts[it] * zm, cuts[it + 1] * zm, zoneColors[it].copy(alpha = 0.18f))
                    }
                )
                Text(
                    "bpm ตามเวลา (${d.hr.size} ตัวอย่าง) • พื้นหลังสีคือโซน Z1–Z5",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionTitle("Heart rate zone")
        val zones = d.zones
        if (zones == null) {
            Text(
                "ไม่มีข้อมูลหัวใจเพียงพอสำหรับคำนวณโซน",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val total = zones.sumOf { it.seconds }.coerceAtLeast(1)
            zones.forEach { z ->
                CardColumn {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(z.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(formatDurationHms(z.seconds))
                    }
                    Text(
                        "${z.range} • ${(z.seconds * 100.0 / total).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { z.seconds.toFloat() / total },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Text(
                "โซนคิดจาก % ของ HR สูงสุด ${d.zoneMaxBpm} bpm (ค่าสูงสุดที่วัดได้ใน 30 วัน) " +
                    "Z1 <60% • Z2 60–70% • Z3 70–80% • Z4 80–90% • Z5 ≥90%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Button(
            onClick = {
                val stamp = d.run.startedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.US))
                onShareCsv("healthrun-activity-$stamp.csv", buildActivityCsv(d))
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Share, contentDescription = null)
            Text("  ส่งต่อเป็นไฟล์ CSV")
        }
    }
}

private fun energyText(d: ActivityDetail): String {
    val kcal = d.activeKcal ?: d.totalKcal ?: return EMPTY
    return "${fmt(kcal, 0)} kcal"
}

private fun energyCaption(d: ActivityDetail): String? = when {
    d.activeKcal != null && d.totalKcal != null -> "Active (รวมทั้งหมด ${fmt(d.totalKcal, 0)} kcal)"
    d.activeKcal != null -> "Active"
    d.totalKcal != null -> "รวมทั้งหมด (ไม่มีค่า Active)"
    else -> null
}

private fun formatDurationHms(sec: Long): String =
    String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60)

@Composable
private fun Vo2Tab(points: List<Vo2Point>?, rangeText: String, onShareCsv: (fileName: String, csv: String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("สรุป VO₂max")
        if (points.isNullOrEmpty()) {
            Text(
                "ยังไม่มีข้อมูล VO₂max ใน $rangeText (หรือยังไม่ได้อนุญาตสิทธิ์)",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }
        val values = points.map { it.value }
        val latest = points.last()
        val first = points.first()
        MetricCard(
            "ล่าสุด", fmt(latest.value, 1), "mL/kg/min",
            caption = "วัดเมื่อ ${latest.time.format(DATE_TIME_FMT)}"
        )
        MetricCard("เฉลี่ย", fmt(values.average(), 1), "mL/kg/min", caption = "จาก ${points.size} ค่า")
        MetricCard(
            "ต่ำสุด – สูงสุด",
            "${fmt(values.min(), 1)} – ${fmt(values.max(), 1)}",
            "mL/kg/min"
        )
        if (points.size >= 2) {
            val diff = latest.value - first.value
            MetricCard(
                "เปลี่ยนแปลง (ค่าแรก → ล่าสุด)",
                (if (diff >= 0) "+" else "") + fmt(diff, 1),
                "mL/kg/min",
                caption = "${first.time.toLocalDate()} → ${latest.time.toLocalDate()}"
            )
        }
        SectionTitle("กราฟ VO₂max")
        if (points.size < 2) {
            Text(
                "มีเพียง 1 ค่า ยังวาดแนวโน้มไม่ได้",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val t0 = first.time.toInstant()
            CardColumn {
                LineChart(
                    xs = points.map { java.time.Duration.between(t0, it.time.toInstant()).seconds.toDouble() },
                    ys = values,
                    startLabel = first.time.toLocalDate().toString(),
                    endLabel = latest.time.toLocalDate().toString(),
                    yDigits = 1,
                    showPoints = true
                )
            }
        }
        SectionTitle("ทุกค่าที่วัดได้")
        points.asReversed().forEach {
            Text("${it.time.format(DATE_TIME_FMT)} • ${fmt(it.value, 1)} mL/kg/min")
        }
        Button(
            onClick = {
                val stamp = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US))
                onShareCsv("healthrun-vo2max-$stamp.csv", buildVo2Csv(points))
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Share, contentDescription = null)
            Text("  ส่งออกเป็นไฟล์ CSV")
        }
    }
}

private fun formatPaceSec(paceSec: Double): String {
    val p = paceSec.roundToInt().coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", p / 60, p % 60)
}

/** กราฟ pace เฉลี่ยของแต่ละการวิ่งในรายการ (เรียงตามเวลา, ด้านบน = เร็วกว่า) */
@Composable
private fun PaceTrend(runs: List<RunItem>) {
    val pts = runs
        .filter { it.km >= 0.05 && it.durationSec > 0 }
        .sortedBy { it.startedAt }
    if (pts.size < 2) return
    val t0 = pts.first().startedAt.toInstant()
    CardColumn {
        Text("Pace เฉลี่ยของแต่ละการวิ่ง", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        LineChart(
            xs = pts.map { java.time.Duration.between(t0, it.startedAt.toInstant()).seconds.toDouble() },
            ys = pts.map { -(it.durationSec / it.km) },
            startLabel = pts.first().date.toString(),
            endLabel = pts.last().date.toString(),
            yDigits = 0,
            showPoints = true,
            yFormat = { formatPaceSec(-it) }
        )
        Text(
            "นาที:วินาที /km ต่อการวิ่งหนึ่งครั้ง • ด้านบน = เร็วกว่า",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
