package it.giorgio.hybridcharge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.giorgio.hybridcharge.engine.ChargePoint
import it.giorgio.hybridcharge.engine.HrvDay
import it.giorgio.hybridcharge.engine.Mode

/** Anello 270° per il charge. */
@Composable
fun Gauge(value: Double?, color: Color, diameter: Dp, thickness: Dp = 16.dp) {
    Canvas(Modifier.size(diameter)) {
        val sw = thickness.toPx()
        val tl = Offset(sw / 2, sw / 2)
        val sz = Size(size.width - sw, size.height - sw)
        drawArc(Palette.Track, 135f, 270f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        if (value != null && value > 0) {
            drawArc(
                color, 135f, (270f * (value / 100.0).toFloat()).coerceAtLeast(1f), false, tl, sz,
                style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
    }
}

/** Charge delle ultime ore: area con sfumatura, bande scure dove dormivi. */
@Composable
fun ChargeArea(points: List<ChargePoint>, modifier: Modifier = Modifier.fillMaxWidth().height(140.dp)) {
    if (points.size < 2) return
    Canvas(modifier) {
        val t0 = points.first().ts
        val span = (points.last().ts - t0).coerceAtLeast(1).toFloat()
        fun x(ts: Long) = (ts - t0) / span * size.width
        fun y(v: Double) = size.height * (1f - (v / 100.0).toFloat())

        // griglia 25/50/75
        for (g in listOf(25.0, 50.0, 75.0)) {
            drawLine(Palette.Track, Offset(0f, y(g)), Offset(size.width, y(g)), strokeWidth = 1f)
        }
        // bande sonno
        var i = 0
        while (i < points.size) {
            if (points[i].mode != Mode.SONNO) { i++; continue }
            var j = i
            while (j + 1 < points.size && points[j + 1].mode == Mode.SONNO) j++
            drawRect(
                Palette.Sleep.copy(alpha = 0.14f),
                topLeft = Offset(x(points[i].ts), 0f),
                size = Size(x(points[j].ts) - x(points[i].ts), size.height),
            )
            i = j + 1
        }
        val step = maxOf(1, points.size / 400)
        val line = Path()
        val fill = Path()
        fill.moveTo(x(points.first().ts), size.height)
        points.forEachIndexed { k, p ->
            if (k % step != 0 && k != points.lastIndex) return@forEachIndexed
            val px = x(p.ts); val py = y(p.charge)
            if (k == 0) line.moveTo(px, py) else line.lineTo(px, py)
            fill.lineTo(px, py)
        }
        fill.lineTo(x(points.last().ts), size.height)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(Palette.Charge.copy(alpha = 0.45f), Color.Transparent)))
        drawPath(line, Palette.Charge, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        val last = points.last()
        drawCircle(Palette.Charge, 5.dp.toPx(), Offset(x(last.ts), y(last.charge)))
    }
}

/** HRV notturna: banda normale, punti per notte, media 7 gg. Scala su lnHRV. */
@Composable
fun HrvChart(days: List<HrvDay>, modifier: Modifier = Modifier.fillMaxWidth().height(130.dp)) {
    if (days.size < 2) return
    val values = days.flatMap { listOfNotNull(it.ln, it.lower, it.upper, it.baseline7) }
    val lo = values.min() - 0.05
    val hi = values.max() + 0.05
    Canvas(modifier) {
        val n = days.size
        fun x(i: Int) = if (n == 1) size.width / 2 else i * size.width / (n - 1)
        fun y(v: Double) = size.height * (1f - ((v - lo) / (hi - lo)).toFloat())

        val band = days.withIndex().filter { it.value.lower != null && it.value.upper != null }
        if (band.size >= 2) {
            val p = Path()
            band.forEachIndexed { k, iv -> if (k == 0) p.moveTo(x(iv.index), y(iv.value.upper!!)) else p.lineTo(x(iv.index), y(iv.value.upper!!)) }
            band.reversed().forEach { iv -> p.lineTo(x(iv.index), y(iv.value.lower!!)) }
            p.close()
            drawPath(p, Palette.Hrv.copy(alpha = 0.14f))
        }
        val base = days.withIndex().filter { it.value.baseline7 != null }
        if (base.size >= 2) {
            val p = Path()
            base.forEachIndexed { k, iv -> if (k == 0) p.moveTo(x(iv.index), y(iv.value.baseline7!!)) else p.lineTo(x(iv.index), y(iv.value.baseline7!!)) }
            drawPath(p, Palette.Hrv, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
        days.forEachIndexed { i, d ->
            val out = d.lower != null && (d.ln < d.lower!! || d.ln > d.upper!!)
            drawCircle(if (out) Palette.Mid else Palette.Muted, 3.5.dp.toPx(), Offset(x(i), y(d.ln)))
        }
    }
}

/** Stress per quarto d'ora della giornata (96 barre). */
@Composable
fun StressBars(quarters: List<Double?>, modifier: Modifier = Modifier.fillMaxWidth().height(90.dp)) {
    Canvas(modifier) {
        val n = quarters.size
        val w = size.width / n
        quarters.forEachIndexed { i, v ->
            val h = if (v == null) 2.dp.toPx() else maxOf(2.dp.toPx(), size.height * (v / 100.0).toFloat())
            drawRoundRect(
                if (v == null) Palette.Track else Palette.stress(v),
                topLeft = Offset(i * w + w * 0.15f, size.height - h),
                size = Size(w * 0.7f, h),
                cornerRadius = CornerRadius(w * 0.3f),
            )
        }
    }
}

/** Carico giornaliero (TRIMP) come barre. */
@Composable
fun LoadBars(load: List<Double>, modifier: Modifier = Modifier.fillMaxWidth().height(90.dp)) {
    if (load.isEmpty()) return
    val max = (load.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    Canvas(modifier) {
        val w = size.width / load.size
        load.forEachIndexed { i, v ->
            val h = maxOf(2.dp.toPx(), size.height * (v / max).toFloat())
            drawRoundRect(
                if (i == load.lastIndex) Palette.Load else Palette.Load.copy(alpha = 0.5f),
                topLeft = Offset(i * w + w * 0.2f, size.height - h),
                size = Size(w * 0.6f, h),
                cornerRadius = CornerRadius(6f),
            )
        }
    }
}
