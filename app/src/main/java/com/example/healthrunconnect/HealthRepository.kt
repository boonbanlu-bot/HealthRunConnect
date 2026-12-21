package com.example.healthrunconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.reflect.KClass

object HealthPerms {
    val exercise = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val distance = HealthPermission.getReadPermission(DistanceRecord::class)
    val heartRate = HealthPermission.getReadPermission(HeartRateRecord::class)
    val hrv = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
    val vo2 = HealthPermission.getReadPermission(Vo2MaxRecord::class)

    /** จำเป็นต้องมีเพื่อแสดงประวัติการวิ่ง */
    val core = setOf(exercise, distance)

    /** สิทธิ์อ่านข้อมูลทุกประเภทที่แท็บ "ข้อมูลทั้งหมด" ใช้ */
    val extra: Set<String> = ALL_METRICS.map { HealthPermission.getReadPermission(it.type) }.toSet()

    /** อ่านข้อมูลย้อนหลังเกิน 30 วันก่อนวันที่อนุญาตครั้งแรก (ต้องมีเพื่อดูข้อมูลทั้งหมด) */
    val history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

    /** ขอทั้งหมด แต่ทุกอย่างนอกจาก exercise + distance เป็น optional */
    val all = core + setOf(heartRate, hrv, vo2) + extra + history
}

data class RunItem(
    val id: String,
    val startedAt: ZonedDateTime,
    val km: Double,
    val durationSec: Long,
    val avgBpm: Long?
) {
    val date: LocalDate get() = startedAt.toLocalDate()
}

data class PeriodSummary(val runs: Int, val km: Double)
data class Reading(val value: Double, val date: LocalDate)

data class HealthEntry(val time: ZonedDateTime, val text: String)

/** ข้อมูลหนึ่งประเภท: [count] คือจำนวน record ที่อ่านได้, [entries] เก็บเฉพาะล่าสุด [HealthRepository.MAX_ENTRIES] รายการ */
data class MetricGroup(
    val label: String,
    val count: Int,
    val truncated: Boolean,
    val entries: List<HealthEntry>,
    val error: String? = null
)

data class AllData(
    val groups: List<MetricGroup>,      // ประเภทที่ได้รับสิทธิ์ เรียงตามลำดับใน ALL_METRICS
    val notGranted: List<String>,       // ชื่อประเภทที่ยังไม่ได้อนุญาต
    val windowDays: Int
)

data class Vo2Point(val time: ZonedDateTime, val value: Double)

/** ป้ายชื่อช่วงเวลา: 0 = ทั้งหมดที่มีใน Health Connect */
fun rangeLabel(days: Int): String = when (days) {
    0 -> "ทั้งหมดที่มี"
    30 -> "30 วันล่าสุด"
    365 -> "1 ปีล่าสุด"
    else -> "$days วันล่าสุด"
}

data class Dashboard(
    val runs: List<RunItem>,          // ภายในช่วงที่เลือก เรียงใหม่ -> เก่า
    val totalKm: Double,
    val avgBpmDuringRuns: Double?,
    val latestHrv: Reading?,
    val latestVo2: Reading?,
    val today: PeriodSummary,
    val thisMonth: PeriodSummary,
    val allData: AllData,
    val vo2History: List<Vo2Point>,     // ภายในช่วงที่เลือก เรียงเก่า -> ใหม่
    val windowDays: Int                 // 0 = ทั้งหมด
)

class HealthRepository(private val context: Context) {

    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val store = LocalStore(context)

    /** ภาพรวมล่าสุดที่บันทึกไว้ในเครื่อง ใช้แสดงทันทีตอนเปิดแอป */
    suspend fun cachedDashboard(windowDays: Int): CachedDashboard? =
        withContext(Dispatchers.IO) { store.loadDashboard(windowDays, ZoneId.systemDefault()) }

    suspend fun clearLocalData() = withContext(Dispatchers.IO) { store.clear() }

    fun sdkStatus(): Int =
        HealthConnectClient.getSdkStatus(context, HEALTH_CONNECT_PACKAGE)

    suspend fun grantedPermissions(): Set<String> =
        client.permissionController.getGrantedPermissions()

    suspend fun load(
        granted: Set<String>,
        windowDays: Int = WINDOW_DAYS,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Dashboard = coroutineScope { loadInternal(granted, windowDays, today, zone) }

    private suspend fun CoroutineScope.loadInternal(
        granted: Set<String>,
        windowDays: Int,
        today: LocalDate,
        zone: ZoneId
    ): Dashboard {
        // windowDays = 0 คือทั้งหมด (ย้อนหลัง 20 ปี ซึ่งเกินกว่าข้อมูลที่ Health Connect มี)
        val last30Start = if (windowDays <= 0) today.minusYears(20) else today.minusDays(windowDays - 1L)
        val monthStart = today.withDayOfMonth(1)
        // ให้หน้าต่างข้อมูลครอบคลุมทั้ง "30 วันล่าสุด" และ "เดือนนี้" เสมอ
        val windowStart = if (last30Start.isBefore(monthStart)) last30Start else monthStart
        val range = TimeRangeFilter.between(
            windowStart.atStartOfDay(zone).toInstant(),
            Instant.now()
        )

        val sessions = readAll(ExerciseSessionRecord::class, range)
            .filter { it.exerciseType in RUNNING_TYPES }
            .sortedByDescending { it.startTime }

        // aggregate ของ Health Connect จะ dedupe ข้อมูลซ้ำระหว่างแอปต้นทางให้เอง
        val metrics = buildSet<AggregateMetric<*>> {
            add(DistanceRecord.DISTANCE_TOTAL)
            if (HealthPerms.heartRate in granted) add(HeartRateRecord.BPM_AVG)
        }

        // ประวัติที่เคยบันทึกไว้: กิจกรรมที่จบนานแล้วใช้ค่าเดิม ไม่ aggregate ซ้ำ (ข้อมูลใหม่/เพิ่งจบจะอ่านใหม่เสมอ
        // เผื่อนาฬิกาซิงค์ข้อมูลเข้ามาทีหลัง)
        val hrGranted = HealthPerms.heartRate in granted
        val archive = withContext(Dispatchers.IO) { store.loadRuns(hrGranted, zone) }
        val stableBefore = Instant.now().minus(STABLE_AFTER)
        val gate = Semaphore(AGGREGATE_PARALLELISM)

        val allDataJob = async { loadAllData(granted, last30Start, windowDays, zone) }
        val vo2HistoryJob = async {
            if (HealthPerms.vo2 in granted) {
                readPaged(
                    Vo2MaxRecord::class,
                    TimeRangeFilter.between(last30Start.atStartOfDay(zone).toInstant(), Instant.now())
                ).records
                    .sortedBy { it.time }
                    .map { Vo2Point(it.time.atZone(zone), it.vo2MillilitersPerMinuteKilogram) }
            } else emptyList()
        }

        val freshRuns = sessions.map { s ->
            async {
                val cached = archive[s.metadata.id]
                val durationSec = Duration.between(s.startTime, s.endTime).seconds.coerceAtLeast(0)
                if (cached != null && cached.km > 0.0 && cached.durationSec == durationSec &&
                    s.endTime.isBefore(stableBefore)
                ) {
                    cached
                } else gate.withPermit {
                    val agg = client.aggregate(
                        AggregateRequest(
                            metrics = metrics,
                            timeRangeFilter = TimeRangeFilter.between(s.startTime, s.endTime)
                        )
                    )
                    RunItem(
                        id = s.metadata.id,
                        startedAt = s.startTime.atZone(zone),
                        km = agg[DistanceRecord.DISTANCE_TOTAL]?.inKilometers ?: 0.0,
                        durationSec = durationSec,
                        avgBpm = if (HeartRateRecord.BPM_AVG in metrics) agg[HeartRateRecord.BPM_AVG] else null
                    )
                }
            }
        }.awaitAll()

        // บันทึกประวัติสะสมไว้ในเครื่อง (เพิ่ม/อัปเดตตามที่อ่านได้) และเติมกิจกรรมที่ Health Connect ไม่มีแล้ว
        // (เช่น เกินช่วงที่ Health Connect เก็บ) จากที่บันทึกไว้ เฉพาะที่อยู่ในช่วงที่เลือก
        val freshIds = freshRuns.map { it.id }.toSet()
        val windowStartInstant = windowStart.atStartOfDay(zone).toInstant()
        val archivedOnly = archive.values.filter {
            it.id !in freshIds && !it.startedAt.toInstant().isBefore(windowStartInstant)
        }
        val allRuns = (freshRuns + archivedOnly).sortedByDescending { it.startedAt }
        withContext(Dispatchers.IO) { store.saveRuns(archive.values.filter { it.id !in freshIds } + freshRuns, hrGranted) }

        val recent = allRuns.filter { !it.date.isBefore(last30Start) }

        val hrRuns = recent.filter { it.avgBpm != null }
        val hrDuration = hrRuns.sumOf { it.durationSec }
        val avgBpm = if (hrDuration > 0) {
            hrRuns.sumOf { (it.avgBpm ?: 0L) * it.durationSec }.toDouble() / hrDuration
        } else null

        val latestHrv = if (HealthPerms.hrv in granted) {
            client.readRecords(
                ReadRecordsRequest(
                    HeartRateVariabilityRmssdRecord::class,
                    timeRangeFilter = range,
                    ascendingOrder = false,
                    pageSize = 1
                )
            ).records.firstOrNull()?.let {
                Reading(it.heartRateVariabilityMillis, it.time.atZone(zone).toLocalDate())
            }
        } else null

        val latestVo2 = if (HealthPerms.vo2 in granted) {
            client.readRecords(
                ReadRecordsRequest(
                    Vo2MaxRecord::class,
                    timeRangeFilter = range,
                    ascendingOrder = false,
                    pageSize = 1
                )
            ).records.firstOrNull()?.let {
                Reading(it.vo2MillilitersPerMinuteKilogram, it.time.atZone(zone).toLocalDate())
            }
        } else null

        val dashboard = Dashboard(
            runs = recent,
            totalKm = recent.sumOf { it.km },
            avgBpmDuringRuns = avgBpm,
            latestHrv = latestHrv,
            latestVo2 = latestVo2,
            today = allRuns.filter { it.date == today }.summary(),
            thisMonth = allRuns.filter { !it.date.isBefore(monthStart) }.summary(),
            allData = allDataJob.await(),
            vo2History = vo2HistoryJob.await(),
            windowDays = windowDays
        )
        withContext(Dispatchers.IO) { store.saveDashboard(windowDays, dashboard, System.currentTimeMillis()) }
        return dashboard
    }

    /** อ่านข้อมูลทุกประเภทที่ได้รับสิทธิ์ ย้อนหลัง [WINDOW_DAYS] วัน แยก error ต่อประเภท ไม่ให้ประเภทเดียวล้มทั้งหมด */
    private suspend fun loadAllData(granted: Set<String>, from: LocalDate, windowDays: Int, zone: ZoneId): AllData {
        val range = TimeRangeFilter.between(from.atStartOfDay(zone).toInstant(), Instant.now())
        val groups = mutableListOf<MetricGroup>()
        val notGranted = mutableListOf<String>()
        for (spec in ALL_METRICS) {
            if (HealthPermission.getReadPermission(spec.type) !in granted) {
                notGranted += spec.label
                continue
            }
            groups += try {
                @Suppress("UNCHECKED_CAST")
                val paged = readPaged(spec.type as KClass<Record>, range)
                val entries = paged.records
                    .map { r -> spec.describe(r) }
                    .sortedByDescending { it.first }
                    .take(MAX_ENTRIES)
                    .map { (t, text) -> HealthEntry(t.atZone(zone), text) }
                MetricGroup(spec.label, paged.records.size, paged.truncated, entries)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MetricGroup(spec.label, 0, false, emptyList(), e.localizedMessage ?: "อ่านไม่สำเร็จ")
            }
        }
        return AllData(groups, notGranted, windowDays)
    }

    /** รายละเอียดกิจกรรมหนึ่งครั้ง: aggregate ในช่วงเวลาของกิจกรรม + โซนหัวใจจากตัวอย่าง HR */
    suspend fun loadDetail(
        run: RunItem,
        granted: Set<String>,
        zone: ZoneId = ZoneId.systemDefault()
    ): ActivityDetail {
        val start = run.startedAt.toInstant()
        val end = start.plusSeconds(run.durationSec)
        fun has(type: KClass<out Record>) = HealthPermission.getReadPermission(type) in granted

        // กิจกรรมที่จบนานแล้วใช้รายละเอียดที่บันทึกไว้ได้ทันที (เปิดซ้ำไม่ต้องอ่าน HR/GPS ใหม่)
        val permKey = granted.sorted().joinToString(",").hashCode().toString()
        val settled = end.isBefore(Instant.now().minus(STABLE_AFTER))
        if (settled) {
            withContext(Dispatchers.IO) { store.loadDetail(run, permKey) }?.let { return it }
        }

        val metrics = buildSet<AggregateMetric<*>> {
            if (has(DistanceRecord::class)) add(DistanceRecord.DISTANCE_TOTAL)
            if (has(StepsRecord::class)) add(StepsRecord.COUNT_TOTAL)
            if (has(ActiveCaloriesBurnedRecord::class)) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            if (has(TotalCaloriesBurnedRecord::class)) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
            if (has(HeartRateRecord::class)) {
                add(HeartRateRecord.BPM_AVG)
                add(HeartRateRecord.BPM_MAX)
            }
        }
        val agg = if (metrics.isEmpty()) null else client.aggregate(
            AggregateRequest(metrics = metrics, timeRangeFilter = TimeRangeFilter.between(start, end))
        )
        val maxBpm = if (HeartRateRecord.BPM_MAX in metrics) agg?.get(HeartRateRecord.BPM_MAX) else null

        // โซนหัวใจ: ฐาน = ค่าสูงสุดที่เคยวัดได้ใน 30 วันก่อนกิจกรรมถึงปัจจุบัน (ไม่ต่ำกว่าค่าสูงสุดของกิจกรรมนี้)
        var zones: List<ZoneTime>? = null
        var zoneMax: Int? = null
        var hrPoints: List<HrPoint> = emptyList()
        if (maxBpm != null) {
            val refRange = TimeRangeFilter.between(
                run.date.minusDays(WINDOW_DAYS - 1L).atStartOfDay(zone).toInstant(),
                Instant.now()
            )
            val refMax = client.aggregate(
                AggregateRequest(setOf(HeartRateRecord.BPM_MAX), refRange)
            )[HeartRateRecord.BPM_MAX]
            val base = maxOf(maxBpm, refMax ?: 0L).toInt()
            val samples = readPaged(HeartRateRecord::class, TimeRangeFilter.between(start, end))
                .records.flatMap { r -> r.samples.map { it.time to it.beatsPerMinute } }
            hrPoints = samples
                .filter { !it.first.isBefore(start) && !it.first.isAfter(end) }
                .sortedBy { it.first }
                .map { HrPoint(it.first, it.second) }
            if (base > 0 && samples.isNotEmpty()) {
                zones = computeZones(samples, start, end, base)
                zoneMax = base
            }
        }

        val vo2 = if (HealthPerms.vo2 in granted) {
            client.readRecords(
                ReadRecordsRequest(
                    Vo2MaxRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(
                        run.date.minusDays(WINDOW_DAYS - 1L).atStartOfDay(zone).toInstant(),
                        run.date.plusDays(1).atStartOfDay(zone).toInstant()
                    ),
                    ascendingOrder = false,
                    pageSize = 1
                )
            ).records.firstOrNull()?.let {
                Reading(it.vo2MillilitersPerMinuteKilogram, it.time.atZone(zone).toLocalDate())
            }
        } else null

        // เส้นทาง GPS: อาจต้องขออนุญาตรายกิจกรรม (ConsentRequired)
        var route: List<RoutePoint> = emptyList()
        var routeConsent = false
        var routeNote: String? = null
        var routeFailed = false
        try {
            when (val r = client.readRecord(ExerciseSessionRecord::class, run.id).record.exerciseRouteResult) {
                is ExerciseRouteResult.Data -> {
                    route = r.exerciseRoute.route
                        .map { RoutePoint(it.time, it.latitude, it.longitude) }
                        .sortedBy { it.time }
                    if (route.size < 2) routeNote = "Health Connect มีเส้นทางแต่มีพิกัดไม่พอวาดแผนที่ (${route.size} จุด)"
                }
                is ExerciseRouteResult.ConsentRequired -> routeConsent = true
                else -> routeNote = "Health Connect ไม่มีข้อมูลเส้นทาง GPS ของกิจกรรมนี้ " +
                    "(แอปต้นทางอาจไม่ได้บันทึก GPS หรือไม่ได้แชร์เส้นทางเข้า Health Connect)"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            routeFailed = true
            routeNote = "อ่านเส้นทางไม่สำเร็จ: ${e.javaClass.simpleName} ${e.localizedMessage ?: ""}".trim()
        }

        // pace: ใช้ความเร็วจาก Health Connect ก่อน ถ้าไม่มีให้คำนวณจากเส้นทาง GPS
        var pace: List<PacePoint> = emptyList()
        if (has(SpeedRecord::class)) {
            try {
                val speeds = readPaged(SpeedRecord::class, TimeRangeFilter.between(start, end))
                    .records.flatMap { rec -> rec.samples.map { it.time to it.speed.inMetersPerSecond } }
                pace = paceFromSpeed(speeds, start, end)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        if (pace.size < 2 && route.size >= 3) pace = paceFromRoute(route, start)

        val detail = ActivityDetail(
            run = run,
            durationSec = run.durationSec,
            activeKcal = agg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories,
            totalKcal = agg?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories,
            km = agg?.get(DistanceRecord.DISTANCE_TOTAL)?.inKilometers,
            steps = agg?.get(StepsRecord.COUNT_TOTAL),
            avgBpm = if (HeartRateRecord.BPM_AVG in metrics) agg?.get(HeartRateRecord.BPM_AVG) else null,
            maxBpm = maxBpm,
            zones = zones,
            zoneMaxBpm = zoneMax,
            vo2 = vo2,
            hr = hrPoints,
            route = route,
            routeConsentRequired = routeConsent,
            routeNote = routeNote,
            pace = pace
        )
        // ไม่บันทึกกรณีรอผู้ใช้อนุญาตเส้นทาง เพื่อให้เปิดครั้งหน้าแล้วอ่านเส้นทางใหม่ได้
        if (settled && !routeConsent && !routeFailed) withContext(Dispatchers.IO) { store.saveDetail(detail, permKey) }
        return detail
    }

    private class Paged<T>(val records: List<T>, val truncated: Boolean)

    /** อ่านทุกหน้า (pagination) แทนการอ่านแค่หน้าแรก; truncated = true ถ้าถึงเพดาน MAX_PAGES แล้วยังมีข้อมูลเหลือ */
    private suspend fun <T : Record> readPaged(type: KClass<T>, range: TimeRangeFilter): Paged<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        var pages = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = range,
                    ascendingOrder = false,
                    pageSize = 1000,
                    pageToken = token
                )
            )
            out += response.records
            token = response.pageToken
            pages++
        } while (!token.isNullOrEmpty() && pages < MAX_PAGES)
        return Paged(out, truncated = !token.isNullOrEmpty())
    }

    private suspend fun <T : Record> readAll(type: KClass<T>, range: TimeRangeFilter): List<T> =
        readPaged(type, range).records

    private fun List<RunItem>.summary() = PeriodSummary(size, sumOf { it.km })

    companion object {
        const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
        const val WINDOW_DAYS = 30
        /** กิจกรรมที่จบมาเกินเวลานี้ถือว่าข้อมูลนิ่งแล้ว ใช้ค่าที่บันทึกไว้ได้ */
        private val STABLE_AFTER: Duration = Duration.ofHours(6)
        private const val AGGREGATE_PARALLELISM = 4
        private const val MAX_PAGES = 20
        const val MAX_ENTRIES = 100
        private val RUNNING_TYPES = setOf(
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        )
    }
}
