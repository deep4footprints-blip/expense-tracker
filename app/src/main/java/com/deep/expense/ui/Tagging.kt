package com.deep.expense.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.model.FlowType
import com.deep.expense.data.TxnEntity
import com.deep.expense.util.Fmt

/** Three answers: Expense (counts in spends), Income (counts in income), Ignore (transfers, card bills, investments… count in neither). */
enum class TagKind(val label: String) { SPEND("Expense"), INCOME("Income"), NOT_SPEND("Ignore") }

data class NotSpendOption(val label: String, val sub: String, val flow: FlowType, val category: String)
val notSpendOptions = listOf(
    NotSpendOption("Transfer to self", "Between your own accounts", FlowType.TRANSFER, Categories.SELF),
    NotSpendOption("Sent to someone", "Family, friend, will be paid back", FlowType.TRANSFER, Categories.TRANSFER),
    NotSpendOption("Credit card bill", "Paying your card — the spends are already counted", FlowType.TRANSFER, Categories.CARD_BILL),
    NotSpendOption("Investment", "Stocks, mutual funds, FD, gold, NPS", FlowType.INVESTMENT, Categories.INVESTMENT),
    NotSpendOption("Cash withdrawal", "ATM — count cash spends separately", FlowType.TRANSFER, Categories.CASH),
    NotSpendOption("Refund", "Money back for an earlier spend", FlowType.REFUND, Categories.REFUND),
    NotSpendOption("Duplicate / not real", "Hide it from everything", FlowType.EXCLUDED, Categories.TRANSFER),
)

fun kindOf(t: TxnEntity): TagKind = when {
    t.flow == "INCOME" -> TagKind.INCOME
    t.flow in setOf("EXPENSE", "FEE", "EMI") -> TagKind.SPEND
    else -> TagKind.NOT_SPEND
}

fun tagLabel(t: TxnEntity): String = when (kindOf(t)) {
    TagKind.SPEND -> Categories.name(t.category)
    TagKind.INCOME -> Categories.name(t.category)
    TagKind.NOT_SPEND -> if (t.flow == "EXCLUDED") "Duplicate / not real" else notSpendOptions.firstOrNull { it.category == t.category }?.label ?: Categories.name(t.category)
}

@Composable
fun KindTabs(kind: TagKind, onKind: (TagKind) -> Unit, allowIncome: Boolean = true) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.surface2).padding(4.dp)) {
        TagKind.entries.filter { allowIncome || it != TagKind.INCOME }.forEach { k ->
            val sel = k == kind
            val col = when (k) { TagKind.SPEND -> Palette.blue; TagKind.NOT_SPEND -> Palette.muted; TagKind.INCOME -> Palette.down }
            Text(k.label, Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (sel) Palette.surface else Color.Transparent)
                .clickable { onKind(k) }.padding(vertical = 10.dp),
                textAlign = TextAlign.Center, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) col else Palette.muted, fontSize = 14.sp)
        }
    }
}

/** Icon grid of categories — 4 per row, with a search box. */
@Composable
fun CategoryGrid(ids: List<String>, current: String?, suggested: List<String> = emptyList(), income: Boolean = false, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var newOpen by remember { mutableStateOf(false) }
    CategoryVersion.v   // redraw when you add a category
    Column {
        if (ids.size > 12) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search categories") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(14.dp))
        val shown = ids.filter { q.isBlank() || Categories.name(it).contains(q, true) || Categories.get(it).group.contains(q, true) }
        val sugg = suggested.filter { it in shown }.distinct().take(4)
        if (sugg.isNotEmpty() && q.isBlank()) {
            Text("Suggested", color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            GridRows(sugg, current, onPick)
        }
        val groups = shown.groupBy { Categories.get(it).group }
        groups.forEach { (g, list) ->
            Text(if (g == Categories.ONE_TIME_GROUP) "One-time big purchases" else g, color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            GridRows(list, current, onPick)
        }
        OutlinedButton(onClick = { newOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("New category")
        }
    }
    if (newOpen) CategoryEditDialog(null, income, onDismiss = { newOpen = false }) { c -> newOpen = false; onPick(c.id) }
}

/** Add or edit one of your own categories: name, group and icon. */
@Composable
fun CategoryEditDialog(existing: com.deep.expense.core.ledger.Category?, income: Boolean, onDismiss: () -> Unit, onSaved: (com.deep.expense.core.ledger.Category) -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    val groups = if (income) listOf("Income") else Categories.groups
    var group by remember { mutableStateOf(existing?.group ?: groups.first()) }
    var icon by remember { mutableStateOf(existing?.icon ?: "star") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Palette.surface,
        title = { Text(if (existing == null) "New category" else "Edit category") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(32) }, Modifier.fillMaxWidth(), label = { Text("Name, e.g. Pet care, Bike EMI") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                if (!income) Picker("Group", group, groups, { if (it == Categories.ONE_TIME_GROUP) "One-time big purchases" else it }, { group = it }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("Icon", color = Palette.muted, fontSize = 12.sp)
                pickableIcons.chunked(6).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { (k, v) ->
                            val sel = k == icon
                            Box(Modifier.weight(1f).padding(3.dp).aspectRatio(1f).clip(CircleShape)
                                .background(if (sel) Palette.gold.copy(alpha = 0.25f) else Palette.surface2).clickable { icon = k }, contentAlignment = Alignment.Center) {
                                Icon(v, k, tint = if (sel) Palette.gold else Palette.muted, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val id = existing?.id ?: ("custom." + name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").take(20) + "." + (System.currentTimeMillis() % 100000))
                val c = com.deep.expense.core.ledger.Category(id, if (income) "Income" else group, name.trim(), icon = icon, custom = true)
                com.deep.expense.Store.repo.saveCategory(c); onSaved(c)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun GridRows(list: List<String>, current: String?, onPick: (String) -> Unit) {
    list.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { id ->
                val sel = id == current
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (sel) CatStyle.color(id).copy(alpha = 0.10f) else Color.Transparent)
                    .clickable { onPick(id) }.padding(vertical = 8.dp, horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        CatIcon(id, 46.dp)
                        if (sel) Box(Modifier.size(16.dp).clip(CircleShape).background(Palette.down), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(Categories.name(id), fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp)
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun NotSpendList(current: TxnEntity?, onPick: (NotSpendOption) -> Unit) {
    Column {
        notSpendOptions.forEach { o ->
            val sel = current != null && kindOf(current) == TagKind.NOT_SPEND && ((o.flow == FlowType.EXCLUDED && current.flow == "EXCLUDED") || (o.flow != FlowType.EXCLUDED && current.category == o.category))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) Palette.surface2 else Color.Transparent).clickable { onPick(o) }
                .padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CatIcon(if (o.flow == FlowType.EXCLUDED) Categories.UNCATEGORISED else o.category, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(o.label, fontWeight = FontWeight.Medium); Text(o.sub, color = Palette.muted, fontSize = 12.sp) }
                if (sel) Icon(Icons.Rounded.Check, null, tint = Palette.down)
            }
        }
    }
}

/** Everything needed to tag one transaction. Calls [onTag] with the chosen type and category. */
@Composable
fun TagPicker(t: TxnEntity, suggested: List<String>, rememberPayee: Boolean, onRemember: (Boolean) -> Unit, onTag: (FlowType, String) -> Unit) {
    var kind by remember(t.id, t.flow) { mutableStateOf(kindOf(t)) }
    val who = t.merchant ?: t.person
    Column {
        KindTabs(kind, { kind = it })
        Text(when (kind) {
            TagKind.SPEND -> "Counts in your spends"
            TagKind.INCOME -> "Counts in your income"
            TagKind.NOT_SPEND -> "Counts in neither — transfers, card bills, investments, cash, refunds"
        }, color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(8.dp))
        if (who != null) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Apply to all ${if (t.direction == "DEBIT") "payments to" else "money from"} $who", Modifier.weight(1f), fontSize = 13.sp, color = Palette.muted, maxLines = 2)
            Switch(checked = rememberPayee, onCheckedChange = onRemember)
        }
        AnimatedContent(kind, label = "kind", transitionSpec = { fadeIn() togetherWith fadeOut() }) { k ->
            when (k) {
                TagKind.SPEND -> Column {
                    val big = t.amount >= 2_500_000L && t.direction == "DEBIT"
                    if (big && !Categories.isOneTime(t.category)) Text("Big amount? If it's a one-off — a bike, phone, furniture — pick a One-time category. " +
                        "It still counts as spend, but won't distort your monthly budget and pace.", color = Palette.gold, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                    val sugg = if (big) Categories.all.filter { it.group == Categories.ONE_TIME_GROUP }.map { it.id }.take(2) + suggested else suggested
                    CategoryGrid(Categories.spendCategories.map { it.id }, if (kindOf(t) == TagKind.SPEND) t.category else null, sugg) { onTag(FlowType.EXPENSE, it) }
                }
                TagKind.INCOME -> CategoryGrid(Categories.incomeCategories.map { it.id }, if (kindOf(t) == TagKind.INCOME) t.category else null, income = true) { onTag(FlowType.INCOME, it) }
                TagKind.NOT_SPEND -> NotSpendList(t) { o -> onTag(o.flow, o.category) }
            }
        }
    }
}

/** Bottom sheet wrapper around [TagPicker]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagSheet(t: TxnEntity, suggested: List<String>, onDismiss: () -> Unit, onTag: (FlowType, String, Boolean) -> Unit) {
    var rememberPayee by remember { mutableStateOf(true) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Palette.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(txnTitle(t), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text("${Fmt.shortDate(t.at)} · ${timeLabel(t.at)}", color = Palette.muted, fontSize = 12.sp)
                }
                Text((if (t.direction == "CREDIT") "+ " else "") + Fmt.money(t.amount, decimals = true), fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    color = if (t.direction == "CREDIT") Palette.down else Palette.text)
            }
            Spacer(Modifier.height(12.dp))
            TagPicker(t, suggested, rememberPayee, { rememberPayee = it }) { f, c -> onTag(f, c, rememberPayee) }
        }
    }
}

/** Category-only picker (budgets, defaults, reminders) in the same icon-grid style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryDialog(current: String?, onDismiss: () -> Unit, includeFlows: Boolean = false, onPick: (String) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Palette.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text("Select a category", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            CategoryGrid((if (includeFlows) Categories.all else Categories.spendCategories).map { it.id }, current) { onPick(it) }
        }
    }
}

/** Small pill showing how a transaction is tagged; tap to change. */
@Composable
fun TagPill(t: TxnEntity, onClick: () -> Unit) {
    val k = kindOf(t)
    val col = when (k) { TagKind.SPEND -> CatStyle.color(t.category); TagKind.INCOME -> Palette.down; TagKind.NOT_SPEND -> Palette.muted }
    Row(Modifier.clip(RoundedCornerShape(20.dp)).border(1.dp, col.copy(alpha = 0.4f), RoundedCornerShape(20.dp)).background(col.copy(alpha = 0.08f))
        .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(CatStyle.icon(t.category), null, tint = col, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("${k.label} · ${tagLabel(t)}", color = col, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Categories you've used for this payee (most first), then the payee's guess — fed to the "Suggested" row. */
fun suggestionsFor(t: TxnEntity, all: List<TxnEntity>): List<String> {
    val who = t.merchant ?: t.person
    val mine = if (who == null) emptyList() else all.asSequence().filter { (it.merchant ?: it.person) == who && it.categorySource == "user" }
        .groupingBy { it.category }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.toList()
    val common = all.asSequence().filter { it.categorySource == "user" && it.direction == t.direction }.groupingBy { it.category }.eachCount()
        .entries.sortedByDescending { it.value }.map { it.key }.take(6).toList()
    return (mine + listOfNotNull(t.category.takeIf { it != Categories.UNCATEGORISED && Categories.get(it).group !in setOf("Flows", "Income") }) + common)
        .filter { Categories.get(it).group !in setOf("Flows", "Income") }.distinct()
}

/** Tag many transactions at once (e.g. everything a filter shows). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BulkTagSheet(count: Int, total: Long, onDismiss: () -> Unit, onTag: (FlowType, String) -> Unit) {
    var kind by remember { mutableStateOf(TagKind.SPEND) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text("Tag $count transactions", style = MaterialTheme.typography.titleMedium)
            Text("${Fmt.money(total, force = true)} in total · each one gets the same tag", color = Palette.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            KindTabs(kind, { kind = it })
            Spacer(Modifier.height(8.dp))
            when (kind) {
                TagKind.SPEND -> CategoryGrid(Categories.spendCategories.map { it.id }, null) { onTag(FlowType.EXPENSE, it) }
                TagKind.INCOME -> CategoryGrid(Categories.incomeCategories.map { it.id }, null, income = true) { onTag(FlowType.INCOME, it) }
                TagKind.NOT_SPEND -> NotSpendList(null) { o -> onTag(o.flow, o.category) }
            }
        }
    }
}
