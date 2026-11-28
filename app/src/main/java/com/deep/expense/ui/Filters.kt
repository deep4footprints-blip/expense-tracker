package com.deep.expense.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deep.expense.Store
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.data.AccountEntity
import com.deep.expense.data.TxnEntity
import com.deep.expense.util.Fmt
import java.time.LocalDate
import java.time.YearMonth

/** Filters and sort for any transaction list. Empty sets / nulls mean "any". */
data class LedgerFilter(
    val direction: String = "Any",            // Any | Money out | Money in
    val period: String = "All time",          // All time | This month | Last month | Last 3 months | This FY | Last FY
    val categories: Set<String> = emptySet(),
    val accounts: Set<String> = emptySet(),   // account labels
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
    val taggedBy: String = "Anyone",          // Anyone | Not tagged yet | Me | My rules | Automatic
    val sort: String = "Newest first",
) {
    val activeCount: Int get() = listOf(direction != "Any", period != "All time", categories.isNotEmpty(), accounts.isNotEmpty(),
        minAmount != null || maxAmount != null, taggedBy != "Anyone").count { it }
    val byDate: Boolean get() = sort == "Newest first" || sort == "Oldest first"

    fun range(): LongRange? {
        val now = LocalDate.now(Time.IST); val ym = YearMonth.from(now)
        val r = when (period) {
            "This month" -> Time.month(ym); "Last month" -> Time.month(ym.minusMonths(1))
            "Last 3 months" -> com.deep.expense.core.insights.Range(Time.month(ym.minusMonths(2)).from, Time.month(ym).to)
            "This FY" -> Time.fy(Time.fyOf(now)); "Last FY" -> Time.fy(Time.fyOf(now) - 1)
            else -> return null
        }
        return r.from until r.to
    }

    fun apply(list: List<TxnEntity>, accountMap: Map<String, AccountEntity>): List<TxnEntity> {
        val r = range()
        val out = list.filter { t ->
            (direction == "Any" || (direction == "Money out") == (t.direction == "DEBIT")) &&
                (r == null || t.at in r) &&
                (categories.isEmpty() || t.category in categories) &&
                (this.accounts.isEmpty() || Store.repo.accountLabel(t.accountKey, accountMap) in this.accounts) &&
                (minAmount == null || t.amount >= minAmount) && (maxAmount == null || t.amount <= maxAmount) &&
                when (taggedBy) {
                    "Not tagged yet" -> t.categorySource in setOf("default", "people-default", "small-p2p", "learned", "keyword") || t.category == Categories.UNCATEGORISED
                    "Me" -> t.categorySource == "user"
                    "My rules" -> t.categorySource.startsWith("rule")
                    "Automatic" -> t.categorySource in setOf("dictionary", "flow", "keyword", "learned", "account-setting", "account-default")
                    else -> true
                }
        }
        return when (sort) {
            "Oldest first" -> out.sortedBy { it.at }
            "Biggest first" -> out.sortedByDescending { it.amount }
            "Smallest first" -> out.sortedBy { it.amount }
            "Payee A–Z" -> out.sortedBy { txnTitle(it).lowercase() }
            "Payee Z–A" -> out.sortedByDescending { txnTitle(it).lowercase() }
            else -> out.sortedByDescending { it.at }
        }
    }
}

val sortOptions = listOf("Newest first", "Oldest first", "Biggest first", "Smallest first", "Payee A–Z", "Payee Z–A")

/** "Filter & sort" button showing how many filters are on. */
@Composable
fun FilterButton(f: LedgerFilter, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
        Text(if (f.activeCount > 0) "Filter & sort · ${f.activeCount}" else "Filter & sort · ${f.sort.lowercase()}", fontSize = 13.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSortSheet(current: LedgerFilter, accounts: Map<String, AccountEntity>, onDismiss: () -> Unit, onApply: (LedgerFilter) -> Unit) {
    var f by remember { mutableStateOf(current) }
    var min by remember { mutableStateOf(current.minAmount?.let { (it / 100).toString() } ?: "") }
    var max by remember { mutableStateOf(current.maxAmount?.let { (it / 100).toString() } ?: "") }
    var catOpen by remember { mutableStateOf(false) }
    val acctLabels = remember(accounts) { accounts.values.filter { it.mergedInto == null && !it.hidden }.map { Store.repo.accountLabel(it.accountKey, accounts) }.distinct().sorted() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text("Filter & sort", style = MaterialTheme.typography.titleLarge)
            Label("Sort by"); Chips(sortOptions, f.sort) { f = f.copy(sort = it) }
            Label("Money"); Chips(listOf("Any", "Money out", "Money in"), f.direction) { f = f.copy(direction = it) }
            Label("Period"); Chips(listOf("All time", "This month", "Last month", "Last 3 months", "This FY", "Last FY"), f.period) { f = f.copy(period = it) }
            Label("Tagged by"); Chips(listOf("Anyone", "Not tagged yet", "Me", "My rules", "Automatic"), f.taggedBy) { f = f.copy(taggedBy = it) }
            Label("Amount (₹)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(min, { min = it.filter { c -> c.isDigit() } }, Modifier.weight(1f), label = { Text("Min") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(max, { max = it.filter { c -> c.isDigit() } }, Modifier.weight(1f), label = { Text("Max") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Label("Categories")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                f.categories.forEach { c -> InputChip(selected = true, onClick = { f = f.copy(categories = f.categories - c) }, label = { Text(Categories.name(c) + "  ✕") }) }
                AssistChip(onClick = { catOpen = true }, label = { Text("+ Add category") })
            }
            if (acctLabels.isNotEmpty()) {
                Label("Accounts")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    acctLabels.forEach { a ->
                        FilterChip(selected = a in f.accounts, onClick = { f = f.copy(accounts = if (a in f.accounts) f.accounts - a else f.accounts + a) }, label = { Text(a) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { f = LedgerFilter(); min = ""; max = "" }, modifier = Modifier.weight(1f)) { Text("Reset") }
                Button(onClick = { onApply(f.copy(minAmount = min.toLongOrNull()?.times(100), maxAmount = max.toLongOrNull()?.times(100))) }, modifier = Modifier.weight(1f)) { Text("Apply") }
            }
        }
    }
    if (catOpen) CategoryDialog(null, { catOpen = false }, includeFlows = true) { c -> catOpen = false; f = f.copy(categories = f.categories + c) }
}
