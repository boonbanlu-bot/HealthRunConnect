package com.example.healthrunconnect

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** ข้อมูลภาพรวมที่บันทึกไว้ในเครื่อง พร้อมเวลาที่ซิงค์ล่าสุด */
class CachedDashboard(val dashboard: Dashboard, val savedAtMs: Long)

/**
 * ที่เก็บข้อมูลในเครื่อง (ไฟล์ JSON ใน filesDir ของแอป ไม่ถูกแบ็กอัปขึ้นคลาวด์เพราะ allowBackup=false):
 *  - runs.json        ประวัติการวิ่งสะสม (เพิ่ม/อัปเดตทุกครั้งที่ซิงค์) ไม่ต้อง aggregate ซ้ำกิจกรรมเก่า
 *  - dashboard_N.json ภาพรวมล่าสุดของแต่ละช่วงเวลา เปิดแอปแล้วแสดงทันทีก่อนอ่านจาก Health Connect
 *  - details/<id>.json รายละเอียดกิจกรรมที่จบแล้ว (HR, เส้นทาง, pace) เปิดซ้ำได้ทันที
 * ทุกฟังก์ชันเป็น blocking I/O: เรียกจาก Dispatchers.IO เท่านั้น ถ้าไฟล์เสียหรือเวอร์ชันไม่ตรงจะถือว่าไม่มีแคช
 */
class LocalStore(context: Context) {

    private val root = File(context.filesDir, "cache").apply { mkdirs() }
    private val detailDir = File(root, "details").apply { mkdirs() }

    // ---------- runs ----------

    /** ประวัติที่สะสมไว้; ถ้าสถานะสิทธิ์ HR เปลี่ยนไป (avgBpm อาจไม่ตรง) จะคืนค่าว่างเพื่อคำนวณใหม่ */
    fun loadRuns(hrGranted: Boolean, zone: ZoneId): Map<String, RunItem> = try {
        val o = JSONObject(File(root, "runs.json").readText())
        if (o.getInt("v") != VERSION || o.getBoolean("hr") != hrGranted) emptyMap()
        else o.getJSONArray("runs").objects().map { runFrom(it, zone) }.associateBy { it.id }
    } catch (_: Exception) {
        emptyMap()
    }

    fun saveRuns(runs: Collection<RunItem>, hrGranted: Boolean) {
        val o = JSONObject().put("v", VERSION).put("hr", hrGranted)
            .put("runs", JSONArray().also { a -> runs.forEach { a.put(runJson(it)) } })
        write(File(root, "runs.json"), o)
    }

    // ---------- dashboard ----------

    fun loadDashboard(days: Int, zone: ZoneId): CachedDashboard? = try {
        val o = JSONObject(File(root, "dashboard_$days.json").readText())
        if (o.getInt("v") != VERSION) null
        else CachedDashboard(dashboardFrom(o.getJSONObject("d"), zone), o.getLong("savedAt"))
    } catch (_: Exception) {
        null
    }

    fun saveDashboard(days: Int, d: Dashboard, savedAtMs: Long) {
        write(
            File(root, "dashboard_$days.json"),
            JSONObject().put("v", VERSION).put("savedAt", savedAtMs).put("d", dashboardJson(d))
        )
    }

    // ---------- activity detail ----------

    /** [permKey] ระบุชุดสิทธิ์ที่ใช้ตอนอ่าน ถ้าสิทธิ์เปลี่ยนแคชจะไม่ถูกใช้ */
    fun loadDetail(run: RunItem, permKey: String): ActivityDetail? = try {
        val o = JSONObject(File(detailDir, safeName(run.id)).readText())
        if (o.getInt("v") != VERSION || o.getString("perm") != permKey) null
        else detailFrom(o.getJSONObject("d"), run)
    } catch (_: Exception) {
        null
    }

    fun saveDetail(d: ActivityDetail, permKey: String) {
        write(
            File(detailDir, safeName(d.run.id)),
            JSONObject().put("v", VERSION).put("perm", permKey).put("d", detailJson(d))
        )
    }

    /** ข้อมูลที่ดึงมาทั้งหมดในรูป JSON อ่านง่าย สำหรับบันทึกเป็นไฟล์ในเครื่อง (เวลาเป็น epoch มิลลิวินาที) */
    fun exportJson(d: Dashboard): String = JSONObject()
        .put("app", "HealthRun Connect")
        .put("exportedAt", Instant.now().toString())
        .put("rangeDays", d.windowDays)
        .put("data", dashboardJson(d))
        .toString(2)

    /** ลบข้อมูลที่บันทึกไว้ทั้งหมด */
    fun clear() {
        root.deleteRecursively()
        root.mkdirs()
        detailDir.mkdirs()
    }

    // ---------- helpers ----------

    private fun safeName(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json"

    /** เขียนไฟล์ชั่วคราวก่อนแล้วค่อยเปลี่ยนชื่อ กันไฟล์พังถ้าแอปถูกปิดกลางคัน */
    private fun write(file: File, o: JSONObject) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: Exception) {
            // บันทึกไม่ได้ (เช่น พื้นที่เต็ม): ข้าม แอปยังทำงานได้โดยอ่านจาก Health Connect
        }
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.arrays(): List<JSONArray> = (0 until length()).map { getJSONArray(it) }
    private fun JSONObject.long(k: String): Long? = if (has(k) && !isNull(k)) getLong(k) else null
    private fun JSONObject.double(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null
    private fun zdt(ms: Long, zone: ZoneId): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(zone)

    private fun runJson(r: RunItem) = JSONObject()
        .put("id", r.id).put("t", r.startedAt.toInstant().toEpochMilli())
        .put("km", r.km).put("dur", r.durationSec).putOpt("bpm", r.avgBpm)

    private fun runFrom(o: JSONObject, zone: ZoneId) = RunItem(
        id = o.getString("id"),
        startedAt = zdt(o.getLong("t"), zone),
        km = o.getDouble("km"),
        durationSec = o.getLong("dur"),
        avgBpm = o.long("bpm")
    )

    private fun readingJson(r: Reading?): JSONObject? =
        r?.let { JSONObject().put("v", it.value).put("d", it.date.toEpochDay()) }

    private fun readingFrom(o: JSONObject?): Reading? =
        o?.let { Reading(it.getDouble("v"), LocalDate.ofEpochDay(it.getLong("d"))) }

    private fun dashboardJson(d: Dashboard) = JSONObject()
        .put("runs", JSONArray().also { a -> d.runs.forEach { a.put(runJson(it)) } })
        .put("totalKm", d.totalKm).putOpt("avgBpm", d.avgBpmDuringRuns)
        .putOpt("hrv", readingJson(d.latestHrv)).putOpt("vo2", readingJson(d.latestVo2))
        .put("today", JSONObject().put("runs", d.today.runs).put("km", d.today.km))
        .put("month", JSONObject().put("runs", d.thisMonth.runs).put("km", d.thisMonth.km))
        .put("windowDays", d.windowDays)
        .put(
            "all", JSONObject()
                .put("windowDays", d.allData.windowDays)
                .put("notGranted", JSONArray(d.allData.notGranted))
                .put("groups", JSONArray().also { a ->
                    d.allData.groups.forEach { g ->
                        a.put(
                            JSONObject().put("label", g.label).put("count", g.count)
                                .put("truncated", g.truncated).putOpt("error", g.error)
                                .put("entries", JSONArray().also { e ->
                                    g.entries.forEach { en ->
                                        e.put(
                                            JSONObject().put("t", en.time.toInstant().toEpochMilli())
                                                .put("text", en.text)
                                        )
                                    }
                                })
                        )
                    }
                })
        )
        .put("vo2History", JSONArray().also { a ->
            d.vo2History.forEach { a.put(JSONArray().put(it.time.toInstant().toEpochMilli()).put(it.value)) }
        })

    private fun dashboardFrom(o: JSONObject, zone: ZoneId): Dashboard {
        val all = o.getJSONObject("all")
        return Dashboard(
            runs = o.getJSONArray("runs").objects().map { runFrom(it, zone) },
            totalKm = o.getDouble("totalKm"),
            avgBpmDuringRuns = o.double("avgBpm"),
            latestHrv = readingFrom(o.optJSONObject("hrv")),
            latestVo2 = readingFrom(o.optJSONObject("vo2")),
            today = o.getJSONObject("today").let { PeriodSummary(it.getInt("runs"), it.getDouble("km")) },
            thisMonth = o.getJSONObject("month").let { PeriodSummary(it.getInt("runs"), it.getDouble("km")) },
            allData = AllData(
                groups = all.getJSONArray("groups").objects().map { g ->
                    MetricGroup(
                        label = g.getString("label"),
                        count = g.getInt("count"),
                        truncated = g.getBoolean("truncated"),
                        entries = g.getJSONArray("entries").objects()
                            .map { HealthEntry(zdt(it.getLong("t"), zone), it.getString("text")) },
                        error = if (g.has("error")) g.getString("error") else null
                    )
                },
                notGranted = all.getJSONArray("notGranted").let { a -> (0 until a.length()).map { a.getString(it) } },
                windowDays = all.getInt("windowDays")
            ),
            vo2History = o.getJSONArray("vo2History").arrays()
                .map { Vo2Point(zdt(it.getLong(0), zone), it.getDouble(1)) },
            windowDays = o.getInt("windowDays")
        )
    }

    private fun detailJson(d: ActivityDetail) = JSONObject()
        .put("dur", d.durationSec).putOpt("active", d.activeKcal).putOpt("total", d.totalKcal)
        .putOpt("km", d.km).putOpt("steps", d.steps).putOpt("avg", d.avgBpm).putOpt("max", d.maxBpm)
        .putOpt("zoneMax", d.zoneMaxBpm).putOpt("vo2", readingJson(d.vo2))
        .putOpt(
            "zones", d.zones?.let { zs ->
                JSONArray().also { a ->
                    zs.forEach { a.put(JSONObject().put("n", it.name).put("r", it.range).put("s", it.seconds)) }
                }
            }
        )
        .put("hr", JSONArray().also { a ->
            d.hr.forEach { a.put(JSONArray().put(it.time.toEpochMilli()).put(it.bpm)) }
        })
        .put("route", JSONArray().also { a ->
            d.route.forEach { a.put(JSONArray().put(it.time.toEpochMilli()).put(it.lat).put(it.lon)) }
        })
        .put("pace", JSONArray().also { a ->
            d.pace.forEach { a.put(JSONArray().put(it.seconds).put(it.paceSec)) }
        })

    private fun detailFrom(o: JSONObject, run: RunItem): ActivityDetail {
        return ActivityDetail(
            run = run,
            durationSec = o.getLong("dur"),
            activeKcal = o.double("active"),
            totalKcal = o.double("total"),
            km = o.double("km"),
            steps = o.long("steps"),
            avgBpm = o.long("avg"),
            maxBpm = o.long("max"),
            zones = o.optJSONArray("zones")?.objects()?.map { ZoneTime(it.getString("n"), it.getString("r"), it.getLong("s")) },
            zoneMaxBpm = o.long("zoneMax")?.toInt(),
            vo2 = readingFrom(o.optJSONObject("vo2")),
            hr = o.getJSONArray("hr").arrays().map { HrPoint(Instant.ofEpochMilli(it.getLong(0)), it.getLong(1)) },
            route = o.getJSONArray("route").arrays()
                .map { RoutePoint(Instant.ofEpochMilli(it.getLong(0)), it.getDouble(1), it.getDouble(2)) },
            routeConsentRequired = false,
            pace = o.getJSONArray("pace").arrays().map { PacePoint(it.getDouble(0), it.getDouble(1)) }
        )
    }

    private companion object {
        const val VERSION = 1
    }
}
