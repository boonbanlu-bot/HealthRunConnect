package com.example.healthrunconnect

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/** เวลาที่อยู่ในแต่ละโซนหัวใจ */
data class ZoneTime(val name: String, val range: String, val seconds: Long)

/** ตัวอย่างอัตราการเต้นหัวใจหนึ่งจุด */
data class HrPoint(val time: Instant, val bpm: Long)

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
    val hr: List<HrPoint>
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
