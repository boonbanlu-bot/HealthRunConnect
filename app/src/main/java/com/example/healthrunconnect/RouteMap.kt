package com.example.healthrunconnect

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * วาดเส้นทางวิ่งจากพิกัด GPS ด้วย Canvas (ไม่มีแผนที่พื้นหลัง จึงไม่ต้องใช้ API key หรืออินเทอร์เน็ต)
 * ใช้การฉายแบบ equirectangular ปรับตามละติจูด เพื่อให้สัดส่วนรูปร่างเส้นทางถูกต้อง
 */
@Composable
fun RouteMap(points: List<RoutePoint>, modifier: Modifier = Modifier) {
    if (points.size < 2) return
    val pts = points.downsample(1500)
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val startColor = Color(0xFF34D399)
    val endColor = Color(0xFFF87171)

    Canvas(modifier.fillMaxWidth().height(280.dp)) {
        val k = cos(Math.toRadians(pts.map { it.lat }.average()))
        val xs = pts.map { it.lon * k }
        val ys = pts.map { it.lat }
        val minX = xs.min()
        val maxY = ys.max()
        val spanX = max(xs.max() - minX, 1e-9)
        val spanY = max(maxY - ys.min(), 1e-9)

        val pad = 20.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        val scale = min(w / spanX, h / spanY)
        val offX = pad + (w - spanX * scale) / 2
        val offY = pad + (h - spanY * scale) / 2
        fun px(x: Double) = (offX + (x - minX) * scale).toFloat()
        fun py(y: Double) = (offY + (maxY - y) * scale).toFloat()

        // เส้นตารางจาง ๆ เป็นพื้นหลัง
        for (i in 0..4) {
            val gx = size.width * i / 4
            val gy = size.height * i / 4
            drawLine(gridColor.copy(alpha = 0.4f), Offset(gx, 0f), Offset(gx, size.height), 1f)
            drawLine(gridColor.copy(alpha = 0.4f), Offset(0f, gy), Offset(size.width, gy), 1f)
        }

        val path = Path()
        pts.indices.forEach { i ->
            val x = px(xs[i])
            val y = py(ys[i])
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path, lineColor,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(startColor, radius = 7.dp.toPx(), center = Offset(px(xs.first()), py(ys.first())))
        drawCircle(endColor, radius = 7.dp.toPx(), center = Offset(px(xs.last()), py(ys.last())))
    }
}
