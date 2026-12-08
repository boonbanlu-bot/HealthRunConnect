package com.example.healthrunconnect

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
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
