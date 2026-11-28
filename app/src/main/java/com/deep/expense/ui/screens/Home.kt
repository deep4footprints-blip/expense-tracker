package com.deep.expense.ui.screens

import androidx.compose.foundation.clickable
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
    val home = remember(facts) { Insights.home(facts, today) }
    val income = remember(facts) { facts.filter { it.at in month && it.isLive && it.flow == com.deep.expense.core.model.FlowType.INCOME }.sumOf { it.amount } }
    val people = remember(txns) { summarisePeople(txns) }
    val uncat = remember(facts) { facts.filter { it.isLive && it.countsAsSpend && it.category == Categories.UNCATEGORISED && it.at in month } }
    val bills = remember(reminders, notices, txns) { Bills.build(reminders, notices, txns, ym.minusMonths(1), ym.plusMonths(1), today) }
    val openBills = bills.filter { it.status != BillStatus.PAID && !it.income }
    val budget = Store.prefs.overallBudget
    val daysLeft = (ym.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)
    val committed = openBills.filter { !it.due.isAfter(ym.atEndOfMonth()) }.sumOf { it.amount ?: 0L }

    Screen("Home", actions = {
        IconButton(onClick = { nav.navigate("activity") }) { Icon(Icons.Default.Search, "Search") }
        IconButton(onClick = { scope.launch { Sync.sweep(ctx) } }) { Icon(Icons.Default.Refresh, "Check for new SMS") }
        IconButton(onClick = { nav.navigate("add") }) { Icon(Icons.Default.Add, "Add") }
    }) {
        item {
            if (progress.running) { Muted("${progress.phase}… ${progress.read}"); LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp)) }
            else if (updating) Muted("Updating your totals…")
        }
        // ---- summary card
        item {
            AxCard(onClick = { nav.navigate("spends") }) {
                BigAmount("Spent in ${ym.format(DateTimeFormatter.ofPattern("MMMM"))}", home.mtd)
                Row(verticalAlignment = Alignment.CenterVertically) { Muted("vs same day last month "); Delta(home.mtd, home.sameDayLastMonth) }
                if (budget > 0) {
                    Spacer(Modifier.height(12.dp))
                    val frac = home.mtd.toFloat() / budget
                    ThinBar(frac, if (frac >= 1f) Palette.up else if (frac >= 0.8f) Palette.gold else Palette.down)
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Muted(if (home.mtd > budget) "Over spent by ${Fmt.money(home.mtd - budget)}" else "of ${Fmt.money(budget)} budget", Modifier.weight(1f))
                        val safe = ((budget - home.mtd - committed) / daysLeft).coerceAtLeast(0)
                        Text("Safe to spend ${Fmt.money(safe)}/day", color = Palette.gold, fontSize = 13.sp)
                    }
                } else Text("Set a monthly budget", color = Palette.gold, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp).clickable { nav.navigate("plan") })
                Spacer(Modifier.height(12.dp))
                Row {
                    Column(Modifier.weight(1f)) { Muted("Income"); Text(Fmt.money(income), color = Palette.down) }
                    Column(Modifier.weight(1f)) { Muted("Projected spend"); Text(Fmt.money(home.projected)) }
                    Column(Modifier.weight(1f)) { Muted("Bills left"); Text(Fmt.money(committed)) }
                }
            }
        }
        // ---- nudges (Axio's "Categorize quickly!" and missed-transaction prompts)
        if (people.isNotEmpty()) item {
            AxCard(onClick = { nav.navigate("tidy") }) {
                Text("${Fmt.money(people.sumOf { it.out })} sent to ${people.size} people isn't counted yet", color = Palette.gold)
                Muted("Tag each person once: family, rent, a shop, or you. The app remembers.")
            }
        }
        if (uncat.isNotEmpty()) item {
            AxCard(onClick = { Drill.pending = Drill.Filter("Uncategorised", category = Categories.UNCATEGORISED, from = month.from, to = month.to); nav.navigate("activity") }) {
                Text("Categorize quickly!", color = Palette.gold)
                Muted("${uncat.size} spends worth ${Fmt.money(uncat.sumOf { it.amount })} this month have no category")
            }
        }
        if (missed.isNotEmpty() || reviewCount > 0) item {
            AxCard(onClick = { nav.navigate("missed") }) {
                Text("${missed.size.coerceAtLeast(reviewCount)} bank SMS may be missed transactions", color = Palette.gold)
                Muted("Check and add them in one tap")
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
                CardHeader("Top categories", "Spends ›") { nav.navigate("spends") }
                val cats = remember(facts) { categorySlices(facts, month.from, month.to) }
                val total = cats.sumOf { it.amount }.coerceAtLeast(1)
                if (cats.isEmpty()) Muted("No spends yet this month")
                cats.take(4).forEach { s -> CategoryLine(s.key, s.amount, s.count, total) }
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
