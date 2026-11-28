package com.deep.expense.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.backup.BackupManager
import com.deep.expense.backup.Exporter
import com.deep.expense.core.importers.StatementKind
import com.deep.expense.core.parser.Census
import com.deep.expense.core.parser.CensusRow
import com.deep.expense.core.parser.SmsParser
import com.deep.expense.importer.ImportManager
import com.deep.expense.sms.Sync
import com.deep.expense.ui.Chips
import com.deep.expense.ui.Divider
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
import org.json.JSONArray
import org.json.JSONObject

/** A10, A11, A13, A16, L4. */
@Composable
fun ImportsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts = rememberAccounts()
    val batches by remember { Store.repo.dao.batchesFlow() }.collectAsStateWithLifecycle(emptyList())
    hideAmounts()
    var kind by remember { mutableStateOf("Bank") }
    var account by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf<ImportManager.Loaded?>(null) }
    var askPass by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<ImportManager.Preview?>(null) }
    var undoAsk by remember { mutableStateOf<Long?>(null) }
    val sk = when (kind) { "Card" -> StatementKind.CARD; "UPI app" -> StatementKind.UPI_APP; else -> StatementKind.BANK }

    fun run(pass: String?) {
        val f = loaded ?: return
        scope.launch {
            busy = "Reading ${f.name}"; error = null
            try {
                val res = ImportManager.parse(ctx, f, sk, pass)
                if (res.rows.isEmpty()) error = res.warnings.joinToString(" ").ifBlank { "No transactions found in this file" }
                else { busy = "Matching against your ledger"; preview = ImportManager.preview(f, sk, account, res) }
            } catch (e: ImportManager.NeedPassword) { askPass = true } catch (e: Exception) { error = e.message ?: "Couldn't read this file" }
            busy = null
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch { runCatching { ImportManager.load(ctx, uri) }.onSuccess { loaded = it; run(null) }.onFailure { error = it.message } }
    }
    val accountOptions = when (sk) {
        StatementKind.UPI_APP -> listOf<String?>(null, "upilite")
        StatementKind.CARD -> listOf<String?>(null) + accounts.values.filter { it.type == "CREDIT_CARD" && it.mergedInto == null }.map { it.accountKey }
        StatementKind.BANK -> listOf<String?>(null) + accounts.values.filter { it.type != "CREDIT_CARD" && it.mergedInto == null && it.accountKey != "upilite" }.map { it.accountKey }
    }

    Screen("Import statements", onBack) {
        if (preview == null) item {
            Muted("Fills gaps the SMS inbox can't: older history, UPI Lite payments, itemised card bills. Rows already in your ledger are skipped.")
            Label("1 · What kind of statement?")
            Chips(listOf("Bank", "Card", "UPI app"), kind) { kind = it; account = null }
            Label("2 · Which account?")
            Picker("Account", account, accountOptions, { k -> when (k) { null -> if (sk == StatementKind.UPI_APP) "Paid from bank accounts (match SMS)" else "Unknown / new"; "upilite" -> "UPI Lite"; else -> Store.repo.accountLabel(k, accounts) } }, { account = it }, Modifier.fillMaxWidth())
            if (sk == StatementKind.UPI_APP) Muted("Choose UPI Lite if this statement covers Lite payments: they have no bank SMS, so they'll be added as new rows and replace the daily Lite summary.")
            Label("3 · Pick the file")
            Button(onClick = { picker.launch(arrayOf("application/pdf", "text/csv", "text/comma-separated-values", "text/plain", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel", "*/*")) },
                modifier = Modifier.fillMaxWidth(), enabled = busy == null) { Text("Choose PDF, CSV or XLSX") }
            busy?.let { Spacer(Modifier.height(8.dp)); Muted(it); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Palette.up) }
        }
        preview?.let { p ->
            item {
                Label("Preview · ${p.fileName}")
                Panel {
                    Text("${p.rows.size} rows found · ${p.from} to ${p.to}", style = MaterialTheme.typography.titleMedium)
                    p.result.detectedBank?.let { Muted("Looks like: $it") }
                    Spacer(Modifier.height(6.dp))
                    Text("${p.newRows.size} new — will be added", color = Palette.down)
                    Text("${p.dupRows.size} already in your ledger — skipped", color = Palette.muted)
                    Muted("New: ${Fmt.money(p.newRows.filter { it.row.isDebit }.sumOf { it.row.amount })} out, ${Fmt.money(p.newRows.filter { !it.row.isDebit }.sumOf { it.row.amount })} in")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    Button(enabled = p.newRows.isNotEmpty() && busy == null, onClick = { scope.launch { busy = "Importing"; ImportManager.commit(p); busy = null; preview = null; loaded = null } }) { Text("Import ${p.newRows.size} rows") }
                    OutlinedButton(onClick = { preview = null; loaded = null }) { Text("Cancel") }
                }
                Label("New rows")
            }
            items(p.newRows.take(150)) { r -> Row2(r.row.description.take(48), (if (r.row.isDebit) "−" else "+") + Fmt.money(r.row.amount, true), r.row.date.toString()) }
            if (p.dupRows.isNotEmpty()) item { Label("Already in ledger"); p.dupRows.take(30).forEach { r -> Row2(r.row.description.take(48), Fmt.money(r.row.amount, true), r.row.date.toString(), rightColor = Palette.faint) } }
        }
        if (preview == null) item {
            Label("Import history")
            if (batches.isEmpty()) Muted("No imports yet")
            batches.forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(b.fileName, color = if (b.undone) Palette.faint else Palette.text)
                        Muted("${b.kind.lowercase()} · ${b.added} added, ${b.duplicates} skipped · ${Fmt.date(b.createdAt)}${if (b.undone) " · undone" else ""}")
                    }
                    if (!b.undone) TextButton(onClick = { undoAsk = b.id }) { Text("Undo") }
                }
                Divider()
            }
        }
    }
    if (askPass) TextPrompt("PDF password", hint = "Often your DOB or customer ID — check the bank's email", onDismiss = { askPass = false; loaded = null }) { p -> askPass = false; run(p) }
    undoAsk?.let { id ->
        AlertDialog(onDismissRequest = { undoAsk = null }, title = { Text("Undo this import?") }, text = { Muted("Removes every row this import added and re-links transfers and refunds. Totals go back to exactly what they were before.") },
            confirmButton = { TextButton(onClick = { scope.launch { ImportManager.undo(id) }; undoAsk = null }) { Text("Undo import") } },
            dismissButton = { TextButton(onClick = { undoAsk = null }) { Text("Keep") } })
    }
}

/** L1 coverage dashboard + B8 re-parse. */
@Composable
fun CoverageScreen(nav: NavController, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rawCount by remember { Store.repo.dao.rawCount() }.collectAsStateWithLifecycle(0)
    val reviewCount by remember { Store.repo.dao.reviewCount() }.collectAsStateWithLifecycle(0)
    var reparsing by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val census by produceState<List<CensusRow>?>(null, tick) {
        value = withContext(Dispatchers.Default) { Census.build(Store.repo.dao.censusInput().map { Census.Msg(it.sender, it.body, it.receivedAt) }) }
    }
    Screen("Coverage", onBack) {
        item {
            val c = census
            if (c == null) { Muted("Counting…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else {
                val fin = c.sumOf { it.financial }; val parsed = c.sumOf { it.parsed }
                Label("Money messages understood")
                Text(if (fin == 0) "—" else "${parsed * 100 / fin}%", style = MaterialTheme.typography.displaySmall)
                Muted("$parsed of $fin money-looking messages parsed with confidence · $rawCount messages in the vault · $reviewCount waiting for review")
                Muted("Parser v${SmsParser.VERSION} (last full parse: v${Store.prefs.parserVersion})")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                OutlinedButton(enabled = !reparsing, onClick = { scope.launch { reparsing = true; Store.repo.reparseAll(); reparsing = false; tick++ } }) { Text(if (reparsing) "Re-parsing…" else "Re-parse everything") }
                OutlinedButton(onClick = { nav.navigate("review") }) { Text("Review inbox") }
            }
            Label("By sender (worst first)")
        }
        census?.filter { it.financial > 0 }?.sortedBy { it.coveragePct }?.let { rows ->
            items(rows, key = { it.header }) { r ->
                Row2("${r.header}${r.institution?.let { " · $it" } ?: ""}", "${r.coveragePct}%", "${r.parsed}/${r.financial} money messages · ${r.count} total",
                    rightColor = when { r.coveragePct >= 95 -> Palette.down; r.coveragePct >= 80 -> Palette.gold; else -> Palette.up })
                Divider()
            }
        }
    }
}

/** Phase 0 sender census with redacted JSON export. */
@Composable
fun CensusScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    val census by produceState<List<CensusRow>?>(null) {
        value = withContext(Dispatchers.Default) { Census.build(Store.repo.dao.censusInput().map { Census.Msg(it.sender, it.body, it.receivedAt) }, sampleCount = 5) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val c = census
        if (uri != null && c != null) scope.launch(Dispatchers.IO) {
            val arr = JSONArray(c.map { r -> JSONObject().put("header", r.header).put("institution", r.institution ?: JSONObject.NULL).put("suffixes", r.suffixes)
                .put("count", r.count).put("withAmountPct", r.amountPct).put("financial", r.financial).put("parsed", r.parsed).put("samples", JSONArray(r.samples)) })
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(arr.toString(2).toByteArray()) }
            msg = "Exported ${c.size} senders (samples redacted)"
        }
    }
    Screen("Sender census", onBack) {
        item {
            Muted("Every business sender on this phone, ranked by money messages. Use the export (names, VPAs and long numbers redacted) to decide which bank templates to add.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) { OutlinedButton(onClick = { export.launch("sender-census.json") }) { Text("Export JSON") } }
            msg?.let { Text(it, color = Palette.down) }
            if (census == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        items(census.orEmpty().take(200), key = { it.header }) { r ->
            Panel {
                Row { Text(r.header, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text("${r.financial} / ${r.count}") }
                Muted("${r.institution ?: "unknown institution"} · suffix ${r.suffixes.ifBlank { "none" }} · ${r.amountPct}% with an amount · ${r.coveragePct}% parsed")
                r.samples.take(3).forEach { Spacer(Modifier.height(4.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.muted) }
            }
        }
    }
}

/** K3-K6 + notifications + own identity + re-parse. */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = Store.prefs
    var tick by remember { mutableStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    val hide by p.hideAmounts.collectAsStateWithLifecycle()
    var msg by remember { mutableStateOf<String?>(null) }
    var passDialog by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreProgress by remember { mutableStateOf<String?>(null) }
    var vpaDialog by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf(false) }
    var invDialog by remember { mutableStateOf(false) }
    fun refresh() { tick++ }

    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            p.backupTreeUri = uri.toString(); refresh()
        }
    }
    val restorePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> restoreUri = uri }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? -> if (uri != null) scope.launch { msg = "Exported ${Exporter.exportCsv(ctx, uri)} transactions" } }
    val xlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri: Uri? ->
        if (uri != null) scope.launch { msg = "Exported ${Exporter.exportXlsx(ctx, uri)} transactions" }
    }

    @Composable
    fun Toggle(title: String, sub: String, value: Boolean, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title); Muted(sub) }
            Switch(value, { set(it); refresh() })
        }
    }

    Screen("Settings", onBack) {
        item {
            msg?.let { Text(it, color = Palette.down) }
            Label("Privacy and security")
            Toggle("App lock", "Fingerprint, face or screen PIN after ${p.lockTimeoutMin} min away", p.lockEnabled) { p.lockEnabled = it; if (it) com.deep.expense.security.AppLock.unlockedByUser() }
            if (p.lockEnabled) Picker("Lock after", p.lockTimeoutMin, listOf(0, 1, 5, 15, 60), { if (it == 0) "Immediately" else "$it min" }, { p.lockTimeoutMin = it; refresh() }, Modifier.fillMaxWidth())
            Toggle("Hide amounts", "Shows ₹ •••• everywhere until you turn it off", hide) { p.setHideAmounts(it) }
            Toggle("Block screenshots", "Also hides the app in the recent-apps preview", p.secureScreen) { p.secureScreen = it; (ctx as? com.deep.expense.ui.MainActivity)?.applySecure() }
            Muted("This app has no internet permission. Your data can only leave the phone through backups and exports you make.")
        }
        item {
            Label("Backup")
            Row2("Backup folder", if (p.backupTreeUri != null) "Change" else "Choose", p.backupTreeUri?.let { Uri.parse(it).lastPathSegment } ?: "Pick a folder (local or a Drive folder)") { folder.launch(null) }
            Row2("Backup passphrase", if (BackupManager.hasPassphrase(ctx)) "Change" else "Set", "Needed to restore on a new phone. Keep it somewhere safe.") { passDialog = true }
            Muted(p.lastBackupResult?.let { "Last: $it · ${Fmt.dateTime(p.lastBackupAt)}" } ?: "Daily automatic backup once a folder and passphrase are set (keeps the last 7)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = p.backupTreeUri != null && BackupManager.hasPassphrase(ctx), onClick = {
                    scope.launch { msg = runCatching { "Backed up: " + BackupManager.backupNow(ctx) }.getOrElse { "Backup failed: ${it.message}" }; refresh() }
                }) { Text("Back up now") }
                OutlinedButton(onClick = { restorePick.launch(arrayOf("*/*")) }) { Text("Restore") }
            }
        }
        item {
            Label("Export")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { csv.launch("expenses.csv") }) { Text("CSV") }
                OutlinedButton(onClick = { xlsx.launch("expenses.xlsx") }) { Text("Excel (XLSX)") }
            }
        }
        item {
            Label("Notifications")
            Toggle("After each spend", "‘₹450 · Swiggy’ with Ignore / Change category", p.txnNotifications) { p.txnNotifications = it }
            Toggle("Budget alerts", "At 80%, 100%, and when the run-rate will overshoot", p.budgetAlerts) { p.budgetAlerts = it }
            Toggle("Sunday digest", "This week vs last week and the biggest changes", p.weeklyDigest) { p.weeklyDigest = it }
            Toggle("Daily summary", "Each evening: what you spent today and bills coming up", p.dailySummary) { p.dailySummary = it; refresh() }
            Picker("Remind me of bills", p.billRemindDays, listOf(0, 1, 2, 3, 5, 7), { if (it == 0) "off" else "$it day${if (it == 1) "" else "s"} before" }, { p.billRemindDays = it; refresh() }, Modifier.fillMaxWidth())
            Toggle("Capture app notifications", "Reads UPI-app, bank-app and RCS notifications that never reach the SMS inbox", p.notificationCapture) { p.notificationCapture = it }
            if (p.notificationCapture) OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Grant notification access") }
            if (p.notificationCapture) Muted("If the switch is greyed out in system settings: App info → ⋮ → Allow restricted settings, then try again.")
        }
        item {
            Label("Data window")
            val ist = java.time.ZoneId.of("Asia/Kolkata")
            fun ms(y: Int, m: Int) = java.time.LocalDate.of(y, m, 1).atStartOfDay(ist).toInstant().toEpochMilli()
            val opts = listOf(ms(2026, 10), ms(2026, 4), ms(2025, 4), ms(2024, 4), 0L)
            Picker("Load transactions from", p.historyStart, opts,
                { when (it) { 0L -> "all history"; ms(2026, 10) -> "1 Oct 2026"; ms(2026, 4) -> "1 Apr 2026 (this FY)"; ms(2025, 4) -> "1 Apr 2025 (last FY)"; else -> "1 Apr 2024" } },
                { v ->
                    val widened = v < p.historyStart
                    p.historyStart = v
                    if (widened) { p.rescanFrom = v; p.purgedBefore = v }
                    scope.launch { msg = if (widened) "Reading older messages…" else "Removing older data…"; Sync.sweep(ctx, notifyNew = false); Store.repo.scheduleRecompute(100); msg = "Data window updated"; refresh() }
                }, Modifier.fillMaxWidth())
            Muted("Messages before this date are ignored and removed from the app. Your SMS inbox is never touched.")
        }
        item {
            Label("Names")
            val contactsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                p.useContacts = ok
                if (ok) scope.launch { Store.repo.contacts = com.deep.expense.data.ContactNames.load(ctx); Store.repo.scheduleRecompute(100) }
                refresh()
            }
            Row2("Show contact names for phone-number payees", if (p.useContacts) "On" else "Off",
                "Matches UPI IDs like 98xxxxxx10@ybl to your saved contacts. Read on the phone only.") {
                if (p.useContacts) { p.useContacts = false; Store.repo.contacts = null; Store.repo.scheduleRecompute(100); refresh() }
                else contactsLauncher.launch(android.Manifest.permission.READ_CONTACTS)
            }
        }
        item {
            Label("Appearance")
            Picker("Theme", com.deep.expense.ui.ThemeMode.mode, listOf("system", "light", "dark"),
                { when (it) { "light" -> "Light"; "dark" -> "Dark"; else -> "Same as phone" } },
                { p.themeMode = it; com.deep.expense.ui.ThemeMode.mode = it }, Modifier.fillMaxWidth())
            Label("Cash and location")
            Toggle("Count ATM withdrawals as spend", "Off: only cash spends you add count, so nothing is counted twice", p.atmAsSpend) { p.atmAsSpend = it; Store.repo.scheduleRecompute(100); refresh() }
            Toggle("Tag new spends with location", "For the spend map. Manage the permission from More → Spend map", p.locationTagging) { p.locationTagging = it; refresh() }
        }
        item {
            Label("Payments to people")
            Picker("Count as spend below", p.p2pThresholdPaise, listOf(0L, 50_000L, 100_000L, 200_000L, 500_000L),
                { if (it == 0L) "never (review all)" else Fmt.money(it, force = true) }, { p.p2pThresholdPaise = it; Store.repo.scheduleRecompute(100); refresh() }, Modifier.fillMaxWidth())
            Muted("Bigger payments to people stay out of spend until you review the person (More → Review people and merchants).")
        }
        item {
            Label("You")
            Row2("Your UPI IDs", p.ownVpas.size.toString(), p.ownVpas.joinToString().ifBlank { "Add so payments to yourself count as transfers" }) { vpaDialog = true }
            Row2("Your names", p.ownNames.size.toString(), p.ownNames.joinToString().ifBlank { "As banks print them, e.g. DEEP SHAH" }) { nameDialog = true }
            Row2("Extra investment patterns", p.extraInvestment.size.toString(), p.extraInvestment.joinToString().ifBlank { "Brokers or AMCs the built-in list misses (regex ok)" }) { invDialog = true }
        }
        item {
            Label("Parser")
            Row2("Re-parse all messages", "Run", "Parser v${SmsParser.VERSION}. Your edits and rules are kept.") { scope.launch { msg = "Re-parsing…"; Store.repo.reparseAll(); msg = "Re-parse complete" } }
            Row2("Check inbox now", "Run", "Normally runs every 4 hours and whenever you open the app") { scope.launch { msg = "Found ${Sync.sweep(ctx)} new messages" } }
        }
    }

    if (passDialog) {
        var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { passDialog = false }, title = { Text("Backup passphrase") }, text = {
            Column {
                OutlinedTextField(a, { a = it; err = null }, label = { Text("Passphrase") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                OutlinedTextField(b, { b = it; err = null }, label = { Text("Repeat") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, isError = err != null, supportingText = { err?.let { Text(it) } })
            }
        }, confirmButton = { TextButton(onClick = {
            when { a.length < 8 -> err = "Use at least 8 characters"; a != b -> err = "They don't match"; else -> { BackupManager.setPassphrase(ctx, a); passDialog = false; refresh() } }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { passDialog = false }) { Text("Cancel") } })
    }
    restoreUri?.let { uri ->
        if (restoreProgress == null) TextPrompt("Passphrase for this backup", hint = "Replaces everything currently in the app", onDismiss = { restoreUri = null }) { pass ->
            restoreProgress = "Starting"
            scope.launch {
                msg = runCatching { BackupManager.restore(ctx, uri, pass) { restoreProgress = it }; "Restore complete" }.getOrElse { "Restore failed: ${it.message}" }
                restoreProgress = null; restoreUri = null; refresh()
            }
        } else AlertDialog(onDismissRequest = {}, confirmButton = {}, title = { Text("Restoring") }, text = { Column { Muted(restoreProgress ?: ""); LinearProgressIndicator(Modifier.fillMaxWidth()) } })
    }
    if (vpaDialog) TextPrompt("Your UPI IDs (comma separated)", p.ownVpas.joinToString(", "), "deep@okhdfcbank, 98xxxxxx@ybl", onDismiss = { vpaDialog = false }) { v ->
        vpaDialog = false; p.ownVpas = v.split(',').map { it.trim().lowercase() }.filter { it.contains('@') }.toSet(); scope.launch { Store.repo.recompute() }; refresh()
    }
    if (nameDialog) TextPrompt("Your names (comma separated)", p.ownNames.joinToString(", "), onDismiss = { nameDialog = false }) { v ->
        nameDialog = false; p.ownNames = v.split(',').map { it.trim() }.filter { it.length >= 3 }.toSet(); scope.launch { Store.repo.recompute() }; refresh()
    }
    if (invDialog) TextPrompt("Investment patterns (comma separated)", p.extraInvestment.joinToString(", "), "my broker name, some amc", onDismiss = { invDialog = false }) { v ->
        invDialog = false; p.extraInvestment = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(); scope.launch { Store.repo.recompute() }; refresh()
    }
}
