package com.deep.expense.ui.screens

import android.app.DatePickerDialog
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.FlowType
import com.deep.expense.data.TxnEntity
import com.deep.expense.security.Crypto
import com.deep.expense.ui.CategoryDialog
import com.deep.expense.ui.Chips
import com.deep.expense.ui.Divider
import com.deep.expense.ui.Drill
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import com.deep.expense.ui.Picker
import com.deep.expense.ui.Row2
import com.deep.expense.ui.Screen
import com.deep.expense.ui.TextPrompt
import com.deep.expense.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

private val flowFilters = listOf("All", "Spend", "Income", "Transfers", "Investments", "Refunds", "Hidden")

private fun matchesFlow(t: TxnEntity, f: String) = when (f) {
    "Spend" -> t.live && t.countsAsSpend
    "Income" -> t.live && t.flow == "INCOME"
    "Transfers" -> t.live && t.flow == "TRANSFER"
    "Investments" -> t.live && t.flow == "INVESTMENT"
    "Refunds" -> t.live && t.flow == "REFUND"
    "Hidden" -> !t.live
    else -> t.live
}

/** G3: search across merchant, notes, tags and raw SMS, with flow filters and drill-down filters from breakdowns. */
@Composable
fun ActivityScreen(nav: NavController) {
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    var drill by remember { mutableStateOf(Drill.pending.also { Drill.pending = null }) }
    var query by remember { mutableStateOf("") }
    var flow by remember { mutableStateOf("All") }
    var showSearch by remember { mutableStateOf(false) }
    val notes by produceState(emptyMap<String, String>(), txns) { value = withContext(Dispatchers.IO) { Store.repo.dao.allOverrides().mapNotNull { o -> o.note?.let { o.key to it } }.toMap() } }

    val filtered = remember(txns, query, flow, drill, notes) {
        val q = query.trim().lowercase()
        txns.filter { t ->
            matchesFlow(t, flow) && drill.let { d ->
                d == null || ((d.category == null || t.category == d.category) && (d.merchant == null || t.merchant == d.merchant || t.person == d.merchant) &&
                    (d.account == null || Store.repo.accountLabel(t.accountKey, accounts) == d.account) && (d.person == null || t.person == d.person) &&
                    (d.channel == null || com.deep.expense.core.insights.Insights.channelLabel(runCatching { com.deep.expense.core.model.Channel.valueOf(t.channel) }.getOrDefault(com.deep.expense.core.model.Channel.OTHER)) == d.channel) &&
                    (d.tag == null || t.tags.split(',').contains(d.tag)) && (d.from == null || t.at >= d.from) && (d.to == null || t.at < d.to))
            } && (q.isEmpty() || listOfNotNull(t.merchant, t.person, t.counterpartyRaw, t.body, Categories.name(t.category), t.tags, notes[t.key]).any { it.lowercase().contains(q) } ||
                Fmt.parseRupees(q)?.let { it == t.amount } == true)
        }
    }
    val total = filtered.filter { it.countsAsSpend }.sumOf { it.amount } - filtered.filter { it.flow == "REFUND" && it.live }.sumOf { it.amount }

    Screen("All transactions", onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { showSearch = !showSearch }) { Icon(Icons.Default.Search, "Search") }
        IconButton(onClick = { nav.navigate("add") }) { Icon(Icons.Default.Add, "Add") }
    }) {
        item {
            if (showSearch || query.isNotEmpty()) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Merchant, note, tag, SMS text or amount") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            Chips(flowFilters, flow) { flow = it }
            drill?.let { d -> Row(verticalAlignment = Alignment.CenterVertically) { Muted("Filtered: ${d.label}", Modifier.weight(1f)); TextButton(onClick = { drill = null }) { Text("Clear") } } }
            Muted("${filtered.size} transactions · net spend ${Fmt.money(total)}", Modifier.padding(vertical = 8.dp))
        }
        val byDay = filtered.groupBy { com.deep.expense.ui.dayLabel(it.at) }
        byDay.forEach { (day, list) ->
            item(key = "h$day") {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp)) { Label(day, Modifier.weight(1f)); Muted(Fmt.money(list.filter { it.countsAsSpend }.sumOf { it.amount })) }
            }
            items(list, key = { it.id }) { t -> com.deep.expense.ui.AxTxnRow(t, accounts) { nav.navigate("txn/${t.id}") } }
        }
    }
}

@Composable
fun TxnRow(t: TxnEntity, accounts: Map<String, com.deep.expense.data.AccountEntity>, onClick: () -> Unit) {
    val title = t.merchant ?: t.person ?: t.counterpartyRaw?.let { com.deep.expense.core.ledger.Merchants.clean(it) } ?: Categories.name(t.category)
    val sub = buildString {
        append(Categories.name(t.category)); append(" · "); append(Store.repo.accountLabel(t.accountKey, accounts))
        if (!t.live) append(" · ${t.linkType?.lowercase()?.replace('_', ' ') ?: t.status.lowercase()}")
        if (t.tags.isNotBlank()) append(" · #" + t.tags.replace(",", " #"))
    }
    val color = when { !t.live -> Palette.faint; t.direction == "CREDIT" -> Palette.down; t.flow == "TRANSFER" || t.flow == "INVESTMENT" -> Palette.muted; else -> Palette.text }
    Row2(title, (if (t.direction == "CREDIT") "+" else "") + Fmt.money(t.amount, decimals = true), sub, rightColor = color, onClick = onClick)
}

/** L2 audit trail + all per-transaction edits (F3, F4, E6, D-overrides). */
@Composable
fun TxnDetailScreen(nav: NavController, id: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val t by remember(id) { Store.repo.dao.txnFlow(id) }.collectAsStateWithLifecycle(null)
    val accounts = rememberAccounts()
    hideAmounts()
    val tx = t ?: run { Screen("Transaction", onBack) { item { Muted("Loading…") } }; return }
    val ov by remember(tx.key) { Store.repo.dao.overrideFlow(tx.key) }.collectAsStateWithLifecycle(null)
    val raw by produceState<com.deep.expense.data.RawMessageEntity?>(null, tx.rawId) { value = tx.rawId?.let { withContext(Dispatchers.IO) { Store.repo.dao.raw(it) } } }
    val linked by produceState<TxnEntity?>(null, tx.linkedTo) { value = tx.linkedTo?.let { withContext(Dispatchers.IO) { Store.repo.dao.txn(it) } } }
    var catDialog by remember { mutableStateOf(false) }
    var rememberPayee by remember { mutableStateOf(true) }
    var rename by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var noteDialog by remember { mutableStateOf(false) }
    var showReceipt by remember { mutableStateOf(false) }
    val who = tx.merchant ?: tx.person

    val receiptPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
            val dir = File(ctx.filesDir, "receipts").apply { mkdirs() }
            val f = File(dir, tx.key.hashCode().toString() + ".bin")
            f.writeBytes(Crypto.wrap(bytes))   // encrypted at rest with the Keystore key
            Store.repo.setReceipt(tx, f.absolutePath)
        }
    }

    Screen("Transaction", onBack) {
        item {
            Spacer(Modifier.height(8.dp))
            Text((if (tx.direction == "CREDIT") "+" else "−") + Fmt.money(tx.amount, decimals = true), style = MaterialTheme.typography.displaySmall,
                color = if (tx.direction == "CREDIT") Palette.down else Palette.text)
            Text(who ?: tx.counterpartyRaw ?: "Unknown", style = MaterialTheme.typography.titleLarge)
            Muted("${Fmt.dateTime(tx.at)}${if (tx.dateOnly) " (date only)" else ""} · ${Store.repo.accountLabel(tx.accountKey, accounts)} · ${tx.channel}")
            if (!tx.live) Text("Not counted: ${tx.linkType?.lowercase()?.replace('_', ' ') ?: if (tx.status != "SUCCESS") tx.status.lowercase() else "excluded"}", color = Palette.gold)
        }
        item {
            Label("Classification")
            if (who != null) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    Text("Remember for all payments ${if (tx.direction == "DEBIT") "to" else "from"} $who")
                    Muted(if (rememberPayee) "Your category and type apply to past and future ones" else "Only this transaction changes")
                }
                Switch(checked = rememberPayee, onCheckedChange = { rememberPayee = it })
            }
            Row2("Category", Categories.name(tx.category), "set by ${tx.categorySource}") { catDialog = true }
            Divider()
            var flowOpen by remember { mutableStateOf(false) }
            Row2("Flow", tx.flow.lowercase().replaceFirstChar { it.uppercase() }, if (ov?.flow != null) "your override" else "automatic") { flowOpen = true }
            if (flowOpen) AlertDialog(onDismissRequest = { flowOpen = false }, confirmButton = { TextButton(onClick = { flowOpen = false }) { Text("Close") } },
                title = { Text("What is this?") }, text = {
                    androidx.compose.foundation.layout.Column {
                        (listOf<FlowType?>(null) + listOf(FlowType.EXPENSE, FlowType.INCOME, FlowType.TRANSFER, FlowType.INVESTMENT, FlowType.REFUND, FlowType.FEE, FlowType.EMI)).forEach { f ->
                            Text(f?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Automatic",
                                Modifier.fillMaxWidth().clickable {
                                    scope.launch {
                                        Store.repo.setFlow(tx, f)
                                        if (rememberPayee && who != null && f != null) Store.repo.rememberForPayee(who, tx.direction, null, f)
                                    }; flowOpen = false
                                }.padding(vertical = 10.dp))
                        }
                    }
                })
            Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) { Text("Count this"); Muted("Turn off to hide it from all totals") }
                Switch(checked = ov?.excluded != true, onCheckedChange = { on -> scope.launch { Store.repo.setExcluded(tx.key, !on) } })
            }
        }
        item {
            Label("Merchant")
            Row2(who ?: "Not recognised", "Rename", if (tx.person != null) "Person" else "Merchant") { rename = true }
            if (who != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { Store.repo.markPerson(who, tx.person == null) } }) { Text(if (tx.person == null) "This is a person" else "This is a merchant") }
                OutlinedButton(onClick = { nav.navigate("merchant/${enc(who)}") }) { Text("Merchant page") }
            }
        }
        item {
            Label("Tags, note, receipt")
            Row2("Tags", tx.tags.ifBlank { "Add" }) { tagDialog = true }
            Divider()
            Row2("Note", ov?.note ?: "Add") { noteDialog = true }
            Divider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                OutlinedButton(onClick = { receiptPicker.launch("image/*") }) { Text(if (ov?.receiptPath != null) "Replace receipt" else "Attach receipt") }
                if (ov?.receiptPath != null) OutlinedButton(onClick = { showReceipt = true }) { Text("View receipt") }
            }
        }
        if (linked != null) item {
            Label("Linked")
            val l = linked!!
            Row2("${tx.linkType?.lowercase()?.replace('_', ' ')}", Fmt.money(l.amount), "${l.merchant ?: l.person ?: l.counterpartyRaw ?: ""} · ${Fmt.date(l.at)}") { nav.navigate("txn/${l.id}") }
        }
        item {
            Label("Audit trail")
            Panel {
                Muted("Source: ${tx.source} · sender ${tx.sender}")
                Muted("Parser: ${tx.parserId} · confidence ${(tx.confidence * 100).toInt()}%")
                tx.refNo?.let { Muted("Reference: $it") }
                tx.balanceAfter?.let { Muted("Balance after: ${Fmt.money(it, decimals = true)}") }
                Muted("Message type: ${tx.msgType.lowercase().replace('_', ' ')}")
                Spacer(Modifier.height(8.dp))
                Text(raw?.body ?: tx.body, style = MaterialTheme.typography.bodyMedium)
            }
            if (tx.source == "MANUAL") TextButton(onClick = { scope.launch { Store.repo.deleteManual(tx); onBack() } }) { Text("Delete this manual entry", color = Palette.up) }
        }
    }

    if (catDialog) CategoryDialog(tx.category, { catDialog = false }, includeFlows = false) { c ->
        catDialog = false
        scope.launch {
            Store.repo.setCategory(tx, c, false)
            // picking a spend category for a person/transfer also makes it count as spend
            val flow = if (tx.flow == "TRANSFER" || tx.flow == "INCOME" || tx.flow == "EXCLUDED") FlowType.EXPENSE else null
            if (flow != null) Store.repo.setFlow(tx, flow)
            if (rememberPayee && who != null) Store.repo.rememberForPayee(who, tx.direction, c, flow)
        }
    }
    if (rename) TextPrompt("Rename merchant", who ?: "", onDismiss = { rename = false }) { v ->
        rename = false
        if (v.isNotBlank()) scope.launch { if (who != null) Store.repo.renameMerchant(who, v.trim(), tx.person != null) else Store.repo.setMerchantOverride(tx, v.trim()) }
    }
    if (tagDialog) TextPrompt("Tags (comma separated)", tx.tags, "goa-trip, reimburse", onDismiss = { tagDialog = false }) { v ->
        tagDialog = false; scope.launch { Store.repo.setTags(tx, v.split(',').map { it.trim().lowercase().replace(' ', '-') }.filter { it.isNotEmpty() }) }
    }
    if (noteDialog) TextPrompt("Note", ov?.note ?: "", onDismiss = { noteDialog = false }) { v -> noteDialog = false; scope.launch { Store.repo.setNote(tx, v.ifBlank { null }) } }
    if (showReceipt) {
        val bmp by produceState<android.graphics.Bitmap?>(null, ov?.receiptPath) {
            value = withContext(Dispatchers.IO) { ov?.receiptPath?.let { p -> runCatching { val b = Crypto.unwrap(File(p).readBytes()); BitmapFactory.decodeByteArray(b, 0, b.size) }.getOrNull() } }
        }
        AlertDialog(onDismissRequest = { showReceipt = false }, confirmButton = { TextButton(onClick = { showReceipt = false }) { Text("Close") } },
            text = { bmp?.let { Image(it.asImageBitmap(), "Receipt", Modifier.fillMaxWidth().heightIn(max = 520.dp)) } ?: Muted("Couldn't open the receipt") })
    }
}

/** A8: manual and cash entries. */
@Composable
fun AddTxnScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts = rememberAccounts()
    val pre = remember { AddPrefill.pending.also { AddPrefill.pending = null } }
    var amount by remember { mutableStateOf(pre?.amount?.let { "%.2f".format(it / 100.0) } ?: "") }
    var dir by remember { mutableStateOf(if (pre?.credit == true) "Received" else "Spent") }
    var cat by remember { mutableStateOf("food.dining") }
    var catDialog by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf("cash") }
    var merchant by remember { mutableStateOf(pre?.merchant ?: "") }
    var note by remember { mutableStateOf(pre?.note ?: "") }
    var date by remember { mutableStateOf(pre?.at?.let { com.deep.expense.core.insights.Time.date(it) } ?: LocalDate.now(ZoneId.of("Asia/Kolkata"))) }
    var error by remember { mutableStateOf<String?>(null) }
    val keys = listOf("cash") + accounts.keys.filter { it != "cash" && accounts[it]?.mergedInto == null }

    Screen("Add transaction", onBack) {
        item {
            OutlinedTextField(amount, { amount = it; error = null }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = error != null, supportingText = { error?.let { Text(it) } })
            Spacer(Modifier.height(8.dp))
            Chips(listOf("Spent", "Received"), dir) { dir = it }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { catDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Category: ${Categories.name(cat)}") }
            Picker("Paid from", account, keys, { Store.repo.accountLabel(it, accounts) }, { account = it }, Modifier.fillMaxWidth())
            OutlinedTextField(merchant, { merchant = it }, Modifier.fillMaxWidth(), label = { Text("Merchant or person") }, singleLine = true)
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note") })
            OutlinedButton(onClick = {
                DatePickerDialog(ctx, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
            }, modifier = Modifier.fillMaxWidth()) { Text("Date: $date") }
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                val p = Fmt.parseRupees(amount)
                if (p == null || p <= 0) { error = "Enter an amount"; return@Button }
                val at = pre?.at?.takeIf { com.deep.expense.core.insights.Time.date(it) == date } ?: date.atTime(java.time.LocalTime.now()).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
                scope.launch {
                    Store.repo.addManual(p, if (dir == "Spent") Direction.DEBIT else Direction.CREDIT, cat, account, merchant.ifBlank { null }, note.ifBlank { null }, at)
                    pre?.rawId?.let { Store.repo.ignoreRaw(it) }
                    onBack()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
    if (catDialog) CategoryDialog(cat, { catDialog = false }) { cat = it; catDialog = false }
}

/** B6: review inbox for unparsed / low-confidence money messages. */
@Composable
fun ReviewScreen(nav: NavController, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val pending by remember { Store.repo.dao.reviewFlow() }.collectAsStateWithLifecycle(emptyList())
    Screen("Review (${pending.size})", onBack) {
        if (pending.isEmpty()) item { Spacer(Modifier.height(24.dp)); Muted("Nothing to review. Every money message was parsed with high confidence.") }
        items(pending, key = { it.id }) { r ->
            Panel {
                Muted("${r.sender} · ${Fmt.dateTime(r.receivedAt)} · read as ${r.parsedType.lowercase().replace('_', ' ')} (${(r.confidence * 100).toInt()}%)")
                Spacer(Modifier.height(6.dp))
                Text(r.body ?: "", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { scope.launch { Store.repo.confirmRaw(r.id) } }) { Text("Looks right") }
                    TextButton(onClick = { scope.launch { Store.repo.ignoreRaw(r.id) } }) { Text("Not a transaction") }
                    TextButton(onClick = {
                        scope.launch {
                            val t = withContext(Dispatchers.IO) { Store.repo.dao.txnByRaw(r.id) }
                            if (t != null) nav.navigate("txn/${t.id}") else nav.navigate("add")
                        }
                    }) { Text("Fix") }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)); Muted("Tip: every message you fix here should become a line in the parser corpus (core/src/test/resources/corpus.tsv) before the template is changed.") }
    }
}
