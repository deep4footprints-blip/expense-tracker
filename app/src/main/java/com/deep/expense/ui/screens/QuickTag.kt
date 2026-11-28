package com.deep.expense.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.model.FlowType
import com.deep.expense.data.TxnEntity
import com.deep.expense.ui.*
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch

private val guessSources = setOf("default", "people-default", "small-p2p", "learned", "keyword")

/** Transactions the app is unsure about: no category, people not reviewed, or a guess you haven't confirmed. */
fun toTagQueue(txns: List<TxnEntity>, since: Long): List<TxnEntity> = txns.filter { t ->
    t.live || t.categorySource == "people-default"
}.filter { t ->
    t.at >= since && t.msgType !in setOf("PAYMENT_DUE_REMINDER", "CARD_STATEMENT", "MANDATE_PREDEBIT", "BALANCE", "INFO") && t.categorySource != "user" && !t.categorySource.startsWith("rule") && (t.categorySource in guessSources || (t.flow == "INCOME" && t.category == Categories.INCOME && t.categorySource == "flow"))
}.sortedByDescending { it.amount }

/** Axio-style "categorise quickly": one card at a time, biggest first, tap a category and move on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickTagScreen(nav: NavController, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    var donePayees by remember { mutableStateOf(setOf<String>()) }
    var doneIds by remember { mutableStateOf(setOf<Long>()) }
    var rememberPayee by remember { mutableStateOf(true) }
    var tagged by remember { mutableIntStateOf(0) }
    var lf by kept("lf") { LedgerFilter(sort = "Biggest first") }
    var sheet by remember { mutableStateOf(false) }
    val queue = remember(txns, donePayees, doneIds, lf) {
        lf.apply(toTagQueue(txns, Store.prefs.historyStart).filter { it.id !in doneIds && (it.merchant ?: it.person)?.let { w -> w !in donePayees } != false }, accounts)
    }
    val cur = queue.firstOrNull()
    val snack = remember { SnackbarHostState() }
    fun next(t: TxnEntity, f: FlowType, c: String) {
        val kind = when (f) { FlowType.EXPENSE, FlowType.FEE, FlowType.EMI -> "Expense"; FlowType.INCOME -> "Income"; else -> "Ignore" }
        scope.launch {
            Store.repo.applyTag(t, f, c, rememberPayee)
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar("${txnTitle(t)} → $kind · ${Categories.name(c)}", duration = SnackbarDuration.Short)
        }
        doneIds = doneIds + t.id
        if (rememberPayee) (t.merchant ?: t.person)?.let { donePayees = donePayees + it }
        tagged++
    }
    Scaffold(containerColor = Palette.bg, snackbarHost = { SnackbarHost(snack) }, topBar = {
        TopAppBar(title = { Text("Categorize quickly") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { if (cur != null) Text("${queue.size} left  ", color = Palette.muted) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg))
    }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterButton(lf) { sheet = true }
                Spacer(Modifier.width(8.dp))
                Chips(listOf("Biggest first", "Newest first", "Oldest first"), lf.sort) { lf = lf.copy(sort = it) }
            }
            if (cur == null && lf.activeCount > 0) {
                Muted("Nothing matches these filters.", Modifier.padding(top = 24.dp))
                TextButton(onClick = { lf = LedgerFilter(sort = lf.sort) }) { Text("Clear filters") }
                return@Column
            }
            if (cur == null) {
                Spacer(Modifier.height(80.dp))
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Check, null, tint = Palette.down, modifier = Modifier.size(64.dp))
                    Text("All caught up!", style = MaterialTheme.typography.headlineSmall)
                    Muted(if (tagged > 0) "You tagged $tagged — your totals are now right." else "Nothing waiting. New ones appear here as SMS arrive.")
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onBack) { Text("Done") }
                }
                return@Column
            }
            AnimatedContent(cur, label = "card", contentKey = { it.id },
                transitionSpec = { slideInHorizontally { it } togetherWith slideOutHorizontally { -it } }) { t ->
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AxCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CatIcon(t.category, 48.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(txnTitle(t), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                Muted("${dayLabel(t.at)} · ${timeLabel(t.at)} · ${Store.repo.accountLabel(t.accountKey, accounts)}", maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text((if (t.direction == "CREDIT") "+ " else "") + Fmt.money(t.amount, decimals = true), fontWeight = FontWeight.Bold, fontSize = 30.sp,
                            color = if (t.direction == "CREDIT") Palette.down else Palette.text)
                        Text(t.body, color = Palette.faint, fontSize = 12.sp, maxLines = 3)
                        if (t.categorySource in setOf("learned", "keyword") || (t.flow == "INCOME" && t.categorySource == "flow")) {
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Looks like ${kindOf(t).label} · ${tagLabel(t)}", Modifier.weight(1f), color = Palette.muted, fontSize = 13.sp)
                                Button(onClick = { next(t, runCatching { FlowType.valueOf(t.flow) }.getOrDefault(FlowType.EXPENSE), t.category) },
                                    shape = RoundedCornerShape(20.dp)) { Text("That's right") }
                            }
                        }
                    }
                    AxCard {
                        TagPicker(t, suggestionsFor(t, txns), rememberPayee, { rememberPayee = it }) { f, c -> next(t, f, c) }
                    }
                    TextButton(onClick = { doneIds = doneIds + t.id }, modifier = Modifier.fillMaxWidth()) { Text("Skip for now", color = Palette.muted) }
                    if (t.direction == "DEBIT" && t.person != null) TextButton(onClick = { nav.navigate("tidy") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Review all payments to people at once →", color = Palette.gold)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
    if (sheet) FilterSortSheet(lf, accounts, { sheet = false }) { lf = it; sheet = false }
}
