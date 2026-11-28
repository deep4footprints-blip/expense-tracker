package com.deep.expense.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.Budget
import com.deep.expense.core.insights.Budgets
import com.deep.expense.core.insights.Commitments
import com.deep.expense.core.insights.Recurring
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.data.BudgetEntity
import com.deep.expense.ui.CategoryDialog
import com.deep.expense.ui.Divider
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Row2
import com.deep.expense.ui.Screen
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** H1-H4, H6 commitments and I1-I3 budgets. */
@Composable
fun PlanScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    val facts = rememberFacts()
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    val notices by remember { Store.repo.dao.noticesFlow() }.collectAsStateWithLifecycle(emptyList())
    val budgets by remember { Store.repo.dao.budgetsFlow() }.collectAsStateWithLifecycle(emptyList())
    val today = LocalDate.now(Time.IST)
    val ym = YearMonth.from(today)
    val now = System.currentTimeMillis()
    var addBudget by remember { mutableStateOf(false) }

    // H2: pre-debit notices, marked paid when a matching debit shows up within 3 days of the date
    val predebits = remember(notices, txns) {
        notices.filter { it.type == "MANDATE_PREDEBIT" }.map { n ->
            val due = n.dueDate ?: n.at
            val paid = txns.any { t -> t.live && t.direction == "DEBIT" && t.amount == n.amount && t.at in (due - 2 * 86_400_000L)..(due + 3 * 86_400_000L) }
            Triple(n, due, paid)
        }.filter { (_, due, paid) -> !paid && due >= now - 86_400_000L }.sortedBy { it.second }
    }
    // H3: latest statement per card
    val cardDues = remember(notices, txns) {
        notices.filter { it.type == "CARD_STATEMENT" && it.accountKey != null }.groupBy { it.accountKey!! }.map { (k, list) ->
            val s = list.maxBy { it.at }
            val paid = txns.filter { it.accountKey == k && it.msgType == "CARD_PAYMENT_RECEIVED" && it.at >= s.at }.sumOf { it.amount }
            Commitments.cardDue(k, s.at, s.totalDue ?: s.amount, s.minDue, s.dueDate?.let { Time.date(it) }, paid, today)
        }.sortedBy { it.dueDate }
    }
    val recurring = remember(facts) { Recurring.detect(facts).filter { it.nextDue >= today.minusDays(7) } }
    // H4: latest registered/revoked status per merchant
    val mandates = remember(notices) {
        notices.filter { (it.type == "MANDATE_REGISTERED" || it.type == "MANDATE_REVOKED") && it.merchant != null }
            .groupBy { it.merchant!!.lowercase() }.map { (_, l) -> l.maxBy { it.at } }.sortedByDescending { it.at }
    }
    val statuses = remember(facts, budgets) { Budgets.status(facts, budgets.map { Budget(it.category, it.limitPaise, it.rollover) }, ym, today) }
    val endOfMonth = Time.start(ym.plusMonths(1).atDay(1))
    val committed = predebits.filter { it.second < endOfMonth }.sumOf { it.first.amount ?: 0L } +
        recurring.filter { Time.start(it.nextDue) in now until endOfMonth }.sumOf { it.typicalAmount } +
        cardDues.filter { it.status != "Paid" && it.dueDate != null && Time.start(it.dueDate!!) < endOfMonth }.sumOf { (it.totalDue ?: 0L) - it.paid }.coerceAtLeast(0)

    var overallDialog by remember { mutableStateOf(false) }
    Screen("Budgets and commitments", onBack = { nav.popBackStack() }) {
        item {
            Label("Overall budget")
            val ob = Store.prefs.overallBudget
            val spentNow = com.deep.expense.core.insights.Insights.spend(facts, Time.month(ym))
            Row2(if (ob > 0) "${Fmt.money(spentNow)} of ${Fmt.money(ob)}" else "No overall budget", if (ob > 0) "Edit" else "Set",
                "Your monthly spend limit. Home shows how much is safe to spend per day.") { overallDialog = true }
        }
        item {
            Label("Still to pay this month")
            Text(Fmt.money(committed), style = MaterialTheme.typography.displaySmall)
            Muted("Known auto-debits, recurring payments due and unpaid card bills before month-end")
        }
        item {
            Label("Upcoming auto-debits")
            if (predebits.isEmpty()) Muted("No pre-debit notices pending. Banks must notify you at least 24h before each mandate debit.")
            predebits.forEach { (n, due, _) -> Row2(n.merchant ?: "Auto-debit", n.amount?.let { Fmt.money(it) } ?: "—", "${Fmt.date(due)} · ${Store.repo.accountLabel(n.accountKey, accounts)}") }
        }
        item {
            Label("Credit card bills")
            if (cardDues.isEmpty()) Muted("No card statements found in your SMS yet")
            cardDues.forEach { c ->
                Row2(Store.repo.accountLabel(c.card, accounts), c.status,
                    "Due ${c.dueDate ?: "?"} · total ${c.totalDue?.let { Fmt.money(it) } ?: "?"} · min ${c.minDue?.let { Fmt.money(it) } ?: "?"} · paid ${Fmt.money(c.paid)}",
                    rightColor = when (c.status) { "Paid" -> Palette.down; "Overdue" -> Palette.up; else -> Palette.gold })
            }
        }
        item {
            Label("Subscriptions and recurring")
            if (recurring.isEmpty()) Muted("Needs at least 3 regular payments to the same merchant")
            recurring.forEach { s ->
                Row2(s.merchant, Fmt.money(s.lastAmount), "${s.cadence} · next ~${s.nextDue} · ${s.count} payments" +
                    (s.priceChange?.let { " · price ${if (it > 0) "up" else "down"} ${Fmt.money(abs(it))}" } ?: ""),
                    rightColor = if ((s.priceChange ?: 0L) > 0L) Palette.up else Palette.text) { nav.navigate("merchant/${enc(s.merchant)}") }
            }
        }
        item {
            Label("Mandates")
            if (mandates.isEmpty()) Muted("No mandate registrations or revocations seen")
            mandates.forEach { m -> Row2(m.merchant ?: "", if (m.type == "MANDATE_REVOKED") "Revoked" else "Active", "since ${Fmt.date(m.at)}",
                rightColor = if (m.type == "MANDATE_REVOKED") Palette.muted else Palette.text) }
        }
        item {
            Label("Budgets · ${ym.month.name.lowercase().replaceFirstChar { it.uppercase() }}")
            if (statuses.isNotEmpty()) {
                val safe = Budgets.safeToSpendToday(statuses, committed, today)
                Row2("Safe to spend today", Fmt.money(safe), "Budget left minus what's still committed, spread over the days left", rightColor = Palette.gold)
                Divider()
            }
            statuses.forEach { s ->
                androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Categories.name(s.budget.category), Modifier.weight(1f))
                        Text("${Fmt.money(s.spent)} / ${Fmt.money(s.available)}", color = if (s.pct >= 100) Palette.up else Palette.text)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { (s.pct / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
                        color = if (s.pct >= 100) Palette.up else if (s.pct >= 80) Palette.gold else Palette.down)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Muted("projected ${Fmt.money(s.projected)}" + if (s.budget.rollover) " · rollover on" else "")
                        TextButton(onClick = { scope.launch { Store.repo.dao.deleteBudget(s.budget.category) } }) { Text("Remove", color = Palette.muted) }
                    }
                }
            }
            OutlinedButton(onClick = { addBudget = true }, modifier = Modifier.fillMaxWidth()) { Text("Add a budget") }
        }
    }

    if (overallDialog) com.deep.expense.ui.TextPrompt("Monthly budget (₹)", Store.prefs.overallBudget.takeIf { it > 0 }?.let { (it / 100).toString() } ?: "", numeric = true,
        onDismiss = { overallDialog = false }) { v -> overallDialog = false; Store.prefs.overallBudget = Fmt.parseRupees(v) ?: 0L }
    if (addBudget) {
        var cat by remember { mutableStateOf<String?>(null) }
        var pick by remember { mutableStateOf(true) }
        var amt by remember { mutableStateOf("") }
        var roll by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf<String?>(null) }
        if (pick) CategoryDialog(cat, { if (cat == null) addBudget = false; pick = false }) { cat = it; pick = false }
        else AlertDialog(onDismissRequest = { addBudget = false }, title = { Text("Monthly budget · ${Categories.name(cat)}") }, text = {
            androidx.compose.foundation.layout.Column {
                OutlinedTextField(amt, { amt = it; err = null }, label = { Text("Amount (₹)") }, singleLine = true, isError = err != null, supportingText = { err?.let { Text(it) } })
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(roll, { roll = it }); Text("Roll over unused budget") }
            }
        }, confirmButton = {
            TextButton(onClick = {
                val p = Fmt.parseRupees(amt)
                if (p == null || p <= 0 || cat == null) { err = "Enter an amount"; return@TextButton }
                scope.launch { Store.repo.dao.upsertBudget(BudgetEntity(cat!!, p, roll)) }; addBudget = false
            }) { Text("Save") }
        }, dismissButton = { TextButton(onClick = { addBudget = false }) { Text("Cancel") } })
    }
}
