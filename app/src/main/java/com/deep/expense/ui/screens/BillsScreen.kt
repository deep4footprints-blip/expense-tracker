package com.deep.expense.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.bills.Bill
import com.deep.expense.bills.BillStatus
import com.deep.expense.bills.Bills
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.data.ReminderEntity
import com.deep.expense.ui.*
import com.deep.expense.ui.Label
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Prefill handed from a detected recurring spend to the reminder form. */
object ReminderDraft { var pending: ReminderEntity? = null }

/** Axio's Bills: upcoming, overdue, paid and a calendar, plus "Is this a recurring spend?" suggestions. */
@Composable
fun BillsScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    val facts = rememberFacts()
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    val notices by remember { Store.repo.dao.noticesFlow() }.collectAsStateWithLifecycle(emptyList())
    val reminders by remember { Store.repo.dao.remindersFlow() }.collectAsStateWithLifecycle(emptyList())
    var tab by remember { mutableStateOf("Upcoming") }
    var calMonth by remember { mutableStateOf(YearMonth.now(Time.IST)) }
    var pickedDay by remember { mutableStateOf<LocalDate?>(null) }
    var open by remember { mutableStateOf<Bill?>(null) }
    var dismissed by remember { mutableStateOf(Store.prefs.dismissedRecurring) }
    val today = LocalDate.now(Time.IST)
    val ym = YearMonth.from(today)
    val from = minOf(ym.minusMonths(2), calMonth); val to = maxOf(ym.plusMonths(2), calMonth)
    val bills = remember(reminders, notices, txns, from, to) { Bills.build(reminders, notices, txns, from, to, today) }
    val suggestions = remember(facts, reminders, dismissed) { Bills.suggestions(facts, reminders, dismissed) }
    var showSuggest by remember { mutableStateOf(false) }

    Screen("Bills", actions = { IconButton(onClick = { ReminderDraft.pending = null; nav.navigate("reminder/0") }) { Icon(Icons.Default.Add, "New reminder") } }) {
        item {
            val dueThisMonth = bills.filter { YearMonth.from(it.due) == ym && it.status != BillStatus.PAID && !it.income }
            AxCard {
                BigAmount("Still to pay in ${ym.month.name.lowercase().replaceFirstChar { it.uppercase() }}", dueThisMonth.sumOf { it.amount ?: 0L },
                    "${dueThisMonth.size} bill${if (dueThisMonth.size == 1) "" else "s"} due · ${bills.count { it.status == BillStatus.OVERDUE }} overdue")
            }
            if (suggestions.isNotEmpty()) AxCard(onClick = { showSuggest = !showSuggest }) {
                Text("Recurring spends (${suggestions.size})", color = Palette.gold)
                Muted("The app spotted payments that repeat. Add them as reminders to track due dates.")
            }
        }
        if (showSuggest) items(suggestions, key = { "s" + it.merchant }) { s ->
            AxCard {
                Text("Is this a ${s.cadence.lowercase()} recurring spend?", style = MaterialTheme.typography.titleMedium)
                Row2(s.merchant, Fmt.money(s.typicalAmount), "${s.count} payments · next around ${s.nextDue.format(DateTimeFormatter.ofPattern("d MMM"))}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        ReminderDraft.pending = ReminderEntity(name = s.merchant, amount = s.typicalAmount, dueDay = s.nextDue.dayOfMonth,
                            everyMonths = Bills.everyMonthsFor(s.cadenceDays), startMonth = YearMonth.from(s.nextDue).toString(), matchText = s.merchant)
                        nav.navigate("reminder/0")
                    }) { Text("Add reminder") }
                    OutlinedButton(onClick = { dismissed = dismissed + s.merchant; Store.prefs.dismissedRecurring = dismissed }) { Text("Not recurring") }
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Chips(listOf("Upcoming", "Overdue", "Paid", "Calendar"), tab) { tab = it }
        }
        if (tab == "Calendar") {
            item {
                MonthSwitcher(calMonth, { calMonth = it; pickedDay = null })
                BillCalendar(calMonth, bills.filter { YearMonth.from(it.due) == calMonth }, pickedDay) { pickedDay = it }
            }
            val list = bills.filter { YearMonth.from(it.due) == calMonth && (pickedDay == null || it.due == pickedDay) }
            item { Label(pickedDay?.let { "Bills on ${it.format(DateTimeFormatter.ofPattern("d MMM"))}" } ?: "Reminders in ${calMonth.format(DateTimeFormatter.ofPattern("MMMM"))}") }
            if (list.isEmpty()) item { EmptyNote("No reminders") }
            items(list, key = { "k" + it.key }) { b -> BillLine(b, accounts, today) { open = b } }
        } else {
            val list = when (tab) {
                "Overdue" -> bills.filter { it.status == BillStatus.OVERDUE }
                "Paid" -> bills.filter { it.status == BillStatus.PAID }.sortedByDescending { it.due }
                else -> bills.filter { it.status == BillStatus.DUE_SOON || it.status == BillStatus.UPCOMING }.filter { it.due <= today.plusDays(45) }
            }
            if (list.isEmpty()) item {
                EmptyNote(when (tab) { "Overdue" -> "No overdue bills!"; "Paid" -> "No paid bills yet"; else -> "No upcoming bill reminders!" },
                    if (tab == "Upcoming") "Card bills and auto-debits are picked up from SMS. Add rent, EMI, insurance or maintenance with +." else null)
            }
            items(list, key = { "k" + it.key }) { b -> BillLine(b, accounts, today) { open = b } }
            if (tab == "Upcoming" && reminders.isNotEmpty()) item {
                Label("Your reminders")
                AxCard {
                    reminders.forEach { r ->
                        Row2(r.name, r.amount?.let { Fmt.money(it) } ?: "varies",
                            "${if (r.kind == "INCOME") "Income · " else ""}${freqLabel(r.everyMonths)} on day ${r.dueDay}" + (r.matchText?.let { " · matches “$it”" } ?: "") + if (r.hidden) " · hidden" else "") {
                            ReminderDraft.pending = null; nav.navigate("reminder/${r.id}")
                        }
                    }
                }
            }
        }
    }

    open?.let { b ->
        val title = if (b.source == "card") Store.repo.accountLabel(b.accountKey, accounts) else b.title
        AlertDialog(onDismissRequest = { open = null }, title = { Text(title) }, text = {
            Column {
                Text("${b.amount?.let { Fmt.money(it, force = true) } ?: "Amount varies"} · due ${b.due.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))}")
                Muted(when (b.status) { BillStatus.PAID -> "Paid"; BillStatus.OVERDUE -> "Overdue"; BillStatus.DUE_SOON -> "Due soon"; BillStatus.UPCOMING -> "Upcoming" })
                if (b.source == "card") {
                    b.minDue?.let { Muted("Minimum due ${Fmt.money(it, force = true)}") }
                    if (b.paidSoFar > 0) Muted("Paid so far ${Fmt.money(b.paidSoFar, force = true)}")
                    Muted("Card bills update from your bank's statement and payment SMS.")
                }
                if (b.source == "autodebit") Muted("From your bank's pre-debit notice. Marked paid when the debit arrives.")
                b.paidTxnId?.let { id -> TextButton(onClick = { open = null; nav.navigate("txn/$id") }) { Text("See payment →") } }
            }
        }, confirmButton = {
            if (b.reminderId != null && b.period != null) TextButton(onClick = {
                scope.launch { Store.repo.markReminder(b.reminderId, b.period, b.status != BillStatus.PAID) }; open = null
            }) { Text(if (b.status == BillStatus.PAID) "Mark as unpaid" else if (b.income) "Mark as received" else "Mark as paid") }
        }, dismissButton = {
            Row {
                if (b.reminderId != null) TextButton(onClick = { open = null; ReminderDraft.pending = null; nav.navigate("reminder/${b.reminderId}") }) { Text("Edit") }
                TextButton(onClick = { open = null }) { Text("Close") }
            }
        })
    }
}

fun freqLabel(m: Int) = when (m) { 0 -> "Once"; 1 -> "Monthly"; 2 -> "Every 2 months"; 3 -> "Quarterly"; 6 -> "Half-yearly"; 12 -> "Yearly"; else -> "Every $m months" }

@Composable
fun BillCalendar(month: YearMonth, bills: List<Bill>, picked: LocalDate?, onPick: (LocalDate?) -> Unit) {
    val today = LocalDate.now(Time.IST)
    val first = month.atDay(1)
    val lead = (first.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
    val byDay = bills.groupBy { it.due }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f), color = Palette.faint, textAlign = TextAlign.Center, fontSize = 12.sp) } }
        val cells = lead + month.lengthOfMonth()
        for (w in 0 until (cells + 6) / 7) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            for (d in 0 until 7) {
                val idx = w * 7 + d - lead + 1
                Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                    if (idx in 1..month.lengthOfMonth()) {
                        val date = month.atDay(idx)
                        val list = byDay[date].orEmpty()
                        val col = when {
                            list.any { it.status == BillStatus.OVERDUE } -> Palette.up
                            list.any { it.status != BillStatus.PAID } -> Palette.gold
                            list.isNotEmpty() -> Palette.down
                            else -> Color.Transparent
                        }
                        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                            .background(if (date == picked) Palette.surface2 else Color.Transparent)
                            .border(1.dp, if (date == today) Palette.gold else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { onPick(if (date == picked) null else date) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("$idx", fontSize = 13.sp)
                            Box(Modifier.size(6.dp).clip(CircleShape).background(col))
                        }
                    }
                }
            }
        }
    }
}

/** Add or edit a bill / income reminder. */
@Composable
fun ReminderEditScreen(id: Long, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val draft = remember { ReminderDraft.pending.also { ReminderDraft.pending = null } }
    var loaded by remember { mutableStateOf<ReminderEntity?>(draft) }
    LaunchedEffect(id) { if (id > 0) loaded = Store.repo.dao.reminder(id) }
    val base = loaded ?: if (id > 0) null else ReminderEntity(name = "", dueDay = LocalDate.now(Time.IST).dayOfMonth, startMonth = YearMonth.now(Time.IST).toString())
    if (base == null) { Screen("Reminder", onBack) { item { Muted("Loading…") } }; return }
    var name by remember(base) { mutableStateOf(base.name) }
    var kind by remember(base) { mutableStateOf(if (base.kind == "INCOME") "Income" else "Bill") }
    var amount by remember(base) { mutableStateOf(base.amount?.let { (it / 100).toString() } ?: "") }
    var day by remember(base) { mutableStateOf(base.dueDay.toString()) }
    var every by remember(base) { mutableStateOf(base.everyMonths) }
    var start by remember(base) { mutableStateOf(base.startMonth) }
    var match by remember(base) { mutableStateOf(base.matchText ?: "") }
    var cat by remember(base) { mutableStateOf(base.category) }
    var hidden by remember(base) { mutableStateOf(base.hidden) }
    var catDialog by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val months = (-1..12).map { YearMonth.now(Time.IST).plusMonths(it.toLong()).toString() }.let { if (start in it) it else listOf(start) + it }

    Screen(if (id > 0) "Edit reminder" else "New reminder", onBack) {
        item {
            Chips(listOf("Bill", "Income"), kind) { kind = it }
            OutlinedTextField(name, { name = it; err = null }, Modifier.fillMaxWidth(), label = { Text(if (kind == "Income") "Name of the remitter" else "Name of ECS / insurance / maintenance / rent") },
                singleLine = true, isError = err != null, supportingText = { err?.let { Text(it) } })
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount (₹) — leave empty if it varies") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(day, { day = it.filter { c -> c.isDigit() }.take(2) }, Modifier.fillMaxWidth(), label = { Text("Due day of month") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Picker("Repeats", every, listOf(1, 2, 3, 6, 12, 0), { freqLabel(it) }, { every = it }, Modifier.fillMaxWidth())
            Picker("First due in", start, months, { YearMonth.parse(it).format(DateTimeFormatter.ofPattern("MMMM yyyy")) }, { start = it }, Modifier.fillMaxWidth())
            OutlinedTextField(match, { match = it }, Modifier.fillMaxWidth(), label = { Text("Payee text in the SMS (auto marks it paid)") }, singleLine = true,
                supportingText = { Text("e.g. LIC, BESCOM, landlord's name. Leave empty to mark paid yourself.") })
            OutlinedButton(onClick = { catDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Category: ${cat?.let { Categories.name(it) } ?: "none"}") }
            if (id > 0) SettingSwitch("Hide reminder", "Hide this reminder from all views", hidden) { hidden = it }
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                val d = day.toIntOrNull()
                if (name.isBlank()) { err = "Enter a name"; return@Button }
                if (d == null || d !in 1..31) { err = "Due day must be 1–31"; return@Button }
                scope.launch {
                    Store.repo.saveReminder(base.copy(id = if (id > 0) id else 0, name = name.trim(), kind = if (kind == "Income") "INCOME" else "BILL",
                        amount = amount.takeIf { it.isNotBlank() }?.let { Fmt.parseRupees(it) }, dueDay = d, everyMonths = every, startMonth = start,
                        matchText = match.trim().ifBlank { null }, category = cat, hidden = hidden))
                    onBack()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            if (id > 0) TextButton(onClick = { scope.launch { Store.repo.deleteReminder(id); onBack() } }, modifier = Modifier.fillMaxWidth()) { Text("Delete reminder", color = Palette.up) }
        }
    }
    if (catDialog) CategoryDialog(cat, { catDialog = false }) { cat = it; catDialog = false }
}
