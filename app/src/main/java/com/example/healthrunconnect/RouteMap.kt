package com.example.healthrunconnect

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

private val ZONE_COLORS = listOf(
    Color(0xFF60A5FA), Color(0xFF4ADE80), Color(0xFFFBBF24), Color(0xFFFB923C), Color(0xFFF87171)
)
private val ZONE_LABELS = listOf("Z1", "Z2", "Z3", "Z4", "Z5")
private val PACE_STOPS = listOf(Color(0xFF60A5FA), Color(0xFF4ADE80), Color(0xFFFBBF24), Color(0xFFF87171))
private val MAP_BG = Color(0xFF1B222C)

private const val TILE_URL = "https://a.basemaps.cartocdn.com/dark_all/%d/%d/%d.png"
private const val TILE_SIZE = 256.0
private const val MAX_TILE_ZOOM = 18

/** พิกัด Web Mercator แบบ normalized (0..1) */
private fun mercU(lon: Double) = (lon + 180.0) / 360.0
private fun mercV(lat: Double): Double {
    val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0
}

private class MapGeo(
    val s: Double,           // พิกเซลต่อหน่วย normalized ที่ซูมปัจจุบัน
    val uc: Double,
    val vc: Double,
    val tileZoom: Int,
    val tiles: List<Triple<Int, Int, Int>>,   // (zoom, x, y)
    val us: DoubleArray,
    val vs: DoubleArray
)

private fun computeGeo(pts: List<RoutePoint>, w: Double, h: Double): MapGeo {
    val us = DoubleArray(pts.size) { mercU(pts[it].lon) }
    val vs = DoubleArray(pts.size) { mercV(pts[it].lat) }
    val minU = us.min(); val maxU = us.max()
    val minV = vs.min(); val maxV = vs.max()
    val pad = 0.14 * min(w, h)
    val spanU = max(maxU - minU, 1e-9)
    val spanV = max(maxV - minV, 1e-9)
    val fit = min((w - 2 * pad) / spanU, (h - 2 * pad) / spanV)
    val zf = (ln(fit / TILE_SIZE) / ln(2.0)).coerceIn(1.0, MAX_TILE_ZOOM.toDouble())
    val s = TILE_SIZE * 2.0.pow(zf)
    val uc = (minU + maxU) / 2
    val vc = (minV + maxV) / 2
    val zt = floor(zf).toInt().coerceIn(1, MAX_TILE_ZOOM)
    val n = 1 shl zt
    val x0 = floor((uc - w / 2 / s) * n).toInt().coerceAtLeast(0)
    val x1 = floor((uc + w / 2 / s) * n).toInt().coerceAtMost(n - 1)
    val y0 = floor((vc - h / 2 / s) * n).toInt().coerceAtLeast(0)
    val y1 = floor((vc + h / 2 / s) * n).toInt().coerceAtMost(n - 1)
    val tiles = buildList { for (x in x0..x1) for (y in y0..y1) add(Triple(zt, x, y)) }
    return MapGeo(s, uc, vc, zt, tiles, us, vs)
}

/** โหลดแผนที่ย่อย (tile) จากเครือข่าย และเก็บแคชบนดิสก์ ถ้าโหลดไม่ได้คืน null แล้วแสดงเส้นทางบนพื้นหลังเรียบ */
private suspend fun loadTile(dir: File, z: Int, x: Int, y: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    val file = File(dir, "${z}_${x}_$y.png")
    try {
        if (!file.exists()) {
            val conn = (URL(String.format(Locale.US, TILE_URL, z, x, y)).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "HealthRunConnect (Android)")
            }
            try {
                if (conn.responseCode != 200) return@withContext null
                val tmp = File(dir, file.name + ".tmp")
                conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(file)
            } finally {
                conn.disconnect()
            }
        }
        BitmapFactory.decodeFile(file.path)?.asImageBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private fun zoneColor(bpm: Long, maxBpm: Int): Color {
    val pct = bpm.toDouble() / maxBpm
    return ZONE_COLORS[when {
        pct < 0.6 -> 0
        pct < 0.7 -> 1
        pct < 0.8 -> 2
        pct < 0.9 -> 3
        else -> 4
    }]
}

/** สีของแต่ละพิกัดตามโซนหัวใจ (ใช้ HR ที่ใกล้เวลาที่สุดภายใน 90 วินาที); null ถ้าไม่มีข้อมูล HR */
private fun hrColors(pts: List<RoutePoint>, hr: List<HrPoint>, maxBpm: Int?): List<Color>? {
    if (hr.isEmpty() || maxBpm == null || maxBpm <= 0) return null
    val raw = pts.map { p ->
        val i = hr.binarySearch { it.time.compareTo(p.time) }
        val idx = if (i >= 0) i else -(i + 1)
        val cand = listOfNotNull(hr.getOrNull(idx - 1), hr.getOrNull(idx))
        val best = cand.minByOrNull { kotlin.math.abs(it.time.toEpochMilli() - p.time.toEpochMilli()) }
        if (best != null && kotlin.math.abs(best.time.toEpochMilli() - p.time.toEpochMilli()) <= 90_000) {
            zoneColor(best.bpm, maxBpm)
        } else null
    }
    return fillGaps(raw)
}

private fun fillGaps(raw: List<Color?>): List<Color>? {
    val first = raw.firstOrNull { it != null } ?: return null
    var last = first
    return raw.map { c -> (c ?: last).also { last = it } }
}

/** สีตาม pace: ช้า = น้ำเงิน → เร็ว = แดง (ปรับสเกลตามช่วง 10–90 เปอร์เซ็นไทล์ของการวิ่งนั้น) */
private fun paceColors(pts: List<RoutePoint>): List<Color>? {
    if (pts.size < 3) return null
    val k = 4
    val pace = DoubleArray(pts.size) { i ->
        val a = pts[max(0, i - k)]
        val b = pts[min(pts.lastIndex, i + k)]
        val dt = java.time.Duration.between(a.time, b.time).toMillis() / 1000.0
        val dist = distanceMeters(a, b)
        if (dt > 0 && dist >= 1.0) dt / dist * 1000.0 else Double.NaN
    }
    val valid = pace.filter { !it.isNaN() && it in 120.0..1200.0 }.sorted()
    if (valid.size < 2) return null
    val lo = valid[(valid.size * 0.1).toInt()]
    val hi = valid[((valid.size * 0.9).toInt()).coerceAtMost(valid.lastIndex)]
    val span = max(hi - lo, 1.0)
    val raw = pace.map { p ->
        if (p.isNaN() || p !in 120.0..1200.0) null
        else {
            val t = (1.0 - (p - lo) / span).coerceIn(0.0, 1.0)
            val pos = t * (PACE_STOPS.size - 1)
            val i = min(floor(pos).toInt(), PACE_STOPS.size - 2)
            lerp(PACE_STOPS[i], PACE_STOPS[i + 1], (pos - i).toFloat())
        }
    }
    return fillGaps(raw)
}

/**
 * แผนที่เส้นทางวิ่งแบบ Google Health: พื้นหลังแผนที่มืด + เส้นทางแบ่งสีตามโซนหัวใจหรือ pace
 * แผนที่พื้นหลังโหลดจากอินเทอร์เน็ต (ถ้าไม่มีสัญญาณจะแสดงเส้นทางบนพื้นเรียบ)
 */
@Composable
fun RouteMap(points: List<RoutePoint>, hr: List<HrPoint>, zoneMaxBpm: Int?, modifier: Modifier = Modifier) {
    if (points.size < 2) return
    val pts = remember(points) { points.downsample(1500) }
    val hrCols = remember(pts, hr, zoneMaxBpm) { hrColors(pts, hr, zoneMaxBpm) }
    val paceCols = remember(pts) { paceColors(pts) }
    var mode by rememberSaveable { mutableStateOf(if (hrCols != null) 0 else 1) }
    val colors = (if (mode == 0) hrCols else paceCols) ?: hrCols ?: paceCols
    val context = LocalContext.current
    val tileDir = remember { File(context.cacheDir, "map_tiles").apply { mkdirs() } }
    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val density = LocalDensity.current

    Column(modifier) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(24.dp)).background(MAP_BG)
        ) {
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            val geo = remember(pts, wPx, hPx) { computeGeo(pts, wPx.toDouble(), hPx.toDouble()) }

            LaunchedEffect(geo) {
                geo.tiles.forEach { (z, x, y) ->
                    val key = "$z/$x/$y"
                    if (key !in tiles) launch { loadTile(tileDir, z, x, y)?.let { tiles[key] = it } }
                }
            }

            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                fun sx(u: Double) = (w / 2 + (u - geo.uc) * geo.s).toFloat()
                fun sy(v: Double) = (h / 2 + (v - geo.vc) * geo.s).toFloat()

                val n = 1 shl geo.tileZoom
                val tileSide = geo.s / n
                geo.tiles.forEach { (z, x, y) ->
                    tiles["$z/$x/$y"]?.let { img ->
                        drawImage(
                            img,
                            dstOffset = IntOffset(sx(x.toDouble() / n).roundToInt(), sy(y.toDouble() / n).roundToInt()),
                            dstSize = IntSize(tileSide.roundToInt() + 1, tileSide.roundToInt() + 1)
                        )
                    }
                }

                // เงารอบเส้น ช่วยให้เห็นชัดบนแผนที่
                val casing = Path()
                pts.indices.forEach { i ->
                    val x = sx(geo.us[i]); val y = sy(geo.vs[i])
                    if (i == 0) casing.moveTo(x, y) else casing.lineTo(x, y)
                }
                drawPath(
                    casing, Color(0x99000000),
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                for (i in 1 until pts.size) {
                    drawLine(
                        colors?.get(i) ?: Color(0xFF5EEAD4),
                        Offset(sx(geo.us[i - 1]), sy(geo.vs[i - 1])),
                        Offset(sx(geo.us[i]), sy(geo.vs[i])),
                        strokeWidth = 5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // จุดเริ่ม (จุดดำ) และเส้นชัย (วงกลมดำมีธงสี่เหลี่ยมขาว)
                val start = Offset(sx(geo.us.first()), sy(geo.vs.first()))
                val end = Offset(sx(geo.us.last()), sy(geo.vs.last()))
                drawCircle(Color.White, 9.dp.toPx(), start)
                drawCircle(Color(0xFF111111), 7.dp.toPx(), start)
                drawCircle(Color.White, 15.dp.toPx(), end)
                drawCircle(Color(0xFF111111), 13.dp.toPx(), end)
                val f = 5.dp.toPx()
                drawRect(Color.White, Offset(end.x - f, end.y - f), androidx.compose.ui.geometry.Size(2 * f, 2 * f))
                drawRect(Color(0xFF111111), Offset(end.x - f / 2, end.y - f / 2), androidx.compose.ui.geometry.Size(f, f))
            }

            Text(
                "© OpenStreetMap © CARTO",
                fontSize = 9.sp,
                color = Color(0xCCFFFFFF),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 6.dp)
            )
        }

        Spacer(Modifier.height(8.dp))
        if (mode == 0 && hrCols != null) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ZONE_COLORS.indices.forEach { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(ZONE_COLORS[i]))
                        Spacer(Modifier.width(4.dp))
                        Text(ZONE_LABELS[i], style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        } else if (paceCols != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ช้า", style = MaterialTheme.typography.labelMedium)
                Box(
                    Modifier.weight(1f).padding(horizontal = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp))
                        .background(Brush.horizontalGradient(PACE_STOPS))
                )
                Text("เร็ว", style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == 0,
                onClick = { mode = 0 },
                enabled = hrCols != null,
                label = { Text("โซนหัวใจ") }
            )
            FilterChip(
                selected = mode == 1,
                onClick = { mode = 1 },
                enabled = paceCols != null,
                label = { Text("Pace") }
            )
        }
    }
}
