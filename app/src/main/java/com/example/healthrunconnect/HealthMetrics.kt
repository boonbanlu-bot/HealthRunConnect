package com.example.healthrunconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/**
 * นิยามข้อมูลแต่ละประเภทที่แท็บ "ข้อมูลทั้งหมด" อ่านจาก Health Connect
 * [describe] คืนเวลาของ record กับข้อความสรุปค่า (ไม่ประมาณค่าที่ไม่มี)
 */
class MetricSpec(
    val label: String,
    val type: KClass<out Record>,
    val describe: (Record) -> Pair<Instant, String>
)

private inline fun <reified T : Record> metric(
    label: String,
    crossinline describe: (T) -> Pair<Instant, String>
) = MetricSpec(label, T::class) { describe(it as T) }

private fun f(v: Double, digits: Int): String = String.format(Locale.US, "%.${digits}f", v)

private fun dur(d: Duration): String {
    val m = d.toMinutes().coerceAtLeast(0)
    return if (m >= 60) "${m / 60} ชม. ${m % 60} นาที" else "$m นาที"
}

/** ข้อมูลทุกประเภทที่แอปอ่านได้ (ไม่รวมข้อมูลรอบเดือน/เพศสัมพันธ์ โดยตั้งใจ) */
val ALL_METRICS: List<MetricSpec> = listOf(
    metric<ExerciseSessionRecord>("การออกกำลังกายทั้งหมด") {
        val type = ExerciseSessionRecord.EXERCISE_TYPE_INT_TO_STRING_MAP[it.exerciseType]
            ?: "type ${it.exerciseType}"
        val title = it.title?.takeIf { t -> t.isNotBlank() }?.let { t -> " “$t”" } ?: ""
        it.startTime to "$type$title • ${dur(Duration.between(it.startTime, it.endTime))}"
    },
    metric<StepsRecord>("ก้าวเดิน") { it.startTime to "${it.count} ก้าว" },
    metric<DistanceRecord>("ระยะทาง") { it.startTime to "${f(it.distance.inKilometers, 2)} km" },
    metric<ActiveCaloriesBurnedRecord>("แคลอรี่ที่เผาผลาญ (active)") {
        it.startTime to "${f(it.energy.inKilocalories, 0)} kcal"
    },
    metric<TotalCaloriesBurnedRecord>("แคลอรี่ที่เผาผลาญ (รวม)") {
        it.startTime to "${f(it.energy.inKilocalories, 0)} kcal"
    },
    metric<BasalMetabolicRateRecord>("อัตราเผาผลาญพื้นฐาน (BMR)") {
        it.time to "${f(it.basalMetabolicRate.inKilocaloriesPerDay, 0)} kcal/วัน"
    },
    metric<ElevationGainedRecord>("ความสูงที่ไต่ขึ้น") {
        it.startTime to "${f(it.elevation.inMeters, 1)} m"
    },
    metric<FloorsClimbedRecord>("ชั้นที่ขึ้น") { it.startTime to "${f(it.floors, 0)} ชั้น" },
    metric<SpeedRecord>("ความเร็ว") {
        val avg = it.samples.map { s -> s.speed.inKilometersPerHour }.average()
        it.startTime to if (it.samples.isEmpty()) "ไม่มีตัวอย่าง" else "เฉลี่ย ${f(avg, 1)} km/h"
    },
    metric<PowerRecord>("กำลัง (Power)") {
        val avg = it.samples.map { s -> s.power.inWatts }.average()
        it.startTime to if (it.samples.isEmpty()) "ไม่มีตัวอย่าง" else "เฉลี่ย ${f(avg, 0)} W"
    },
    metric<StepsCadenceRecord>("จังหวะก้าว (Cadence)") {
        val avg = it.samples.map { s -> s.rate }.average()
        it.startTime to if (it.samples.isEmpty()) "ไม่มีตัวอย่าง" else "เฉลี่ย ${f(avg, 0)} ก้าว/นาที"
    },
    metric<HeartRateRecord>("อัตราการเต้นหัวใจ") {
        val bpm = it.samples.map { s -> s.beatsPerMinute }
        it.startTime to if (bpm.isEmpty()) "ไม่มีตัวอย่าง"
        else "${bpm.min()}–${bpm.max()} bpm (เฉลี่ย ${f(bpm.average(), 0)}, ${bpm.size} ตัวอย่าง)"
    },
    metric<RestingHeartRateRecord>("หัวใจขณะพัก") { it.time to "${it.beatsPerMinute} bpm" },
    metric<HeartRateVariabilityRmssdRecord>("HRV (RMSSD)") {
        it.time to "${f(it.heartRateVariabilityMillis, 1)} ms"
    },
    metric<Vo2MaxRecord>("VO₂max") {
        it.time to "${f(it.vo2MillilitersPerMinuteKilogram, 1)} mL/kg/min"
    },
    metric<OxygenSaturationRecord>("ออกซิเจนในเลือด (SpO₂)") { it.time to "${f(it.percentage.value, 1)} %" },
    metric<RespiratoryRateRecord>("อัตราการหายใจ") { it.time to "${f(it.rate, 1)} ครั้ง/นาที" },
    metric<BloodPressureRecord>("ความดันโลหิต") {
        it.time to "${it.systolic.inMillimetersOfMercury.roundToInt()}/" +
            "${it.diastolic.inMillimetersOfMercury.roundToInt()} mmHg"
    },
    metric<BloodGlucoseRecord>("น้ำตาลในเลือด") {
        it.time to "${f(it.level.inMillimolesPerLiter, 1)} mmol/L"
    },
    metric<BodyTemperatureRecord>("อุณหภูมิร่างกาย") {
        it.time to "${f(it.temperature.inCelsius, 1)} °C"
    },
    metric<WeightRecord>("น้ำหนัก") { it.time to "${f(it.weight.inKilograms, 1)} kg" },
    metric<HeightRecord>("ส่วนสูง") { it.time to "${f(it.height.inMeters * 100, 1)} cm" },
    metric<BodyFatRecord>("ไขมันในร่างกาย") { it.time to "${f(it.percentage.value, 1)} %" },
    metric<LeanBodyMassRecord>("มวลไร้ไขมัน") { it.time to "${f(it.mass.inKilograms, 1)} kg" },
    metric<BoneMassRecord>("มวลกระดูก") { it.time to "${f(it.mass.inKilograms, 1)} kg" },
    metric<BodyWaterMassRecord>("มวลน้ำในร่างกาย") { it.time to "${f(it.mass.inKilograms, 1)} kg" },
    metric<HydrationRecord>("การดื่มน้ำ") { it.startTime to "${f(it.volume.inLiters, 2)} L" },
    metric<NutritionRecord>("โภชนาการ") {
        val kcal = it.energy?.let { e -> "${f(e.inKilocalories, 0)} kcal" } ?: "ไม่ระบุพลังงาน"
        it.startTime to "${it.name?.takeIf { n -> n.isNotBlank() } ?: "อาหาร"} • $kcal"
    },
    metric<SleepSessionRecord>("การนอนหลับ") {
        val title = it.title?.takeIf { t -> t.isNotBlank() }?.let { t -> " “$t”" } ?: ""
        it.startTime to "นอน ${dur(Duration.between(it.startTime, it.endTime))}$title"
    }
)
