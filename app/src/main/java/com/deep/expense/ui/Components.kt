package com.deep.expense.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deep.expense.core.insights.Range
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.util.Fmt
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) {
    Scaffold(
        containerColor = Palette.bg,
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg),
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp), content = content)
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Palette.muted, modifier = modifier.padding(top = 20.dp, bottom = 8.dp))

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, color = Palette.muted, style = MaterialTheme.typography.bodyMedium, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 4.dp).border(1.dp, Palette.line, RoundedCornerShape(12.dp))
            .background(Palette.surface, RoundedCornerShape(12.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(14.dp),
        content = content,
    )
}

@Composable
fun Row2(left: String, right: String, sub: String? = null, rightColor: Color = Palette.text, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(left, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Muted(sub, maxLines = 2)
        }
        Spacer(Modifier.width(12.dp))
        Text(right, color = rightColor, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Divider() = HorizontalDivider(color = Palette.line, thickness = 1.dp)

/** A label + horizontal bar + amount row (breakdowns). */
@Composable
fun BarRow(label: String, amount: Long, max: Long, count: Int? = null, color: Color = Palette.gold, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Muted("$count× ", Modifier.padding(end = 6.dp))
            Text(Fmt.money(amount), fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).background(Palette.surface2, RoundedCornerShape(2.dp))) {
            val f = if (max > 0) (amount.toFloat() / max).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth(f).height(4.dp).background(color, RoundedCornerShape(2.dp)))
        }
    }
}

/** Vertical bar chart with labels underneath. */
@Composable
fun BarChart(values: List<Pair<String, Long>>, height: Dp = 140.dp, highlightLast: Boolean = true, color: Color = Palette.gold) {
    if (values.isEmpty()) return
    val max = values.maxOf { it.second }.coerceAtLeast(1)
    Column {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val n = values.size
            val slot = size.width / n
            val bw = (slot * 0.62f).coerceAtMost(48f)
            values.forEachIndexed { i, (_, v) ->
                val h = (v.toFloat() / max) * (size.height - 4f)
                val c = if (highlightLast && i == n - 1) color else color.copy(alpha = 0.45f)
                drawRoundRect(c, Offset(i * slot + (slot - bw) / 2, size.height - h), Size(bw, h.coerceAtLeast(2f)), CornerRadius(4f, 4f))
            }
        }
        Row(Modifier.fillMaxWidth()) { values.forEach { (l, _) -> Text(l, Modifier.weight(1f), fontSize = 10.sp, color = Palette.muted, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
    }
}

/** Simple line chart (balance history, C4). */
@Composable
fun LineChart(points: List<Long>, height: Dp = 120.dp, color: Color = Palette.blue) {
    if (points.size < 2) { Muted("Not enough data yet"); return }
    val mn = points.min(); val mx = points.max(); val span = (mx - mn).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val p = Path()
        points.forEachIndexed { i, v ->
            val x = i * size.width / (points.size - 1)
            val y = size.height - ((v - mn).toFloat() / span) * (size.height - 8f) - 4f
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, color, style = Stroke(width = 4f))
    }
}

/** G4: month calendar heatmap. */
@Composable
fun CalendarHeatmap(month: YearMonth, daily: Map<LocalDate, Long>, onDay: (LocalDate) -> Unit = {}) {
    val max = daily.values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val cells = offset + month.lengthOfMonth()
    val rows = (cells + 6) / 7
    Column {
        Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f), color = Palette.faint, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
        for (r in 0 until rows) {
            Row {
                for (c in 0 until 7) {
                    val idx = r * 7 + c - offset
                    Box(Modifier.weight(1f).padding(2.dp).height(34.dp), contentAlignment = Alignment.Center) {
                        if (idx in 0 until month.lengthOfMonth()) {
                            val d = month.atDay(idx + 1)
                            val v = daily[d] ?: 0
                            val a = if (v == 0L) 0f else 0.15f + 0.85f * (v.toFloat() / max)
                            Box(Modifier.fillMaxSize().background(if (v == 0L) Palette.surface else Palette.gold.copy(alpha = a), RoundedCornerShape(6.dp)).clickable { onDay(d) }, contentAlignment = Alignment.Center) {
                                Text("${idx + 1}", fontSize = 11.sp, color = if (a > 0.6f) Color.Black else Palette.muted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Chips(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(o) }) }
    }
}

@Composable
fun <T> Picker(label: String, value: T, options: List<T>, display: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label: ${display(value)}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            options.forEach { o -> DropdownMenuItem(text = { Text(display(o)) }, onClick = { open = false; onPick(o) }) }
        }
    }
}

/** Category picker dialog grouped by category group. */
@Composable
fun CategoryDialog(current: String?, onDismiss: () -> Unit, onPick: (String) -> Unit, includeFlows: Boolean = false) {
    val cats = if (includeFlows) Categories.all else Categories.spendCategories
    AlertDialog(onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }, title = { Text("Category") }, text = {
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            cats.groupBy { it.group }.forEach { (g, list) ->
                item { Label(g) }
                items(list) { c ->
                    Text(c.name, Modifier.fillMaxWidth().clickable { onPick(c.id) }.padding(vertical = 10.dp),
                        color = if (c.id == current) Palette.gold else Palette.text)
                }
            }
        }
    })
}

@Composable
fun TextPrompt(title: String, initial: String = "", hint: String = "", numeric: Boolean = false, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, placeholder = { Text(hint) }, singleLine = true,
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default) },
        confirmButton = { TextButton(onClick = { onOk(v) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun Delta(now: Long, before: Long) {
    val d = now - before
    val pct = if (before > 0) (d * 100 / before) else null
    val color = if (d > 0) Palette.up else Palette.down
    Text((if (d >= 0) "▲ " else "▼ ") + Fmt.money(kotlin.math.abs(d)) + (pct?.let { " (${kotlin.math.abs(it)}%)" } ?: ""), color = color, fontSize = 13.sp)
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).background(color, RoundedCornerShape(4.dp)))

/** Shared period selector used by breakdowns and insights. */
enum class Period(val label: String) { THIS_MONTH("This month"), LAST_MONTH("Last month"), L3M("3 months"), L6M("6 months"), L12M("12 months"), THIS_FY("This FY"), LAST_FY("Last FY"), ALL("All time") }

fun Period.range(today: LocalDate = LocalDate.now(Time.IST)): Range {
    val ym = YearMonth.from(today)
    return when (this) {
        Period.THIS_MONTH -> Time.month(ym)
        Period.LAST_MONTH -> Time.month(ym.minusMonths(1))
        Period.L3M -> Time.days(ym.minusMonths(2).atDay(1), today.plusDays(1))
        Period.L6M -> Time.days(ym.minusMonths(5).atDay(1), today.plusDays(1))
        Period.L12M -> Time.days(ym.minusMonths(11).atDay(1), today.plusDays(1))
        Period.THIS_FY -> Time.fy(Time.fyOf(today))
        Period.LAST_FY -> Time.fy(Time.fyOf(today) - 1)
        Period.ALL -> Range(0, Long.MAX_VALUE)
    }
}

fun Period.previous(today: LocalDate = LocalDate.now(Time.IST)): Range? {
    val ym = YearMonth.from(today)
    return when (this) {
        Period.THIS_MONTH -> Time.month(ym.minusMonths(1))
        Period.LAST_MONTH -> Time.month(ym.minusMonths(2))
        Period.L3M -> Time.days(ym.minusMonths(5).atDay(1), ym.minusMonths(2).atDay(1))
        Period.L6M -> Time.days(ym.minusMonths(11).atDay(1), ym.minusMonths(5).atDay(1))
        Period.L12M -> Time.days(ym.minusMonths(23).atDay(1), ym.minusMonths(11).atDay(1))
        Period.THIS_FY -> Time.fy(Time.fyOf(today) - 1)
        Period.LAST_FY -> Time.fy(Time.fyOf(today) - 2)
        Period.ALL -> null
    }
}
