package com.deep.expense.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.Budget
import com.deep.expense.core.insights.Budgets
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.sms.Sync
import com.deep.expense.ui.Delta
import com.deep.expense.ui.Drill
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import com.deep.expense.ui.Row2
import com.deep.expense.ui.Screen
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** G1 home + L5 blind-spot banner + peeks into review, commitments and budgets. */
@Composable
fun HomeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val facts = rememberFacts()
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    val reviewCount by remember { Store.repo.dao.reviewCount() }.collectAsStateWithLifecycle(0)
    val notices by remember { Store.repo.dao.noticesFlow() }.collectAsStateWithLifecycle(emptyList())
    val budgets by remember { Store.repo.dao.budgetsFlow() }.collectAsStateWithLifecycle(emptyList())
    val progress by Sync.progress.collectAsStateWithLifecycle()
    val updating by Store.repo.updating.collectAsStateWithLifecycle()
    val people = remember(txns) { summarisePeople(txns) }
    val uncat = remember(facts) { facts.filter { it.isLive && it.countsAsSpend && it.category == Categories.UNCATEGORISED && it.at >= Time.month(YearMonth.now(Time.IST)).from }.sumOf { it.amount } }
    val today = LocalDate.now(Time.IST)
    val ym = YearMonth.from(today)
    val home = remember(facts) { Insights.home(facts, today) }
    val monthRange = Time.month(ym)

    val blindSpots = remember(txns, accounts, facts) {
        val out = mutableListOf<String>()
        if (txns.any { it.channel == "UPI_LITE" || it.accountKey == "upilite" } && txns.none { it.accountKey == "upilite" && it.source == "IMPORT" })
            out += "You use UPI Lite: individual Lite payments don't get bank SMS. Import your UPI-app statement to itemise them."
        val cash = Insights.unallocatedCash(facts, monthRange)
        if (cash > 0) out += "${Fmt.money(cash)} of cash withdrawn this month isn't accounted for. Add cash spends or leave it as ‘unallocated cash’."
        val stale = accounts.values.filter { it.confirmedOwn != false && it.mergedInto == null && it.lastSeen > 0 && System.currentTimeMillis() - it.lastSeen > 30L * 86_400_000 && it.accountKey !in setOf("cash", "upilite") }
        if (stale.isNotEmpty()) out += "No SMS in 30 days from ${stale.take(2).joinToString { Store.repo.accountLabel(it.accountKey, accounts) }}. Alerts may have moved to RCS or the app — check Coverage."
        out
    }

    Screen("This month", actions = {
        IconButton(onClick = { scope.launch { Sync.sweep(ctx) } }) { Icon(Icons.Default.Refresh, "Check for new SMS") }
        IconButton(onClick = { nav.navigate("add") }) { Icon(Icons.Default.Add, "Add") }
    }) {
        item {
            if (progress.running) { Muted("${progress.phase}… ${progress.read}"); LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp)) }
            else if (updating) Muted("Updating your totals…")
            Spacer(Modifier.height(8.dp))
            Label("True spend · ${ym.month.name.lowercase().replaceFirstChar { it.uppercase() }} so far")
            Text(Fmt.money(home.mtd), style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(4.dp))
            Row { Muted("vs same day last month "); Delta(home.mtd, home.sameDayLastMonth) }
            Muted("Projected month-end ${Fmt.money(home.projected)}" + if (home.refundsMtd > 0) " · refunds ${Fmt.money(home.refundsMtd)} already netted" else "")
        }
        if (people.isNotEmpty() || uncat > 0) item {
            Spacer(Modifier.height(12.dp))
            Panel(onClick = { nav.navigate("tidy") }) {
                if (people.isNotEmpty()) {
                    Text("${Fmt.money(people.sumOf { it.out })} sent to ${people.size} people isn't counted yet", color = Palette.gold)
                    Muted("Tell the app who's you, family, rent or a shop. The top ${minOf(10, people.size)} take about a minute.")
                }
                if (uncat > 0) Muted("${Fmt.money(uncat)} this month has no category — tap to sort it.")
            }
        }
        if (reviewCount > 0) item {
            Spacer(Modifier.height(12.dp))
            Panel(onClick = { nav.navigate("review") }) { Text("$reviewCount message${if (reviewCount == 1) "" else "s"} to review", color = Palette.gold); Muted("Unparsed or low-confidence money messages. One tap each.") }
        }
        blindSpots.forEach { b -> item { Panel { Text("Blind spot", color = Palette.up); Muted(b) } } }
        item {
            Label("Top movers vs last month")
            if (home.movers.isEmpty()) Muted("Nothing yet")
            home.movers.forEach { m ->
                Row2(Categories.name(m.key), (if (m.delta >= 0) "+" else "−") + Fmt.money(kotlin.math.abs(m.delta)), "${Fmt.money(m.now)} now · ${Fmt.money(m.before)} then",
                    rightColor = if (m.delta > 0) Palette.up else Palette.down) {
                    Drill.pending = Drill.Filter(Categories.name(m.key), category = m.key, from = monthRange.from, to = monthRange.to); nav.navigate("activity")
                }
            }
        }
        item {
            Label("Where it went")
            Insights.breakdown(facts, monthRange, "category").take(5).forEach { s ->
                Row2(s.key, Fmt.money(s.amount), "${s.count} transactions")
            }
            Spacer(Modifier.height(4.dp))
            androidx.compose.material3.TextButton(onClick = { nav.navigate("breakdown") }) { Text("See full breakdown →", color = Palette.gold) }
        }
        val upcoming = notices.filter { it.type == "MANDATE_PREDEBIT" && (it.dueDate ?: it.at) >= System.currentTimeMillis() - 86_400_000 }.sortedBy { it.dueDate ?: it.at }
        if (upcoming.isNotEmpty()) item {
            Label("Upcoming auto-debits")
            upcoming.take(3).forEach { n -> Row2(n.merchant ?: "Auto-debit", n.amount?.let { Fmt.money(it) } ?: "—", "on ${Fmt.date(n.dueDate ?: n.at)}") }
        }
        if (budgets.isNotEmpty()) item {
            Label("Budgets")
            val st = Budgets.status(facts, budgets.map { Budget(it.category, it.limitPaise, it.rollover) }, ym, today)
            st.sortedByDescending { it.pct }.take(3).forEach { s ->
                Row2(Categories.name(s.budget.category), "${s.pct}%", "${Fmt.money(s.spent)} of ${Fmt.money(s.available)}", rightColor = if (s.pct >= 100) Palette.up else if (s.pct >= 80) Palette.gold else Palette.text)
            }
        }
        item {
            Label("Recent")
            txns.filter { it.live }.take(6).forEach { t ->
                Row2(t.merchant ?: t.person ?: Categories.name(t.category), (if (t.direction == "CREDIT") "+" else "") + Fmt.money(t.amount),
                    "${Fmt.shortDate(t.at)} · ${Categories.name(t.category)}", rightColor = if (t.direction == "CREDIT") Palette.down else Palette.text) { nav.navigate("txn/${t.id}") }
            }
            Spacer(Modifier.width(1.dp))
        }
    }
}
