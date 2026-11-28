package com.deep.expense.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.bills.BillStatus
import com.deep.expense.bills.Bills
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.sms.Sync
import com.deep.expense.ui.*
import com.deep.expense.ui.Label
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Axio-style home: month summary, nudges, accounts, bills due, top categories, recent transactions. */
@Composable
fun HomeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val facts = rememberFacts()
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    val reviewCount by remember { Store.repo.dao.reviewCount() }.collectAsStateWithLifecycle(0)
    val missed by remember { Store.repo.dao.missedFlow() }.collectAsStateWithLifecycle(emptyList())
    val notices by remember { Store.repo.dao.noticesFlow() }.collectAsStateWithLifecycle(emptyList())
    val reminders by remember { Store.repo.dao.remindersFlow() }.collectAsStateWithLifecycle(emptyList())
    val progress by Sync.progress.collectAsStateWithLifecycle()
    val updating by Store.repo.updating.collectAsStateWithLifecycle()
    val today = LocalDate.now(Time.IST)
    val ym = YearMonth.from(today)
    val month = Time.month(ym)
    val regular = remember(facts) { facts.filter { !Categories.isOneTime(it.category) } }
    val home = remember(regular) { Insights.home(regular, today) }
    val oneTime = remember(facts) { facts.filter { it.at in month && it.isLive && it.countsAsSpend && Categories.isOneTime(it.category) }.sumOf { it.amount } }
    val income = remember(facts) { facts.filter { it.at in month && it.isLive && it.flow == com.deep.expense.core.model.FlowType.INCOME }.sumOf { it.amount } }
    val bills = remember(reminders, notices, txns) { Bills.build(reminders, notices, txns, ym.minusMonths(1), ym.plusMonths(1), today) }
    val openBills = bills.filter { it.status != BillStatus.PAID && !it.income }
    val budget = Store.prefs.overallBudget
    val daysLeft = (ym.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)
    val committed = openBills.filter { !it.due.isAfter(ym.atEndOfMonth()) }.sumOf { it.amount ?: 0L }

    val hour = java.time.LocalTime.now(Time.IST).hour
    Screen(when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }, actions = {
        IconButton(onClick = { nav.navigate("activity") }) { Icon(Icons.Default.Search, "Search") }
        IconButton(onClick = { scope.launch { Sync.sweep(ctx) } }) { Icon(Icons.Default.Refresh, "Check for new SMS") }
        IconButton(onClick = { nav.navigate("add") }) { Icon(Icons.Default.Add, "Add") }
    }) {
        item {
            if (progress.running) { Muted("${progress.phase}… ${progress.read}"); LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp)) }
            else if (updating) Muted("Updating your totals…")
        }
        // ---- hero: glowing gradient card with count-up total and this month's daily sparkline
        item {
            val w = androidx.compose.ui.graphics.Color.White
            val daily = remember(regular) { (1..today.dayOfMonth).map { d -> Insights.spend(regular, Time.days(ym.atDay(d), ym.atDay(d).plusDays(1))) } }
            GlowCard(listOf(androidx.compose.ui.graphics.Color(0xFF6A11CB), androidx.compose.ui.graphics.Color(0xFF2575FC), androidx.compose.ui.graphics.Color(0xFF00C6FF)),
                onClick = { nav.navigate("spends") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Spent in ${ym.format(DateTimeFormatter.ofPattern("MMMM"))}", color = w.copy(alpha = 0.9f), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    val diff = home.mtd - home.sameDayLastMonth
                    Text((if (diff >= 0) "▲ " else "▼ ") + Fmt.compact(kotlin.math.abs(diff)), color = w, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(w.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
                CountUpMoney(home.mtd, androidx.compose.ui.text.TextStyle(fontSize = 42.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-1).sp), w)
                Text("vs ${Fmt.money(home.sameDayLastMonth)} by this day last month", color = w.copy(alpha = 0.8f), fontSize = 12.sp)
                if (oneTime > 0) Text("+ ${Fmt.money(oneTime)} one-time purchases, kept out", color = w.copy(alpha = 0.9f), fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Sparkline(daily, Modifier.fillMaxWidth().height(54.dp))
                Spacer(Modifier.height(10.dp))
                if (budget > 0) {
                    val frac = (home.mtd.toFloat() / budget).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).background(w.copy(alpha = 0.22f))) {
                        Box(Modifier.fillMaxWidth(frac).height(8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Palette.lime, Palette.limeEnd))))
                    }
                    Spacer(Modifier.height(6.dp))
                    val safe = ((budget - home.mtd - committed) / daysLeft).coerceAtLeast(0)
                    Row {
                        Text(if (home.mtd > budget) "Over by ${Fmt.money(home.mtd - budget)}" else "${(frac * 100).toInt()}% of ${Fmt.compact(budget)} budget", color = w.copy(alpha = 0.9f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text("Safe: ${Fmt.money(safe)}/day", color = w, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                } else Text("Set a monthly budget →", color = w, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.clickable { nav.navigate("plan") })
            }
        }
        // ---- colourful stat tiles
        item {
            val saved = income - home.mtd
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Income", Fmt.compact(income), "this month", androidx.compose.ui.graphics.Color(0xFF00E676), Modifier.weight(1f))
                StatTile("Projected", Fmt.compact(home.projected), "by month end", androidx.compose.ui.graphics.Color(0xFFFFB300), Modifier.weight(1f))
                StatTile(if (saved >= 0) "Saved" else "Overspent", Fmt.compact(kotlin.math.abs(saved)), "income − spends",
                    if (saved >= 0) androidx.compose.ui.graphics.Color(0xFF00B0FF) else androidx.compose.ui.graphics.Color(0xFFFF5252), Modifier.weight(1f))
            }
        }
        // ---- the one habit that keeps totals right
        val queue = toTagQueue(txns, Store.prefs.historyStart)
        if (queue.isNotEmpty()) item {
            AxCard(onClick = { nav.navigate("quicktag") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${queue.size} transactions to tag", style = MaterialTheme.typography.titleMedium)
                        Muted("${Fmt.money(queue.sumOf { it.amount })} · biggest first · about ${(queue.size / 6).coerceAtLeast(1)} min")
                    }
                    Button(onClick = { nav.navigate("quicktag") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) { Text("Tag now") }
                }
                Spacer(Modifier.height(8.dp))
                queue.take(3).forEach { t -> AxTxnRow(t, accounts, showDate = true) { nav.navigate("quicktag") } }
            }
        }
        // ---- pace chart
        item {
            AxCard(onClick = { nav.navigate("spends") }) {
                CardHeader("Spending pace", "Details ›") { nav.navigate("spends") }
                val pace = remember(regular) {
                    fun daily(y: YearMonth) = (1..y.lengthOfMonth()).map { d -> Insights.spend(facts, Time.days(y.atDay(d), y.atDay(d).plusDays(1))) }
                    fun daily2(y: YearMonth) = (1..y.lengthOfMonth()).map { d -> Insights.spend(regular, Time.days(y.atDay(d), y.atDay(d).plusDays(1))) }
                    daily2(ym) to daily2(ym.minusMonths(1))
                }
                CumulativeChart(pace.first, pace.second, today.dayOfMonth)
            }
        }
        if (missed.isNotEmpty() || reviewCount > 0) item {
            AxCard(onClick = { nav.navigate("missed") }) {
                Text("${missed.size.coerceAtLeast(reviewCount)} bank SMS may be missed transactions", color = Palette.gold)
                Muted("Check and add them in one tap")
            }
        }
        // ---- savings gauge + bills at a glance
        if (income > 0) item {
            AxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val rate = ((income - home.mtd).toFloat() / income).coerceIn(-1f, 1f)
                    RadialGauge(rate.coerceAtLeast(0f), "${(rate * 100).toInt()}%", "saved", 116.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Savings rate", style = MaterialTheme.typography.titleMedium)
                        Muted(when { rate >= 0.3f -> "Excellent — you're keeping ${(rate * 100).toInt()}% of what came in."; rate >= 0.1f -> "Healthy. Aim for 30%+."
                            rate >= 0f -> "Thin margin this month."; else -> "Spending is above income this month." })
                        Spacer(Modifier.height(6.dp))
                        Text("In ${Fmt.compact(income)} · Out ${Fmt.compact(home.mtd)}", fontSize = 12.sp, color = Palette.muted)
                    }
                }
            }
        }
        // ---- daily heatmap
        item {
            AxCard {
                CardHeader("Daily spends", "Spends ›") { nav.navigate("spends") }
                val byDay = remember(regular) { (1..ym.lengthOfMonth()).map { d -> Insights.spend(regular, Time.days(ym.atDay(d), ym.atDay(d).plusDays(1))) } }
                SpendHeatmap(ym, byDay)
            }
        }
        // ---- top merchants
        item {
            val top = remember(regular) {
                regular.filter { it.at in month && it.isLive && it.countsAsSpend && (it.merchant ?: it.person) != null }
                    .groupBy { (it.merchant ?: it.person)!! }.map { (k, v) -> Triple(k, v.sumOf { it.amount }, v.groupBy { it.category }.maxBy { it.value.size }.key) }
                    .sortedByDescending { it.second }.take(5)
            }
            if (top.isNotEmpty()) AxCard {
                CardHeader("Top merchants", "All ›") { nav.navigate("merchants") }
                RankBars(top.map { Triple(it.first, it.second, CatStyle.color(it.third)) }, icon = { i -> CatIcon(top[i].third, 32.dp) }) { i -> nav.navigate("merchant/${enc(top[i].first)}") }
            }
        }
        // ---- accounts
        item {
            AxCard {
                CardHeader("Accounts", "All accounts ›") { nav.navigate("accounts") }
                val list = remember(accounts, txns) { accountSummaries(accounts, txns, month.from) }.take(4)
                if (list.isEmpty()) Muted("Accounts appear here as bank SMS arrive")
                list.forEach { s -> AccountLine(s) { nav.navigate("account/${enc(s.account.accountKey)}") } }
            }
        }
        // ---- bills
        item {
            AxCard {
                val overdue = openBills.count { it.status == BillStatus.OVERDUE }
                CardHeader(if (overdue > 0) "Bills · $overdue overdue" else "Bills due", "All bills ›") { nav.navigate("bills") }
                val next = openBills.take(3)
                if (next.isEmpty()) Muted("No pending bills. Add reminders for rent, EMIs or insurance in Bills.")
                next.forEach { b -> BillLine(b, accounts, today) { nav.navigate("bills") } }
            }
        }
        // ---- categories
        item {
            AxCard(onClick = { nav.navigate("spends") }) {
                CardHeader("Where it went", "Spends ›") { nav.navigate("spends") }
                val cats = remember(facts) { categorySlices(facts, month.from, month.to) }
                val total = cats.sumOf { it.amount }.coerceAtLeast(1)
                if (cats.isEmpty()) Muted("No spends yet this month")
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    val top = cats.take(5)
                    val slices = top.map { DonutSlice(Categories.name(it.key), it.amount, CatStyle.color(it.key), it.key) } +
                        listOfNotNull(cats.drop(5).sumOf { it.amount }.takeIf { it > 0 }?.let { DonutSlice("Others", it, Palette.faint) })
                    DonutChart(slices, "This month", Fmt.compact(total), 140.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        top.forEach { s ->
                            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(CatStyle.icon(s.key), null, tint = CatStyle.color(s.key), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(Categories.name(s.key), Modifier.weight(1f), fontSize = 12.sp, maxLines = 1)
                                Text("${s.amount * 100 / total}%", fontSize = 12.sp, color = Palette.muted)
                            }
                        }
                    }
                }
            }
        }
        // ---- recent
        item {
            AxCard {
                CardHeader("Recent transactions", "See all ›") { nav.navigate("activity") }
                txns.filter { it.live }.take(6).forEach { t -> AxTxnRow(t, accounts, showDate = true) { nav.navigate("txn/${t.id}") } }
            }
        }
    }
}

data class AccountSummary(val account: com.deep.expense.data.AccountEntity, val balance: Long?, val balanceAt: Long?, val spent: Long, val label: String)

fun accountSummaries(accounts: Map<String, com.deep.expense.data.AccountEntity>, txns: List<com.deep.expense.data.TxnEntity>, monthFrom: Long): List<AccountSummary> {
    val byAcct = txns.groupBy { t -> var k = t.accountKey; var hops = 0; while (k != null && hops < 5) { val m = accounts[k]?.mergedInto ?: break; k = m; hops++ }; k }
    return accounts.values.filter { it.mergedInto == null && !it.hidden && it.confirmedOwn != false }.map { a ->
        val list = byAcct[a.accountKey].orEmpty()
        val bal = list.filter { it.balanceAfter != null }.maxByOrNull { it.at }
        AccountSummary(a, bal?.balanceAfter, bal?.at, list.filter { it.at >= monthFrom && it.countsAsSpend }.sumOf { it.amount }, Store.repo.accountLabel(a.accountKey, accounts))
    }.sortedWith(compareByDescending<AccountSummary> { it.spent }.thenByDescending { it.account.lastSeen })
}

@Composable
fun AccountLine(s: AccountSummary, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        InitialIcon(s.account.institution ?: s.label, accountColor(s.account), 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.label, maxLines = 1)
            Text(if (s.balance != null) "Bal ${Fmt.money(s.balance, true)} · ${Fmt.shortDate(s.balanceAt!!)}" else s.account.type.lowercase().replace('_', ' '), color = Palette.muted, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.End) { Text(Fmt.money(s.spent)); Text("spent", color = Palette.faint, fontSize = 11.sp) }
    }
}

@Composable
fun BillLine(b: com.deep.expense.bills.Bill, accounts: Map<String, com.deep.expense.data.AccountEntity>, today: LocalDate, onClick: () -> Unit) {
    val days = b.daysFrom(today)
    val (txt, col) = when (b.status) {
        BillStatus.PAID -> "Paid" to Palette.down
        BillStatus.OVERDUE -> "Overdue ${-days}d" to Palette.up
        BillStatus.DUE_SOON -> (if (days == 0L) "Due today" else "In $days days") to Palette.gold
        BillStatus.UPCOMING -> "In $days days" to Palette.muted
    }
    val title = if (b.source == "card") Store.repo.accountLabel(b.accountKey, accounts) else b.title
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Bubble(when (b.source) { "card" -> "💳"; "autodebit" -> "🔁"; else -> if (b.income) "💰" else "🧾" },
            b.color?.let { androidx.compose.ui.graphics.Color(it) } ?: col, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1)
            Text(b.due.format(DateTimeFormatter.ofPattern("d MMM")) + when (b.source) { "card" -> " · card bill"; "autodebit" -> " · auto-debit"; else -> if (b.income) " · income" else "" },
                color = Palette.muted, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(b.amount?.let { Fmt.money(it) } ?: "—")
            StatusChip(txt, col)
        }
    }
}

fun categorySlices(facts: List<com.deep.expense.core.insights.Fact>, from: Long, to: Long, income: Boolean = false) =
    facts.filter { it.at in from until to && it.isLive && if (income) it.flow == com.deep.expense.core.model.FlowType.INCOME else it.countsAsSpend }
        .groupBy { it.category }.map { (k, v) -> com.deep.expense.core.insights.Slice(k, v.sumOf { it.amount }, v.size) }.sortedByDescending { it.amount }

@Composable
fun CategoryLine(cat: String, amount: Long, count: Int, total: Long, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CatIcon(cat, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row { Text(Categories.name(cat), Modifier.weight(1f), maxLines = 1); Text(Fmt.money(amount)) }
            Spacer(Modifier.height(4.dp))
            ThinBar(amount.toFloat() / total, CatStyle.color(cat))
            Spacer(Modifier.height(2.dp))
            Text("${count} spends · ${"%.1f".format(amount * 100.0 / total)}% of total", color = Palette.faint, fontSize = 11.sp)
        }
    }
}
