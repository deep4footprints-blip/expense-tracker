package com.deep.expense.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deep.expense.util.Fmt

/** 0→1 entrance animation, replayed when [key] changes. */
@Composable
fun rememberGrow(key: Any?): Float {
    val a = remember { Animatable(0f) }
    LaunchedEffect(key) { a.snapTo(0f); a.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    return a.value
}

data class DonutSlice(val label: String, val amount: Long, val color: Color, val key: String = label)

/** Animated donut with a centre label; tap a segment to select it. */
@Composable
fun DonutChart(slices: List<DonutSlice>, centerTop: String, centerValue: String, size: Dp = 200.dp, selected: String? = null, onSelect: (String?) -> Unit = {}) {
    val total = slices.sumOf { it.amount }.coerceAtLeast(1).toFloat()
    val grow = rememberGrow(slices.map { it.key to it.amount })
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().pointerInput(slices) {
            detectTapGestures { p ->
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                val ang = (Math.toDegrees(kotlin.math.atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble())) + 450) % 360
                var acc = 0.0
                val hit = slices.firstOrNull { s -> acc += s.amount / total * 360.0; ang <= acc }
                onSelect(if (hit?.key == selected) null else hit?.key)
            }
        }) {
            val stroke = this.size.minDimension * 0.14f
            val inset = stroke / 2 + 6f
            val arcSize = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(Palette.surface2, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            var start = -90f
            for (s in slices) {
                val sweep = s.amount / total * 360f * grow
                val sel = s.key == selected
                drawArc(s.color.copy(alpha = if (selected == null || sel) 1f else 0.35f), start + 0.8f, (sweep - 1.6f).coerceAtLeast(0.1f), false,
                    Offset(inset, inset), arcSize, style = Stroke(if (sel) stroke * 1.25f else stroke, cap = StrokeCap.Butt))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centerTop, color = Palette.muted, fontSize = 12.sp, maxLines = 1)
            Text(centerValue, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1)
        }
    }
}

/** Day-by-day bars for a month with an average line; tap a bar to read it. */
@Composable
fun DailyBars(values: List<Long>, highlight: Int?, height: Dp = 140.dp, color: Color = Palette.blue, labelEvery: Int = 5) {
    val grow = rememberGrow(values)
    var picked by remember(values) { mutableStateOf<Int?>(null) }
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val nonZero = values.filter { it > 0 }
    val avg = if (nonZero.isEmpty()) 0L else values.sum() / values.size.coerceAtLeast(1)
    Column {
        Text(picked?.let { "Day ${it + 1}: ${Fmt.money(values[it])}" } ?: "Average ${Fmt.money(avg)}/day", color = Palette.muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(height).pointerInput(values) {
            detectTapGestures { p -> val w = this.size.width / values.size.coerceAtLeast(1); picked = (p.x / w).toInt().coerceIn(0, values.lastIndex) }
        }) {
            val n = values.size.coerceAtLeast(1)
            val w = size.width / n
            val bw = w * 0.62f
            values.forEachIndexed { i, v ->
                val h = (v.toFloat() / max) * (size.height - 16f) * grow
                val c = when (i) { picked -> Palette.gold; highlight -> color; else -> color.copy(alpha = if (highlight != null && i > highlight) 0.15f else 0.55f) }
                drawRoundRect(c, Offset(i * w + (w - bw) / 2, size.height - h), Size(bw, h.coerceAtLeast(2f)), CornerRadius(bw / 2, bw / 2))
            }
            if (avg > 0) {
                val y = size.height - (avg.toFloat() / max) * (size.height - 16f)
                drawLine(Palette.muted, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            values.indices.forEach { i -> Text(if ((i + 1) % labelEvery == 0 || i == 0) "${i + 1}" else "", Modifier.weight(1f), color = Palette.faint, fontSize = 9.sp, maxLines = 1) }
        }
    }
}

/** Cumulative spend this month vs last month — Axio-style "are you ahead or behind" line. */
@Composable
fun CumulativeChart(thisMonth: List<Long>, lastMonth: List<Long>, today: Int?, height: Dp = 150.dp) {
    val grow = rememberGrow(thisMonth)
    fun cum(l: List<Long>) = l.runningFold(0L) { a, b -> a + b }.drop(1)
    val a = cum(thisMonth).let { if (today != null) it.take(today) else it }
    val b = cum(lastMonth)
    val max = maxOf(a.maxOrNull() ?: 0, b.maxOrNull() ?: 0).coerceAtLeast(1)
    val days = maxOf(thisMonth.size, lastMonth.size).coerceAtLeast(2)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(Palette.blue); Text(" This month ${Fmt.money(a.lastOrNull() ?: 0)}", fontSize = 12.sp, color = Palette.muted)
            Spacer(Modifier.width(12.dp))
            Dot(Palette.faint); Text(" Last month ${Fmt.money(b.getOrNull((a.size - 1).coerceAtLeast(0)) ?: 0)} by today", fontSize = 12.sp, color = Palette.muted)
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(height)) {
            fun pt(i: Int, v: Long) = Offset(i / (days - 1f) * size.width, size.height - v.toFloat() / max * (size.height - 8f))
            fun path(l: List<Long>, upto: Int): Path = Path().apply { l.take(upto).forEachIndexed { i, v -> if (i == 0) moveTo(pt(i, v).x, pt(i, v).y) else lineTo(pt(i, v).x, pt(i, v).y) } }
            drawPath(path(b, b.size), Palette.faint, style = Stroke(4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))))
            val upto = (a.size * grow).toInt().coerceAtLeast(1)
            val p = path(a, upto)
            val fill = Path().apply { addPath(p); lineTo(pt(upto - 1, 0).x, size.height); lineTo(0f, size.height); close() }
            drawPath(fill, Palette.blue.copy(alpha = 0.10f))
            drawPath(p, Palette.blue, style = Stroke(6f, cap = StrokeCap.Round))
            a.getOrNull(upto - 1)?.let { drawCircle(Palette.blue, 9f, pt(upto - 1, it)) }
        }
    }
}

/** Grouped monthly bars: spend vs income (Axio trends). */
@Composable
fun MonthBars(labels: List<String>, spend: List<Long>, income: List<Long>, height: Dp = 170.dp, onPick: (Int) -> Unit = {}) {
    val grow = rememberGrow(spend + income)
    val max = (spend + income).maxOrNull()?.coerceAtLeast(1) ?: 1
    var picked by remember(labels) { mutableStateOf(labels.lastIndex) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(Palette.blue); Text(" Spends ${Fmt.money(spend.getOrElse(picked) { 0 })}", fontSize = 12.sp, color = Palette.muted)
            Spacer(Modifier.width(12.dp))
            Dot(Palette.down); Text(" Income ${Fmt.money(income.getOrElse(picked) { 0 })}", fontSize = 12.sp, color = Palette.muted)
            Spacer(Modifier.weight(1f)); Text(labels.getOrElse(picked) { "" }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(height).pointerInput(labels) {
            detectTapGestures { p -> val w = this.size.width / labels.size.coerceAtLeast(1); picked = (p.x / w).toInt().coerceIn(0, labels.lastIndex); onPick(picked) }
        }) {
            val n = labels.size.coerceAtLeast(1); val w = size.width / n; val bw = w * 0.28f
            for (i in 0 until n) {
                val hs = spend.getOrElse(i) { 0 }.toFloat() / max * size.height * grow
                val hi = income.getOrElse(i) { 0 }.toFloat() / max * size.height * grow
                val a = if (i == picked) 1f else 0.45f
                drawRoundRect(Palette.blue.copy(alpha = a), Offset(i * w + w / 2 - bw - 2, size.height - hs), Size(bw, hs.coerceAtLeast(2f)), CornerRadius(8f, 8f))
                drawRoundRect(Palette.down.copy(alpha = a), Offset(i * w + w / 2 + 2, size.height - hi), Size(bw, hi.coerceAtLeast(2f)), CornerRadius(8f, 8f))
            }
        }
        Row(Modifier.fillMaxWidth()) { labels.forEach { Text(it, Modifier.weight(1f), color = Palette.faint, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
    }
}

/** Horizontal stacked bar of category shares. */
@Composable
fun StackBar(slices: List<DonutSlice>, height: Dp = 12.dp) {
    val total = slices.sumOf { it.amount }.coerceAtLeast(1).toFloat()
    val grow = rememberGrow(slices.map { it.amount })
    Canvas(Modifier.fillMaxWidth().height(height)) {
        var x = 0f
        drawRoundRect(Palette.surface2, Offset.Zero, size, CornerRadius(size.height / 2, size.height / 2))
        slices.forEach { s -> val w = s.amount / total * size.width * grow; drawRect(s.color, Offset(x, 0f), Size(w, size.height)); x += w }
    }
}
