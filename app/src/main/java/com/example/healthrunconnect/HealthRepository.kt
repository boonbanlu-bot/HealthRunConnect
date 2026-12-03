package com.example.healthrunconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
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

    /** ขอทั้งหมด แต่ HR / HRV / VO2max เป็น optional */
    val all = core + setOf(heartRate, hrv, vo2)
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

data class Dashboard(
    val runs: List<RunItem>,          // เฉพาะ 30 วันล่าสุด เรียงใหม่ -> เก่า
    val totalKm: Double,
    val avgBpmDuringRuns: Double?,
    val latestHrv: Reading?,
    val latestVo2: Reading?,
    val today: PeriodSummary,
    val thisMonth: PeriodSummary
)

class HealthRepository(private val context: Context) {

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    fun sdkStatus(): Int =
        HealthConnectClient.getSdkStatus(context, HEALTH_CONNECT_PACKAGE)

    suspend fun grantedPermissions(): Set<String> =
        client.permissionController.getGrantedPermissions()

    suspend fun load(
        granted: Set<String>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Dashboard {
        val last30Start = today.minusDays(WINDOW_DAYS - 1L)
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

        val allRuns = sessions.map { s ->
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
                durationSec = Duration.between(s.startTime, s.endTime).seconds.coerceAtLeast(0),
                avgBpm = if (HeartRateRecord.BPM_AVG in metrics) agg[HeartRateRecord.BPM_AVG] else null
            )
        }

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

        return Dashboard(
            runs = recent,
            totalKm = recent.sumOf { it.km },
            avgBpmDuringRuns = avgBpm,
            latestHrv = latestHrv,
            latestVo2 = latestVo2,
            today = allRuns.filter { it.date == today }.summary(),
            thisMonth = allRuns.filter { !it.date.isBefore(monthStart) }.summary()
        )
    }

    /** อ่านทุกหน้า (pagination) แทนการอ่านแค่หน้าแรก */
    private suspend fun <T : Record> readAll(type: KClass<T>, range: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        var pages = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = range,
                    pageSize = 1000,
                    pageToken = token
                )
            )
            out += response.records
            token = response.pageToken
            pages++
        } while (!token.isNullOrEmpty() && pages < MAX_PAGES)
        return out
    }

    private fun List<RunItem>.summary() = PeriodSummary(size, sumOf { it.km })

    companion object {
        const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
        const val WINDOW_DAYS = 30
        private const val MAX_PAGES = 20
        private val RUNNING_TYPES = setOf(
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        )
    }
}
