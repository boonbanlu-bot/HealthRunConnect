package com.example.healthrunconnect

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private const val DROPBOX_PACKAGE = "com.dropbox.android"
private val CSV_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
private val CSV_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** ประวัติการวิ่งในรูป CSV (ค่าที่ไม่มีจะเว้นว่าง) */
fun buildHistoryCsv(runs: List<RunItem>): String = buildString {
    appendLine("date,start_time,distance_km,duration_sec,pace_per_km,avg_bpm")
    runs.forEach { run ->
        val pace = if (run.km >= 0.05 && run.durationSec > 0) {
            val p = (run.durationSec / run.km).roundToInt()
            String.format(Locale.US, "%d:%02d", p / 60, p % 60)
        } else ""
        appendLine(
            listOf(
                run.startedAt.format(CSV_DATE_FMT),
                run.startedAt.format(CSV_TIME_FMT),
                String.format(Locale.US, "%.2f", run.km),
                run.durationSec.toString(),
                pace,
                run.avgBpm?.toString().orEmpty()
            ).joinToString(",")
        )
    }
}

/** สร้างไฟล์ CSV แล้วส่งเข้าแอป Dropbox ถ้าเปิดไม่ได้ให้เลือกแอปอื่นแทน */
fun Context.saveHistoryToDropbox(runs: List<RunItem>) {
    val dir = File(cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, "healthrun-history-${LocalDate.now().format(CSV_DATE_FMT)}.csv")
    file.writeText(buildHistoryCsv(runs))
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)

    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        startActivity(Intent(send).setPackage(DROPBOX_PACKAGE))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent.createChooser(send, "บันทึกประวัติการวิ่ง"))
    }
}

private fun n(v: Double?, digits: Int): String =
    v?.let { String.format(Locale.US, "%.${digits}f", it) }.orEmpty()

/** CSV ของกิจกรรมหนึ่งครั้ง: ตารางสรุป (metric,value) ตามด้วยตาราง HR ตลอดช่วง (time,elapsed_sec,bpm) ค่าที่ไม่มีเว้นว่าง */
fun buildActivityCsv(d: ActivityDetail, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
    val start = d.run.startedAt
    val km = d.km ?: d.run.km.takeIf { it > 0 }
    val pace = km?.takeIf { it >= 0.05 && d.durationSec > 0 }?.let {
        val p = (d.durationSec / it).roundToInt()
        String.format(Locale.US, "%d:%02d", p / 60, p % 60)
    }.orEmpty()
    appendLine("metric,value")
    appendLine("start,${start.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)}")
    appendLine("duration_sec,${d.durationSec}")
    appendLine("distance_km,${n(km, 2)}")
    appendLine("energy_active_kcal,${n(d.activeKcal, 0)}")
    appendLine("energy_total_kcal,${n(d.totalKcal, 0)}")
    appendLine("steps,${d.steps?.toString().orEmpty()}")
    appendLine("avg_pace_per_km,$pace")
    appendLine("avg_bpm,${d.avgBpm?.toString().orEmpty()}")
    appendLine("max_bpm,${d.maxBpm?.toString().orEmpty()}")
    appendLine("vo2max_ml_kg_min,${n(d.vo2?.value, 1)}")
    appendLine("vo2max_date,${d.vo2?.date?.toString().orEmpty()}")
    appendLine("zone_reference_max_bpm,${d.zoneMaxBpm?.toString().orEmpty()}")
    d.zones?.forEachIndexed { i, z -> appendLine("zone_${i + 1}_sec,${z.seconds}") }
    appendLine()
    appendLine("time,elapsed_sec,bpm")
    d.hr.forEach { p ->
        val t = p.time.atZone(zone)
        appendLine(
            "${t.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)}," +
                "${Duration.between(start.toInstant(), p.time).seconds},${p.bpm}"
        )
    }
}

fun buildVo2Csv(points: List<Vo2Point>): String = buildString {
    appendLine("time,vo2max_ml_kg_min")
    points.forEach {
        appendLine("${it.time.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)},${n(it.value, 1)}")
    }
}

/** เขียนไฟล์ CSV ลง cache แล้วเปิดหน้าต่างเลือกแอปปลายทางเพื่อส่งต่อ */
fun Context.shareCsv(fileName: String, csv: String, chooserTitle: String) {
    val dir = File(cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, fileName)
    file.writeText(csv)
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(send, chooserTitle))
}
