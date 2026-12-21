package com.example.healthrunconnect

import java.time.Duration
import java.time.Instant
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** เวลาที่อยู่ในแต่ละโซนหัวใจ */
data class ZoneTime(val name: String, val range: String, val seconds: Long)

/** ตัวอย่างอัตราการเต้นหัวใจหนึ่งจุด */
data class HrPoint(val time: Instant, val bpm: Long)

/** พิกัด GPS หนึ่งจุดของเส้นทางวิ่ง */
data class RoutePoint(val time: Instant, val lat: Double, val lon: Double)

/** pace หนึ่งจุด: [seconds] = เวลาตั้งแต่เริ่มกิจกรรม, [paceSec] = วินาทีต่อ กม. */
data class PacePoint(val seconds: Double, val paceSec: Double)

/** รายละเอียดของกิจกรรมหนึ่งครั้ง; ค่าที่เป็น null คือไม่มีข้อมูลหรือยังไม่ได้อนุญาตสิทธิ์ (ไม่ประมาณค่า) */
data class ActivityDetail(
    val run: RunItem,
    val durationSec: Long,
    val activeKcal: Double?,
    val totalKcal: Double?,
    val km: Double?,
    val steps: Long?,
    val avgBpm: Long?,
    val maxBpm: Long?,
    val zones: List<ZoneTime>?,
    /** อัตราการเต้นหัวใจสูงสุดที่ใช้เป็นฐานคำนวณโซน */
    val zoneMaxBpm: Int?,
    /** VO₂max ล่าสุด ณ วันของกิจกรรม (หรือก่อนหน้านั้นไม่เกิน 30 วัน) พร้อมวันที่วัด */
    val vo2: Reading?,
    /** ตัวอย่าง HR ตลอดกิจกรรม เรียงตามเวลา (ว่างถ้าไม่มีข้อมูล) */
    val hr: List<HrPoint>,
    /** เส้นทาง GPS (ว่างถ้าไม่มีข้อมูล หรือยังไม่ได้อนุญาต) */
    val route: List<RoutePoint> = emptyList(),
    /** true = มีเส้นทางแต่ต้องให้ผู้ใช้อนุญาตการเข้าถึงเส้นทางของกิจกรรมนี้ก่อน */
    val routeConsentRequired: Boolean = false,
    /** เหตุผลที่ไม่มีเส้นทาง (แสดงให้ผู้ใช้เห็น) */
    val routeNote: String? = null,
    /** pace ตลอดกิจกรรม (ว่างถ้าไม่มีข้อมูลความเร็วหรือ GPS) */
    val pace: List<PacePoint> = emptyList()
)

sealed interface DetailState {
    val run: RunItem
    data class Loading(override val run: RunItem) : DetailState
    data class Ready(val detail: ActivityDetail) : DetailState {
        override val run: RunItem get() = detail.run
    }
    data class Error(override val run: RunItem, val message: String?) : DetailState
}

private const val MAX_SAMPLE_GAP_SEC = 60L
private val ZONE_NAMES = listOf("Z1 ผ่อนคลาย", "Z2 เบา", "Z3 แอโรบิก", "Z4 หนัก", "Z5 สูงสุด")

/**
 * คำนวณเวลาในแต่ละโซนจากตัวอย่างอัตราการเต้นหัวใจ โดยแบ่งเป็น % ของ [maxBpm]:
 * Z1 < 60%, Z2 60–70%, Z3 70–80%, Z4 80–90%, Z5 ≥ 90%
 * ตัวอย่างแต่ละจุดนับเวลาถึงตัวอย่างถัดไป (สูงสุด 60 วินาที) และตัดให้อยู่ในช่วงกิจกรรม
 */
fun computeZones(
    samples: List<Pair<Instant, Long>>,
    start: Instant,
    end: Instant,
    maxBpm: Int
): List<ZoneTime> {
    val secs = LongArray(5)
    val sorted = samples
        .filter { !it.first.isBefore(start) && it.first.isBefore(end) }
        .sortedBy { it.first }
    sorted.forEachIndexed { i, (time, bpm) ->
        val next = sorted.getOrNull(i + 1)?.first ?: end
        val dt = Duration.between(time, next).seconds.coerceIn(0, MAX_SAMPLE_GAP_SEC)
        val pct = bpm.toDouble() / maxBpm
        val zone = when {
            pct < 0.6 -> 0
            pct < 0.7 -> 1
            pct < 0.8 -> 2
            pct < 0.9 -> 3
            else -> 4
        }
        secs[zone] += dt
    }
    fun bpmAt(p: Double) = (maxBpm * p).roundToInt()
    val ranges = listOf(
        "< ${bpmAt(0.6)} bpm",
        "${bpmAt(0.6)}–${bpmAt(0.7) - 1} bpm",
        "${bpmAt(0.7)}–${bpmAt(0.8) - 1} bpm",
        "${bpmAt(0.8)}–${bpmAt(0.9) - 1} bpm",
        "≥ ${bpmAt(0.9)} bpm"
    )
    return ZONE_NAMES.indices.map { ZoneTime(ZONE_NAMES[it], ranges[it], secs[it]) }
}

private const val MIN_PACE_SEC = 120.0   // เร็วกว่า 2:00 /km ถือว่าเป็นค่าผิดปกติ
private const val MAX_PACE_SEC = 1200.0  // ช้ากว่า 20:00 /km ถือว่าหยุดนิ่ง
private const val PACE_SMOOTH = 5

private fun smoothPace(raw: List<PacePoint>): List<PacePoint> {
    if (raw.size < 2) return raw
    val half = PACE_SMOOTH / 2
    return raw.indices.map { i ->
        val from = max(0, i - half)
        val to = min(raw.lastIndex, i + half)
        PacePoint(raw[i].seconds, raw.subList(from, to + 1).map { it.paceSec }.average())
    }
}

/** pace จากตัวอย่างความเร็ว (m/s) ของ Health Connect; ข้ามช่วงที่แทบไม่เคลื่อนที่ */
fun paceFromSpeed(samples: List<Pair<Instant, Double>>, start: Instant, end: Instant): List<PacePoint> {
    val raw = samples
        .filter { !it.first.isBefore(start) && !it.first.isAfter(end) && it.second > 0.0 }
        .sortedBy { it.first }
        .mapNotNull { (t, mps) ->
            val pace = 1000.0 / mps
            if (pace in MIN_PACE_SEC..MAX_PACE_SEC) {
                PacePoint(Duration.between(start, t).toMillis() / 1000.0, pace)
            } else null
        }
    return smoothPace(raw)
}

/** ระยะทางระหว่างสองพิกัดเป็นเมตร (haversine) */
fun distanceMeters(a: RoutePoint, b: RoutePoint): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(h), sqrt(1 - h))
}

/** pace จากเส้นทาง GPS (ใช้เมื่อไม่มีข้อมูลความเร็ว): เทียบจุดห่างกัน ±4 จุดเพื่อลดสัญญาณรบกวน */
fun paceFromRoute(route: List<RoutePoint>, start: Instant): List<PacePoint> {
    if (route.size < 3) return emptyList()
    val k = 4
    val raw = route.indices.mapNotNull { i ->
        val a = route[max(0, i - k)]
        val b = route[min(route.lastIndex, i + k)]
        val dt = Duration.between(a.time, b.time).toMillis() / 1000.0
        val dist = distanceMeters(a, b)
        if (dt <= 0.0 || dist < 1.0) return@mapNotNull null
        val pace = dt / dist * 1000.0
        if (pace in MIN_PACE_SEC..MAX_PACE_SEC) {
            PacePoint(Duration.between(start, route[i].time).toMillis() / 1000.0, pace)
        } else null
    }
    return smoothPace(raw)
}
