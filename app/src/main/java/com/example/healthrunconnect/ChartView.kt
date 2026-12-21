package com.example.healthrunconnect

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** แถบสีพื้นหลังตามช่วงค่าแกน Y (ใช้แสดงโซนหัวใจ) */
class ChartBand(val from: Double, val to: Double, val color: Color)

/** ลดจำนวนจุดสำหรับวาดกราฟ (คงจุดแรกและจุดสุดท้ายไว้) */
fun <T> List<T>.downsample(maxPoints: Int): List<T> {
    if (size <= maxPoints || maxPoints < 2) return this
    val stride = (size + maxPoints - 1) / maxPoints
    val out = filterIndexed { i, _ -> i % stride == 0 }.toMutableList()
    if (out.last() !== last()) out += last()
    return out
}

/** กราฟเส้นแบบเรียบง่ายด้วย Canvas (ไม่พึ่งไลบรารีภายนอก) xs ต้องเรียงจากน้อยไปมาก */
@Composable
fun LineChart(
    xs: List<Double>,
    ys: List<Double>,
    startLabel: String,
    endLabel: String,
    yDigits: Int,
    modifier: Modifier = Modifier,
    showPoints: Boolean = false,
    bands: List<ChartBand> = emptyList(),
    yFormat: ((Double) -> String)? = null
) {
    if (xs.isEmpty() || xs.size != ys.size) return
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val minY = ys.min()
    val maxY = ys.max()
    val pad = max((maxY - minY) * 0.1, 1.0)
    val lo = minY - pad
    val hi = maxY + pad
    val minX = xs.first()
    val spanX = (xs.last() - minX).takeIf { it > 0 } ?: 1.0
    fun label(v: Double) = yFormat?.invoke(v) ?: String.format(Locale.US, "%.${yDigits}f", v)

    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(180.dp)) {
            Column(
                Modifier.fillMaxHeight().padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(hi, (hi + lo) / 2, lo).forEach {
                    Text(label(it), style = MaterialTheme.typography.labelSmall)
                }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                fun px(x: Double) = ((x - minX) / spanX * size.width).toFloat()
                fun py(y: Double) = (size.height - (y - lo) / (hi - lo) * size.height).toFloat()

                bands.forEach { b ->
                    val top = py(min(b.to, hi))
                    val bottom = py(max(b.from, lo))
                    if (bottom > top) drawRect(b.color, Offset(0f, top), Size(size.width, bottom - top))
                }
                listOf(0f, size.height / 2, size.height).forEach {
                    drawLine(gridColor, Offset(0f, it), Offset(size.width, it), strokeWidth = 1f)
                }
                val path = Path()
                xs.indices.forEach { i ->
                    val x = px(xs[i])
                    val y = py(ys[i])
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
                if (showPoints || xs.size == 1) {
                    xs.indices.forEach { i ->
                        drawCircle(lineColor, radius = 4.dp.toPx(), center = Offset(px(xs[i]), py(ys[i])))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(startLabel, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(endLabel, style = MaterialTheme.typography.labelSmall)
        }
    }
}
