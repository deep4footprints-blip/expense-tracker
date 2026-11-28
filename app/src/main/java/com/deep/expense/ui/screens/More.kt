package com.deep.expense.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import com.deep.expense.ui.AxCard
import com.deep.expense.ui.BigAmount
import com.deep.expense.ui.CardHeader
import com.deep.expense.ui.CategoryDialog
import com.deep.expense.ui.InitialIcon
import com.deep.expense.ui.accountColor
import com.deep.expense.ui.accountSwatches
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.BalanceChain
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.model.AccountType
import com.deep.expense.data.EventEntity
import com.deep.expense.ui.BarChart
import com.deep.expense.ui.BarRow
import com.deep.expense.ui.Divider
import com.deep.expense.ui.Drill
import com.deep.expense.ui.Label
import com.deep.expense.ui.LineChart
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import com.deep.expense.ui.Picker
import com.deep.expense.ui.Row2
import com.deep.expense.ui.Screen
import com.deep.expense.ui.TextPrompt
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun MoreScreen(nav: NavController) {
    val review by remember { Store.repo.dao.reviewCount() }.collectAsStateWithLifecycle(0)
    val missed by remember { Store.repo.dao.missedFlow() }.collectAsStateWithLifecycle(emptyList())
    Screen("More") {
        fun section(title: String, rows: List<Triple<String, String, String>>) {
            item(key = title) {
                Label(title)
                AxCard { rows.forEachIndexed { i, (t, s, r) -> Row2(t, "›", s) { nav.navigate(r) }; if (i < rows.lastIndex) Divider() } }
            }
        }
        section("Money", listOf(
            Triple("Trends", "Spends over weeks and months, by category", "insights"),
            Triple("Merchants", "Every merchant with totals and visits", "merchants"),
            Triple("Spend map", "Where you spent, on a map", "map"),
            Triple("Budgets and commitments", "Overall and category budgets, mandates, subscriptions", "plan"),
            Triple("People", "Who you pay and who pays you", "people"),
            Triple("Tags, trips and events", "Tag a date range, see its total", "events"),
        ))
        section("Tidy up", listOf(
            Triple("Missed transactions", if (missed.isNotEmpty()) "${missed.size} bank SMS to check" else "Report an SMS the app didn't track", "missed"),
            Triple("Review people and merchants", "Tag once — the app remembers", "tidy"),
            Triple("Review inbox", if (review > 0) "$review waiting" else "All clear", "review"),
            Triple("Categories", "Add your own, with a name and icon", "categories"),
            Triple("Rules", "Automatic categories and types", "rules"),
        ))
        section("Data", listOf(
            Triple("Import statements", "Bank, card and UPI-app statements · undo", "imports"),
            Triple("Coverage", "How much of your SMS was understood", "coverage"),
            Triple("Sender census", "Which banks and senders are on your phone", "census"),
            Triple("Settings", "Data window, summaries, lock, backup, export", "settings"),
        ))
    }
}

/** Axio-style accounts: balances and this month's spend, grouped by bank accounts, cards, wallets and cash. */
@Composable
fun AccountsScreen(nav: NavController, onBack: (() -> Unit)? = null) {
    val accounts = rememberAccounts()
    val txns = rememberTxns()
    hideAmounts()
    var showHidden by remember { mutableStateOf(false) }
    val month = Time.month(YearMonth.now(Time.IST))
    val sums = remember(accounts, txns) { accountSummaries(accounts, txns, month.from) }
    val hidden = accounts.values.filter { it.mergedInto == null && (it.hidden || it.confirmedOwn == false) }
    Screen("Accounts", onBack) {
        item {
            val bankBal = sums.filter { it.account.type == AccountType.SAVINGS.name || it.account.type == AccountType.UNKNOWN.name }.mapNotNull { it.balance }.sum()
            AxCard {
                BigAmount("Bank balance", bankBal, "Latest balance each bank reported by SMS")
                Muted("Spent this month across accounts: ${Fmt.money(sums.sumOf { it.spent })}")
            }
        }
        val groups = listOf(
            "Bank accounts" to setOf(AccountType.SAVINGS.name, AccountType.UNKNOWN.name), "Credit cards" to setOf(AccountType.CREDIT_CARD.name),
            "Wallets and prepaid" to setOf(AccountType.WALLET.name, AccountType.UPI_LITE.name), "Cash" to setOf(AccountType.CASH.name),
        )
        val grouped = groups.map { (title, types) -> title to sums.filter { it.account.type in types } }
        val other = sums.filter { s -> groups.none { s.account.type in it.second } }
        (grouped + listOf("Other" to other)).filter { it.second.isNotEmpty() }.forEach { (title, list) ->
            item(key = title) {
                AxCard {
                    CardHeader("$title (${list.size})")
                    list.forEach { s -> AccountLine(s) { nav.navigate("account/${enc(s.account.accountKey)}") } }
                }
            }
        }
        if (hidden.isNotEmpty()) item {
            TextButton(onClick = { showHidden = !showHidden }) { Text(if (showHidden) "Hide hidden accounts" else "Show ${hidden.size} hidden or not-mine accounts", color = Palette.muted) }
            if (showHidden) hidden.forEach { a -> Row2(Store.repo.accountLabel(a.accountKey, accounts), "›", if (a.hidden) "hidden" else "not mine") { nav.navigate("account/${enc(a.accountKey)}") } }
        }
    }
}

/** C1-C6, C4 balance history, C5 card cycle, L3 balance gaps. */
@Composable
fun AccountDetailScreen(nav: NavController, key: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val accounts = rememberAccounts()
    val txns = rememberTxns()
    val notices by remember { Store.repo.dao.noticesFlow() }.collectAsStateWithLifecycle(emptyList())
    hideAmounts()
    val a = accounts[key] ?: run { Screen("Account", onBack) { item { Muted("Loading…") } }; return }
    var rename by remember { mutableStateOf(false) }
    var limitDialog by remember { mutableStateOf(false) }
    var groupDialog by remember { mutableStateOf(false) }
    val mine = remember(txns, key) { txns.filter { it.accountKey == key || accounts[it.accountKey ?: ""]?.mergedInto == key }.sortedBy { it.at } }
    val gaps = remember(mine) {
        BalanceChain.gaps(key, mine.filter { it.status == "SUCCESS" && it.linkType != "DUPLICATE_OF" }.map {
            BalanceChain.Row(it.at, if (it.direction == "DEBIT") -it.amount else it.amount, it.balanceAfter)
        }).filter { kotlin.math.abs(it.gap) >= 500_00 }
    }
    val isCard = a.type == AccountType.CREDIT_CARD.name

    var colorDialog by remember { mutableStateOf(false) }
    var catDialog by remember { mutableStateOf(false) }
    var cycleDialog by remember { mutableStateOf(false) }
    fun save(x: com.deep.expense.data.AccountEntity) = scope.launch { Store.repo.updateAccount(x); Store.repo.scheduleRecompute(100) }
    Screen(Store.repo.accountLabel(key, accounts), onBack) {
        item {
            AxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InitialIcon(a.institution ?: key, accountColor(a), 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Store.repo.accountLabel(key, accounts), style = MaterialTheme.typography.titleMedium)
                        val bal = mine.lastOrNull { it.balanceAfter != null }
                        Muted(bal?.let { "Balance ${Fmt.money(it.balanceAfter!!, true)} on ${Fmt.date(it.at)}" } ?: a.type.lowercase().replace('_', ' '))
                    }
                }
            }
            Label("Account settings")
            SettingSwitch("Expense account", if (a.notExpense) "Transactions from this account are excluded from spends" else "Counted in total spends", !a.notExpense) { save(a.copy(notExpense = !it)) }
            SettingSwitch("Income account", if (a.notIncome) "Credits here are not counted as income" else "Credits here count as income", !a.notIncome) { save(a.copy(notIncome = !it)) }
            SettingSwitch("Hide account", if (a.hidden) "Hidden from all views and totals" else "Visible in all views", a.hidden) { save(a.copy(hidden = it)) }
            Row2("Default category", Categories.name(a.defaultCategory ?: Categories.UNCATEGORISED), "Used for spends here that nothing else categorises") { catDialog = true }
            Row2("Account colour", "●", "Shown on cards and lists", rightColor = accountColor(a)) { colorDialog = true }
            if (isCard) Row2("Billing cycle date", a.billingDay?.toString() ?: "Not set", "Day your statement is generated") { cycleDialog = true }
            if (key == "cash") SettingSwitch("Count ATM withdrawals as spend", if (Store.prefs.atmAsSpend) "Cash spends you add are not counted again" else "Only cash spends you add are counted", Store.prefs.atmAsSpend) {
                Store.prefs.atmAsSpend = it; Store.repo.scheduleRecompute(100)
            }
        }
        item {
            Label("Is this yours?")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("My account"); Muted("Turn off for accounts that only appear because someone paid you from them") }
                Switch(checked = a.confirmedOwn != false, onCheckedChange = { scope.launch { Store.repo.updateAccount(a.copy(confirmedOwn = it)) } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { rename = true }) { Text("Rename") }
                Picker("Type", a.type, AccountType.entries.map { it.name }, { it.lowercase().replace('_', ' ') }, { t -> scope.launch { Store.repo.updateAccount(a.copy(type = t)) } }, Modifier.weight(1f))
            }
            val others = accounts.values.filter { it.accountKey != key && it.mergedInto == null }.map { it.accountKey }
            if (others.isNotEmpty()) Picker("Merge into", a.mergedInto ?: "—", listOf("—") + others, { if (it == "—") "Don't merge" else Store.repo.accountLabel(it, accounts) },
                { m -> scope.launch { Store.repo.updateAccount(a.copy(mergedInto = if (m == "—") null else m)); if (m != "—") onBack() } }, Modifier.fillMaxWidth())
        }
        if (isCard) item {
            Label("Card cycle")
            val stmt = notices.filter { it.type == "CARD_STATEMENT" && it.accountKey == key }.maxByOrNull { it.at }
            val lastLimit = notices.filter { it.type == "LIMIT_SNAPSHOT" && it.accountKey == key }.maxByOrNull { it.at }?.availableLimit
            if (stmt != null) Row2("Last statement ${Fmt.date(stmt.at)}", (stmt.totalDue ?: stmt.amount)?.let { Fmt.money(it) } ?: "—",
                "min ${stmt.minDue?.let { Fmt.money(it) } ?: "—"} · due ${stmt.dueDate?.let { Fmt.date(it) } ?: "—"}")
            else Muted("No statement SMS seen yet")
            val limit = a.creditLimit
            if (limit != null && lastLimit != null) {
                val group = a.limitGroup?.let { g -> accounts.values.filter { it.limitGroup == g } } ?: listOf(a)
                Row2("Utilisation", "${((limit - lastLimit) * 100 / limit.coerceAtLeast(1))}%", "available ${Fmt.money(lastLimit)} of ${Fmt.money(limit)}" +
                    if (group.size > 1) " · shared by ${group.size} cards" else "")
            } else Muted(if (lastLimit != null) "Available limit ${Fmt.money(lastLimit)}. Set your total limit to see utilisation." else "")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { limitDialog = true }) { Text(if (a.creditLimit == null) "Set credit limit" else "Edit limit") }
                OutlinedButton(onClick = { groupDialog = true }) { Text(a.limitGroup?.let { "Shared limit: $it" } ?: "Shares a limit?") }
            }
        }
        item {
            Label("Balance history")
            val pts = mine.mapNotNull { it.balanceAfter }
            LineChart(pts.takeLast(120))
            pts.lastOrNull()?.let { Muted("Latest reported balance ${Fmt.money(it, true)}") }
        }
        item {
            Label("Missing transactions check")
            if (gaps.isEmpty()) Muted("Reported balances add up: no gaps over ₹500.")
            gaps.take(10).forEach { g ->
                Row2("${Fmt.date(g.fromAt)} → ${Fmt.date(g.toAt)}", (if (g.gap > 0) "+" else "−") + Fmt.money(kotlin.math.abs(g.gap)),
                    "Balance moved ${Fmt.money(kotlin.math.abs(g.gap))} more than your SMS explain. Import this period's statement to fill it.", rightColor = Palette.up) {
                    Drill.pending = Drill.Filter("Gap window", account = Store.repo.accountLabel(key, accounts), from = g.fromAt, to = g.toAt + 1); nav.navigate("activity")
                }
            }
        }
        item {
            Label("Recent")
            mine.asReversed().filter { it.live }.take(15).forEach { t -> TxnRow(t, accounts) { nav.navigate("txn/${t.id}") } }
        }
    }
    if (catDialog) CategoryDialog(a.defaultCategory, { catDialog = false }) { c -> catDialog = false; save(a.copy(defaultCategory = c)) }
    if (cycleDialog) TextPrompt("Statement day (1-28)", a.billingDay?.toString() ?: "", numeric = true, onDismiss = { cycleDialog = false }) { v ->
        cycleDialog = false; save(a.copy(billingDay = v.trim().toIntOrNull()?.coerceIn(1, 28)))
    }
    if (colorDialog) AlertDialog(onDismissRequest = { colorDialog = false }, title = { Text("Account colour") }, text = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            accountSwatches.forEach { c ->
                androidx.compose.foundation.layout.Box(Modifier.size(32.dp).clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color(c))
                    .clickable { colorDialog = false; save(a.copy(color = c)) })
            }
        }
    }, confirmButton = { TextButton(onClick = { colorDialog = false }) { Text("Close") } })
    if (rename) TextPrompt("Account name", a.displayName ?: "", "HDFC salary account", onDismiss = { rename = false }) { v -> rename = false; scope.launch { Store.repo.updateAccount(a.copy(displayName = v.ifBlank { null })) } }
    if (limitDialog) TextPrompt("Total credit limit (₹)", a.creditLimit?.let { (it / 100).toString() } ?: "", numeric = true, onDismiss = { limitDialog = false }) { v ->
        limitDialog = false; scope.launch { Store.repo.updateAccount(a.copy(creditLimit = Fmt.parseRupees(v))) }
    }
    if (groupDialog) TextPrompt("Shared limit group name", a.limitGroup ?: "", "e.g. hdfc-family", onDismiss = { groupDialog = false }) { v ->
        groupDialog = false; scope.launch { Store.repo.updateAccount(a.copy(limitGroup = v.trim().ifBlank { null })) }
    }
}

/** Axio-style merchant directory: search, period and sort, with visits and share of spend. */
@Composable
fun MerchantsScreen(nav: NavController, onBack: () -> Unit) {
    val facts = rememberFacts()
    hideAmounts()
    var q by remember { mutableStateOf("") }
    var period by kept("period") { "This month" }
    var sort by kept("sort") { "Most spent" }
    val now = LocalDate.now(Time.IST)
    val from = when (period) { "This month" -> Time.month(YearMonth.from(now)).from; "This FY" -> Time.fy(Time.fyOf(now)).from; else -> 0L }
    data class M(val name: String, val amount: Long, val visits: Int, val last: Long, val cat: String)
    val all = remember(facts, period) {
        facts.filter { it.isLive && it.countsAsSpend && it.at >= from && (it.merchant ?: it.person) != null }.groupBy { (it.merchant ?: it.person)!! }
            .map { (k, v) -> M(k, v.sumOf { it.amount }, v.size, v.maxOf { it.at }, v.groupBy { it.category }.maxBy { it.value.size }.key) }
    }
    val total = all.sumOf { it.amount }.coerceAtLeast(1)
    val shown = all.filter { q.isBlank() || it.name.contains(q, true) }.let { l ->
        when (sort) { "Most visits" -> l.sortedByDescending { it.visits }; "Recent" -> l.sortedByDescending { it.last }; "A–Z" -> l.sortedBy { it.name.lowercase() }; else -> l.sortedByDescending { it.amount } }
    }
    Screen("Merchants", onBack) {
        item {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search merchants") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            com.deep.expense.ui.Chips(listOf("This month", "This FY", "All time"), period) { period = it }
            com.deep.expense.ui.Chips(listOf("Most spent", "Most visits", "Recent", "A–Z"), sort) { sort = it }
            Muted("${shown.size} merchants · ${Fmt.money(shown.sumOf { it.amount })}")
        }
        if (shown.isEmpty()) item { com.deep.expense.ui.EmptyNote("No Merchants!", "Spends with a merchant or person show up here") }
        items(shown.take(400), key = { it.name }) { m ->
            Row(Modifier.fillMaxWidth().clickable { nav.navigate("merchant/${enc(m.name)}") }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                com.deep.expense.ui.CatIcon(m.cat, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(m.name, maxLines = 1); Muted("x${m.visits} · last ${Fmt.shortDate(m.last)} · ${Categories.name(m.cat)}", maxLines = 1) }
                Column(horizontalAlignment = Alignment.End) { Text(Fmt.money(m.amount)); Muted("%.1f%%".format(m.amount * 100.0 / total)) }
            }
        }
    }
}

/** E5 merchant page + E6 rename/merge. */
@Composable
fun MerchantScreen(nav: NavController, name: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val facts = rememberFacts()
    val accounts = rememberAccounts()
    val txns = rememberTxns()
    hideAmounts()
    var rename by remember { mutableStateOf(false) }
    val rows = facts.filter { (it.merchant == name || it.person == name) && it.isLive }
    val spend = rows.filter { it.countsAsSpend }
    val fmt = DateTimeFormatter.ofPattern("MMM")
    val months = (11 downTo 0).map { YearMonth.now(Time.IST).minusMonths(it.toLong()) }
    Screen(name, onBack) {
        item {
            Label("Lifetime")
            Text(Fmt.money(spend.sumOf { it.amount }), style = MaterialTheme.typography.displaySmall)
            Muted("${spend.size} payments · average ${Fmt.money(if (spend.isEmpty()) 0 else spend.sumOf { it.amount } / spend.size)} · last ${spend.maxOfOrNull { it.at }?.let { Fmt.date(it) } ?: "—"}")
            rows.firstOrNull()?.let { Muted("Category: ${Categories.name(it.category)}") }
            Spacer(Modifier.height(12.dp))
            BarChart(months.map { ym -> ym.format(fmt).take(1) to spend.filter { it.at in Time.month(ym) }.sumOf { it.amount } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { rename = true }) { Text("Rename or merge") }
                OutlinedButton(onClick = { scope.launch { Store.repo.markPerson(name, rows.firstOrNull()?.person == null) } }) { Text(if (rows.firstOrNull()?.person == null) "Mark as person" else "Mark as merchant") }
            }
        }
        item {
            Label("Payments")
            txns.filter { (it.merchant == name || it.person == name) && it.live }.take(50).forEach { t -> TxnRow(t, accounts) { nav.navigate("txn/${t.id}") } }
        }
    }
    if (rename) TextPrompt("New name (type an existing merchant to merge)", name, onDismiss = { rename = false }) { v ->
        rename = false; if (v.isNotBlank() && v != name) scope.launch { Store.repo.renameMerchant(name, v.trim()); onBack() }
    }
}

/** E4 people ledger. */
@Composable
fun PeopleScreen(nav: NavController, onBack: () -> Unit) {
    val facts = rememberFacts()
    hideAmounts()
    val people = remember(facts) {
        facts.filter { it.isLive && it.person != null }.groupBy { it.person!! }.map { (p, l) ->
            Triple(p, l.filter { it.direction == com.deep.expense.core.model.Direction.DEBIT }.sumOf { it.amount }, l.filter { it.direction == com.deep.expense.core.model.Direction.CREDIT }.sumOf { it.amount }) to l.size
        }.sortedByDescending { it.first.second + it.first.third }
    }
    Screen("People", onBack) {
        item { Muted("Person-to-person UPI and transfers. Mark a merchant as a person (or vice versa) from its page. Use a rule to give someone a category, e.g. your house help → Household help.") }
        items(people, key = { it.first.first }) { (p, n) ->
            Row2(p.first, "−${Fmt.compact(p.second)} / +${Fmt.compact(p.third)}", "$n transactions") { nav.navigate("merchant/${enc(p.first)}") }
            Divider()
        }
    }
}

/** F5 trip/event mode with an event P&L. */
@Composable
fun EventsScreen(nav: NavController, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val events by remember { Store.repo.dao.eventsFlow() }.collectAsStateWithLifecycle(emptyList())
    val facts = rememberFacts()
    hideAmounts()
    var adding by remember { mutableStateOf(false) }
    Screen("Trips and events", onBack) {
        item { Muted("Everything between the start and end date gets the event's tag automatically. Remove the tag from single transactions that don't belong."); Spacer(Modifier.height(8.dp)) }
        items(events, key = { it.id }) { e ->
            val rows = facts.filter { e.name in it.tags && it.isLive }
            Panel(onClick = { Drill.pending = Drill.Filter(e.name, tag = e.name); nav.navigate("activity") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(e.name, style = MaterialTheme.typography.titleMedium); Muted("${Fmt.date(e.fromAt)} – ${Fmt.date(e.toAt - 1)}") }
                    Text(Fmt.money(Insights.spend(rows, com.deep.expense.core.insights.Range(0, Long.MAX_VALUE))))
                }
                Insights.by(rows.filter { it.countsAsSpend }) { Categories.name(it.category) }.take(4).forEach { Muted("${it.key} ${Fmt.money(it.amount)}") }
                TextButton(onClick = { scope.launch { Store.repo.dao.deleteEvent(e.id); Store.repo.recompute() } }) { Text("Delete event", color = Palette.muted) }
            }
        }
        item { OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("New trip or event") } }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var from by remember { mutableStateOf(LocalDate.now(Time.IST)) }
        var to by remember { mutableStateOf(LocalDate.now(Time.IST)) }
        AlertDialog(onDismissRequest = { adding = false }, title = { Text("New event") }, text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. goa-trip") }, singleLine = true)
                OutlinedButton(onClick = { DatePickerDialog(ctx, { _, y, m, d -> from = LocalDate.of(y, m + 1, d) }, from.year, from.monthValue - 1, from.dayOfMonth).show() }) { Text("From $from") }
                OutlinedButton(onClick = { DatePickerDialog(ctx, { _, y, m, d -> to = LocalDate.of(y, m + 1, d) }, to.year, to.monthValue - 1, to.dayOfMonth).show() }) { Text("To $to") }
            }
        }, confirmButton = {
            TextButton(onClick = {
                val tag = name.trim().lowercase().replace(' ', '-')
                if (tag.isNotEmpty() && !to.isBefore(from)) scope.launch { Store.repo.dao.upsertEvent(EventEntity(name = tag, fromAt = Time.start(from), toAt = Time.start(to.plusDays(1)))); Store.repo.recompute() }
                adding = false
            }) { Text("Save") }
        }, dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } })
    }
}

@Composable
fun SettingSwitch(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); Muted(sub) }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
