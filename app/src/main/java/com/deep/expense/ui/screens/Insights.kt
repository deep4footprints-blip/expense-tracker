package com.deep.expense.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Recurring
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.ui.BarChart
import com.deep.expense.ui.BarRow
import com.deep.expense.ui.CalendarHeatmap
import com.deep.expense.ui.Chips
import com.deep.expense.ui.Delta
import com.deep.expense.ui.Divider
import com.deep.expense.ui.Drill
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import com.deep.expense.ui.Period
import com.deep.expense.ui.Row2
import com.deep.expense.ui.Screen
import com.deep.expense.ui.previous
import com.deep.expense.ui.range
import com.deep.expense.util.Fmt
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val periodChoices = listOf(Period.THIS_MONTH, Period.LAST_MONTH, Period.L3M, Period.L12M, Period.THIS_FY, Period.LAST_FY)

/** G4-G11 in one scrolling page. */
@Composable
fun InsightsScreen(nav: NavController) {
    val facts = rememberFacts()
    hideAmounts()
    val notices by remember { Store.repo.dao.noticesFlow() }.collectAsStateWithLifecycle(emptyList())
    var period by remember { mutableStateOf(Period.THIS_MONTH) }
    val today = LocalDate.now(Time.IST)
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    val r = period.range(today)
    val prev = period.previous(today)
    val recurring = remember(facts) { Recurring.detect(facts) }
    val mfmt = DateTimeFormatter.ofPattern("MMM yy")

    Screen("Trends", onBack = { nav.popBackStack() }) {
        item {
            val months = (5 downTo 0).map { YearMonth.now(com.deep.expense.core.insights.Time.IST).minusMonths(it.toLong()) }
            val cf = remember(facts) { com.deep.expense.core.insights.Insights.cashFlow(facts, months) }
            com.deep.expense.ui.AxCard {
                com.deep.expense.ui.CardHeader("Last 6 months")
                com.deep.expense.ui.MonthBars(months.map { it.month.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() } }, cf.map { it.spend }, cf.map { it.income })
            }
        }
        item {
            Chips(periodChoices.map { it.label }, period.label) { l -> period = periodChoices.first { it.label == l } }
            Spacer(Modifier.height(12.dp))
            val now = Insights.spend(facts, r)
            Label("True spend · ${period.label}")
            Text(Fmt.money(now), style = MaterialTheme.typography.displaySmall)
            if (prev != null) Row(verticalAlignment = Alignment.CenterVertically) { Muted("vs previous period "); Delta(now, Insights.spend(facts, prev)) }
            TextButton(onClick = { nav.navigate("breakdown") }) { Text("Breakdowns by category, merchant, source →", color = Palette.gold) }
        }
        item {
            Label("Calendar")
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { month = month.minusMonths(1) }) { Text("‹") }
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f))
                TextButton(onClick = { if (month < YearMonth.from(today)) month = month.plusMonths(1) }) { Text("›") }
            }
            val daily = remember(facts, month) { Insights.daily(facts, Time.month(month)) }
            CalendarHeatmap(month, daily) { d ->
                Drill.pending = Drill.Filter(d.toString(), from = Time.start(d), to = Time.start(d.plusDays(1))); nav.navigate("activity")
            }
            Muted("Month total ${Fmt.money(daily.values.sum())} · busiest day ${daily.maxByOrNull { it.value }?.let { "${it.key.dayOfMonth} (${Fmt.money(it.value)})" } ?: "—"}")
        }
        if (prev != null) item {
            Label("What drove the change")
            Muted("Each change split into: more or fewer purchases, and bigger or smaller purchases.")
            Insights.variance(facts, prev, r).take(6).forEach { v ->
                Row2(v.key, (if (v.now >= v.before) "+" else "−") + Fmt.money(kotlin.math.abs(v.now - v.before)),
                    "${v.countBefore}→${v.countNow} purchases (${sign(v.frequencyEffect)}) · avg ticket ${sign(v.ticketEffect)}" + if (kotlin.math.abs(v.interaction) > 100_00) " · both ${sign(v.interaction)}" else "",
                    rightColor = if (v.now > v.before) Palette.up else Palette.down)
                Divider()
            }
        }
        item {
            Label("Cash flow · last 12 months")
            val months = (11 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
            val cf = remember(facts) { Insights.cashFlow(facts, months) }
            BarChart(cf.map { it.month.format(DateTimeFormatter.ofPattern("MMM")).take(1) to it.spend.coerceAtLeast(0) })
            Spacer(Modifier.height(8.dp))
            cf.takeLast(3).reversed().forEach { m ->
                Row2(m.month.format(mfmt), m.savingsRate?.let { "${(it * 100).toInt()}% saved" } ?: "—",
                    "in ${Fmt.compact(m.income)} · spent ${Fmt.compact(m.spend)} · invested ${Fmt.compact(m.invested)}")
            }
        }
        item {
            Label("Fixed vs variable")
            val (fixed, variable) = Insights.fixedVsVariable(facts, r, recurring.map { it.merchant }.toSet())
            val tot = (fixed + variable).coerceAtLeast(1)
            Row2("Fixed (rent, bills, EMIs, subscriptions)", Fmt.money(fixed), "${fixed * 100 / tot}% of spend")
            Row2("Variable", Fmt.money(variable), "${variable * 100 / tot}% of spend — this is what you can actually cut")
        }
        item {
            Label("Small UPI spends (under ₹200)")
            val (sum, top) = Insights.leakage(facts, r)
            Text("${Fmt.money(sum.amount)} across ${sum.count} payments", style = MaterialTheme.typography.titleMedium)
            val max = top.firstOrNull()?.amount ?: 1
            top.take(5).forEach { BarRow(it.key, it.amount, max, it.count) }
        }
        item {
            Label("Fees and charges")
            val fees = Insights.fees(facts, r)
            if (fees.isEmpty()) Muted("No fees detected in this period")
            else { Text(Fmt.money(fees.sumOf { it.amount }), style = MaterialTheme.typography.titleMedium); fees.take(8).forEach { f -> Row2(f.merchant ?: Categories.name(f.category), Fmt.money(f.amount, true), Fmt.date(f.at)) { nav.navigate("txn/${f.id}") } } }
        }
        item {
            Label("Unusual spends · last 60 days")
            val revoked = notices.filter { it.type == "MANDATE_REVOKED" && it.merchant != null }.associate { it.merchant!!.lowercase() to it.at }
            val an = remember(facts, notices) { Insights.anomalies(facts, System.currentTimeMillis() - 60L * 86_400_000, revoked) }
            if (an.isEmpty()) Muted("Nothing unusual")
            an.take(8).forEach { a -> Row2(a.kind, "View", a.detail, rightColor = Palette.gold) { nav.navigate("txn/${a.factId}") } }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Panel(onClick = { nav.navigate("yearreview") }) { Text("Year in review", style = MaterialTheme.typography.titleMedium); Muted("Financial-year summary: totals, top merchants, biggest changes") }
        }
    }
}

private fun sign(v: Long) = (if (v >= 0) "+" else "−") + Fmt.compact(kotlin.math.abs(v))

private val dims = listOf("Category" to "category", "Group" to "group", "Merchant" to "merchant", "Source" to "source", "Channel" to "channel", "Person" to "person", "Tag" to "tag")

/** G2: breakdowns by category, merchant, source (account/card), channel, person, tag. */
@Composable
fun BreakdownScreen(nav: NavController, onBack: () -> Unit) {
    val facts = rememberFacts()
    hideAmounts()
    var period by remember { mutableStateOf(Period.THIS_MONTH) }
    var dim by remember { mutableStateOf("Category") }
    val r = period.range()
    val slices = remember(facts, period, dim) { Insights.breakdown(facts, r, dims.first { it.first == dim }.second) }
    val max = slices.firstOrNull()?.amount ?: 1
    Screen("Breakdown", onBack) {
        item {
            Chips(periodChoices.map { it.label } + Period.ALL.label, period.label) { l -> period = (periodChoices + Period.ALL).first { it.label == l } }
            Spacer(Modifier.height(8.dp))
            Chips(dims.map { it.first }, dim) { dim = it }
            Spacer(Modifier.height(8.dp))
            Muted("Total ${Fmt.money(slices.sumOf { it.amount })} · tap a row to see its transactions")
        }
        slices.forEachIndexed { i, s ->
            item(key = s.key) {
                BarRow(s.key, s.amount, max, s.count, color = Palette.series[i % Palette.series.size]) {
                    val catId = if (dim == "Category") Categories.all.firstOrNull { it.name == s.key }?.id else null
                    Drill.pending = Drill.Filter("${s.key} · ${period.label}", category = catId,
                        merchant = if (dim == "Merchant") s.key else null, account = if (dim == "Source") s.key else null,
                        channel = if (dim == "Channel") s.key else null, person = if (dim == "Person") s.key else null,
                        tag = if (dim == "Tag") s.key else null, from = r.from, to = r.to)
                    nav.navigate("activity")
                }
            }
        }
    }
}

/** G11 */
@Composable
fun YearReviewScreen(onBack: () -> Unit) {
    val facts = rememberFacts()
    hideAmounts()
    var which by remember { mutableStateOf(Period.THIS_FY) }
    val today = LocalDate.now(Time.IST)
    val r = which.range(today); val prev = which.previous(today)!!
    val y = remember(facts, which) { Insights.yearReview(facts, r, prev) }
    Screen("Year in review", onBack) {
        item {
            Chips(listOf(Period.THIS_FY.label, Period.LAST_FY.label), which.label) { which = if (it == Period.THIS_FY.label) Period.THIS_FY else Period.LAST_FY }
            Label("Total spend")
            Text(Fmt.money(y.total), style = MaterialTheme.typography.displaySmall)
            Row(verticalAlignment = Alignment.CenterVertically) { Muted("vs previous FY "); Delta(y.total, y.prevTotal) }
            y.busiestMonth?.let { Muted("Biggest month: ${it.format(DateTimeFormatter.ofPattern("MMMM yyyy"))}") }
            y.biggest?.let { Muted("Largest single spend: ${Fmt.money(it.amount)} at ${it.merchant ?: it.person ?: Categories.name(it.category)}") }
            y.biggestRise?.let { Muted("Grew most: ${it.key} (+${Fmt.money(it.delta)})") }
            y.biggestFall?.let { Muted("Fell most: ${it.key} (−${Fmt.money(-it.delta)})") }
        }
        item { Label("Top categories"); val m = y.topCategories.firstOrNull()?.amount ?: 1; y.topCategories.forEach { BarRow(it.key, it.amount, m, it.count) } }
        item { Label("Top merchants"); val m = y.topMerchants.firstOrNull()?.amount ?: 1; y.topMerchants.forEach { BarRow(it.key, it.amount, m, it.count, Palette.blue) } }
    }
}
