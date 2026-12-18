package com.example.healthrunconnect

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val CHATGPT_PACKAGE = "com.openai.chatgpt"
private val SHARE_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

val SUMMARY_REQUEST = """
    ช่วยอ่านข้อมูลการวิ่งของฉันด้านล่าง แล้วสรุปผลตามหัวข้อนี้
    1. ภาพรวม: จำนวนครั้ง ระยะทางรวม และความสม่ำเสมอ
    2. แนวโน้ม pace และอัตราการเต้นหัวใจ
    3. สภาพร่างกายจาก HRV และ VO2max
    4. ข้อควรระวัง และแผนซ้อม 7 วันข้างหน้า
""".trimIndent()

/** สร้างข้อความสรุปข้อมูล + คำถาม สำหรับส่งให้ ChatGPT (ไม่ประมาณค่าที่ไม่มี) */
fun buildChatGptPrompt(data: Dashboard, request: String = SUMMARY_REQUEST): String = buildString {
    fun num(v: Double, digits: Int) = String.format(Locale.US, "%.${digits}f", v)

    appendLine(request)
    appendLine("ตอบเป็นภาษาไทย ถ้าข้อมูลไม่พอให้บอกตรง ๆ อย่าเดา")
    appendLine()
    appendLine("สรุป")
    appendLine("- ${rangeLabel(data.windowDays)}: ${data.runs.size} ครั้ง, ${num(data.totalKm, 2)} km")
    appendLine("- เดือนนี้: ${data.thisMonth.runs} ครั้ง, ${num(data.thisMonth.km, 2)} km")
    appendLine("- วันนี้: ${data.today.runs} ครั้ง, ${num(data.today.km, 2)} km")
    appendLine("- หัวใจเฉลี่ยขณะวิ่ง: ${data.avgBpmDuringRuns?.let { "${num(it, 0)} bpm" } ?: "ไม่มีข้อมูล"}")
    appendLine("- HRV (RMSSD) ล่าสุด: ${data.latestHrv?.let { "${num(it.value, 1)} ms (${it.date})" } ?: "ไม่มีข้อมูล"}")
    appendLine("- VO2max ล่าสุด: ${data.latestVo2?.let { "${num(it.value, 1)} mL/kg/min (${it.date})" } ?: "ไม่มีข้อมูล"}")
    appendLine()
    appendLine("ประวัติการวิ่ง ${rangeLabel(data.windowDays)} (วันเวลา | ระยะ | เวลา | pace | หัวใจเฉลี่ย)")
    if (data.runs.isEmpty()) appendLine("- ไม่มีข้อมูล")
    data.runs.forEach { run ->
        val pace = if (run.km >= 0.05 && run.durationSec > 0) {
            val p = Math.round(run.durationSec / run.km)
            String.format(Locale.US, "%d:%02d /km", p / 60, p % 60)
        } else "-"
        val time = String.format(Locale.US, "%d:%02d:%02d", run.durationSec / 3600, run.durationSec % 3600 / 60, run.durationSec % 60)
        val bpm = run.avgBpm?.let { "$it bpm" } ?: "-"
        appendLine("- ${run.startedAt.format(SHARE_DATE_FMT)} | ${num(run.km, 2)} km | $time | $pace | $bpm")
    }
}

/** เปิดแอป ChatGPT พร้อมข้อความ ถ้าเปิดไม่ได้ให้เลือกแอปอื่นแทน */
fun Context.shareToChatGpt(text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        startActivity(Intent(send).setPackage(CHATGPT_PACKAGE))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent.createChooser(send, "ส่งข้อมูลการวิ่ง"))
    }
}
