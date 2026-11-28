package com.deep.expense.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.Time
import com.deep.expense.ui.*
import com.deep.expense.ui.Label
import com.deep.expense.util.Fmt
import java.time.LocalDate
import java.time.YearMonth

/** Axio's Spends view: month switcher, spends/income toggle, categories, merchants and day-grouped transactions. */
@Composable
fun SpendsScreen(nav: NavController) {
    val facts = rememberFacts()
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    var ym by kept("ym") { YearMonth.now(Time.IST) }
    var mode by kept("mode") { "Spends" }
    var view by kept("view") { "Categories" }
    var acct by kept("acct") { "All accounts" }
    var hideOneTime by kept("h1") { false }
    val r = Time.month(ym)
    val minYm = YearMonth.from(Time.date(Store.prefs.historyStart.coerceAtLeast(0)))
    val income = mode == "Income"
    val acctLabels = remember(accounts) { listOf("All accounts") + accounts.values.filter { it.mergedInto == null && !it.hidden }.map { Store.repo.accountLabel(it.accountKey, accounts) }.distinct() }
    val rows = remember(facts, ym, mode, acct, hideOneTime) {
        facts.filter { it.at in r && it.isLive && (acct == "All accounts" || it.account == acct) &&
            if (income) it.flow == com.deep.expense.core.model.FlowType.INCOME else it.countsAsSpend && !(hideOneTime && com.deep.expense.core.ledger.Categories.isOneTime(it.category)) }
    }
    val total = rows.sumOf { it.amount }
    val prev = remember(facts, ym, mode, acct) {
        val p = Time.month(ym.minusMonths(1))
        facts.filter { it.at in p && it.isLive && (acct == "All accounts" || it.account == acct) && if (income) it.flow == com.deep.expense.core.model.FlowType.INCOME else it.countsAsSpend }.sumOf { it.amount }
    }
    val today = LocalDate.now(Time.IST)
    val days = if (ym == YearMonth.from(today)) today.dayOfMonth else ym.lengthOfMonth()

    Screen(mode, actions = {
        IconButton(onClick = { nav.navigate("activity") }) { Icon(Icons.Default.Search, "Search") }
        IconButton(onClick = { nav.navigate("add") }) { Icon(Icons.Default.Add, "Add") }
    }) {
        item {
            MonthSwitcher(ym, { ym = it }, minYm)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chips(listOf("Spends", "Income"), mode) { mode = it } }
            AxCard {
                BigAmount(if (income) "Received" else "Spent", total, "${rows.size} ${if (income) "credits" else "spends"} · ${Fmt.money(total / days.coerceAtLeast(1))}/day")
                Row(verticalAlignment = Alignment.CenterVertically) { Muted("vs last month ${Fmt.money(prev)}  "); if (!income) Delta(total, prev) }
                Spacer(Modifier.height(8.dp))
                Picker("Account", acct, acctLabels, { it }, { acct = it }, Modifier.fillMaxWidth())
                if (!income) {
                    val oneTime = remember(facts, ym) { facts.filter { it.at in r && it.isLive && it.countsAsSpend && com.deep.expense.core.ledger.Categories.isOneTime(it.category) }.sumOf { it.amount } }
                    if (oneTime > 0) SettingSwitch("Hide one-time purchases", "${Fmt.money(oneTime)} of big one-time spends this month", hideOneTime) { hideOneTime = it }
                }
            }
            AxCard {
                CardHeader(if (income) "Credits by day" else "Spends by day")
                val byDay = remember(rows, ym) { (1..ym.lengthOfMonth()).map { d -> val r0 = Time.days(ym.atDay(d), ym.atDay(d).plusDays(1)); rows.filter { it.at in r0 }.sumOf { it.amount } } }
                DailyBars(byDay, if (ym == YearMonth.from(today)) today.dayOfMonth - 1 else null, color = if (income) Palette.down else Palette.blue)
            }
            AxCard {
                CardHeader(if (income) "Credit calendar" else "Spend calendar")
                val days = remember(rows, ym) { (1..ym.lengthOfMonth()).map { d -> val r0 = Time.days(ym.atDay(d), ym.atDay(d).plusDays(1)); rows.filter { it.at in r0 }.sumOf { it.amount } } }
                SpendHeatmap(ym, days)
            }
            if (!income) AxCard {
                CardHeader("Spending by weekday")
                val wk = remember(rows) { (1..7).map { dow -> rows.filter { Time.date(it.at).dayOfWeek.value == dow }.sumOf { it.amount } } }
                WeekdayBars(wk)
            }
            Chips(listOf("Categories", "Merchants", "Transactions"), view) { view = it }
            Spacer(Modifier.height(4.dp))
        }
        when (view) {
            "Categories" -> {
                val cats = rows.groupBy { it.category }.map { (k, v) -> Triple(k, v.sumOf { it.amount }, v.size) }.sortedByDescending { it.second }
                if (cats.isEmpty()) item { EmptyNote(if (income) "No credits this month" else "No spends this month") }
                else item {
                    var sel by remember(ym, mode) { mutableStateOf<String?>(null) }
                    AxCard {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val sl = cats.take(7).map { DonutSlice(com.deep.expense.core.ledger.Categories.name(it.first), it.second, CatStyle.color(it.first), it.first) } +
                                listOfNotNull(cats.drop(7).sumOf { it.second }.takeIf { it > 0 }?.let { DonutSlice("Others", it, Palette.faint) })
                            val s = cats.firstOrNull { it.first == sel }
                            DonutChart(sl, s?.let { com.deep.expense.core.ledger.Categories.name(it.first) } ?: (if (income) "Received" else "Spent"),
                                Fmt.money(s?.second ?: total), 210.dp, sel) { sel = it }
                        }
                        Spacer(Modifier.height(10.dp))
                        StackBar(cats.map { DonutSlice(it.first, it.second, CatStyle.color(it.first), it.first) })
                    }
                }
                item {
                    val six = (5 downTo 0).map { ym.minusMonths(it.toLong()) }
                    AxCard {
                        CardHeader("Category trends · 6 months")
                        cats.take(5).forEach { (k, amt, _) ->
                            val series = six.map { m -> val rr = Time.month(m); facts.filter { it.at in rr && it.isLive && it.category == k && (if (income) it.flow == com.deep.expense.core.model.FlowType.INCOME else it.countsAsSpend) }.sumOf { it.amount } }
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                CatIcon(k, 30.dp); Spacer(Modifier.width(10.dp))
                                Text(com.deep.expense.core.ledger.Categories.name(k), Modifier.weight(1f), fontSize = 13.sp, maxLines = 1)
                                Sparkline(series, Modifier.width(90.dp).height(28.dp), CatStyle.color(k))
                                Spacer(Modifier.width(10.dp))
                                Text(Fmt.compact(amt), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            }
                        }
                    }
                }
                items(cats, key = { "c" + it.first }) { (k, amt, n) ->
                    CategoryLine(k, amt, n, total.coerceAtLeast(1)) {
                        Drill.pending = Drill.Filter("${com.deep.expense.core.ledger.Categories.name(k)} · ${ym.month.name.lowercase().replaceFirstChar { it.uppercase() }}", category = k, from = r.from, to = r.to,
                            account = if (acct == "All accounts") null else acct); nav.navigate("activity")
                    }
                }
            }
            "Merchants" -> {
                val ms = rows.groupBy { it.merchant ?: it.person ?: "Unknown" }.map { (k, v) -> Triple(k, v.sumOf { it.amount }, v) }.sortedByDescending { it.second }
                items(ms, key = { "m" + it.first }) { (name, amt, list) ->
                    Row(Modifier.fillMaxWidth().clickable { if (name != "Unknown") nav.navigate("merchant/${enc(name)}") }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val cat = list.groupBy { it.category }.maxByOrNull { it.value.size }?.key
                        CatIcon(cat, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) { Text(name, maxLines = 1); Text("x${list.size} · ${com.deep.expense.core.ledger.Categories.name(cat)}", color = Palette.muted, fontSize = 12.sp) }
                        Column(horizontalAlignment = Alignment.End) { Text(Fmt.money(amt)); Text("%.1f%%".format(amt * 100.0 / total.coerceAtLeast(1)), color = Palette.faint, fontSize = 11.sp) }
                    }
                }
            }
            else -> {
                val ids = rows.map { it.id }.toHashSet()
                val list = txns.filter { it.id in ids }
                if (list.isEmpty()) item { EmptyNote("Nothing here") }
                list.groupBy { dayLabel(it.at) }.forEach { (day, l) ->
                    item(key = "d$day") {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp)) { Label(day, Modifier.weight(1f)); Muted(Fmt.money(l.filter { it.countsAsSpend || income }.sumOf { it.amount })) }
                    }
                    items(l, key = { it.id }) { t -> AxTxnRow(t, accounts) { nav.navigate("txn/${t.id}") } }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { nav.navigate("insights") }) { Text("See trends →", color = Palette.gold) }
        }
    }
}
