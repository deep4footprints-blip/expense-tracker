package com.deep.expense.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.deep.expense.core.ledger.ActionType
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.ledger.Condition
import com.deep.expense.core.ledger.Rule
import com.deep.expense.core.ledger.RuleAction
import com.deep.expense.core.ledger.RuleField
import com.deep.expense.core.ledger.RuleOp
import com.deep.expense.core.ledger.RulesEngine
import com.deep.expense.core.model.FlowType
import com.deep.expense.ui.CategoryDialog
import com.deep.expense.ui.Divider
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import com.deep.expense.ui.Picker
import com.deep.expense.ui.Row2
import com.deep.expense.ui.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun describe(c: Condition) = "${c.field.name.lowercase().replace('_', ' ')} ${c.op.name.lowercase()} ${c.value}${if (c.op == RuleOp.BETWEEN) " and ${c.value2}" else ""}"
private fun describe(a: RuleAction) = when (a.type) {
    ActionType.SET_CATEGORY -> "→ ${Categories.name(a.value)}"
    ActionType.SET_FLOW -> "→ flow ${a.value.lowercase()}"
    ActionType.SET_MERCHANT -> "→ merchant ${a.value}"
    ActionType.ADD_TAG -> "→ #${a.value}"
    ActionType.EXCLUDE -> "→ don't count"
}

/** F2 list. */
@Composable
fun RulesScreen(nav: NavController, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rows by remember { Store.repo.dao.rulesFlow() }.collectAsStateWithLifecycle(emptyList())
    val rules = rows.mapNotNull { RulesEngine.decode(it.encoded) }
    Screen("Rules", onBack) {
        item {
            Muted("Rules run after automatic detection and before your one-off edits. ‘Apply to all similar’ on a transaction creates one for you.")
            Spacer(Modifier.height(8.dp))
            Button(onClick = { nav.navigate("rule/0") }, modifier = Modifier.fillMaxWidth()) { Text("New rule") }
        }
        items(rules, key = { it.id }) { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row2(r.name, if (r.enabled) "On" else "Off", r.conditions.joinToString(if (r.matchAll) " AND " else " OR ") { describe(it) } + "  " + r.actions.joinToString(", ") { describe(it) },
                        rightColor = if (r.enabled) Palette.gold else Palette.faint) { nav.navigate("rule/${r.id}") }
                }
                Switch(checked = r.enabled, onCheckedChange = { on -> scope.launch { Store.repo.addRule(r.copy(enabled = on), recomputeAfter = true) } })
            }
            Divider()
        }
    }
}

/** F2 editor: conditions with AND/OR, any number of actions. */
@Composable
fun RuleEditScreen(id: Long, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var matchAll by remember { mutableStateOf(true) }
    val conds = remember { mutableStateListOf(Condition(RuleField.MERCHANT, RuleOp.CONTAINS, "")) }
    val acts = remember { mutableStateListOf(RuleAction(ActionType.SET_CATEGORY, "food.dining")) }
    var catFor by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        if (id > 0) withContext(Dispatchers.IO) { Store.repo.dao.allRules().firstOrNull { it.id == id } }?.let { RulesEngine.decode(it.encoded) }?.let { r ->
            name = r.name; matchAll = r.matchAll; conds.clear(); conds.addAll(r.conditions); acts.clear(); acts.addAll(r.actions)
        }
    }
    Screen(if (id > 0) "Edit rule" else "New rule", onBack) {
        item {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Rule name") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Match all conditions", Modifier.weight(1f)); Switch(matchAll, { matchAll = it }) }
            Muted(if (matchAll) "Every condition must match (AND)" else "Any condition can match (OR)")
            Label("If")
        }
        items(conds.size) { i ->
            val c = conds[i]
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picker("Field", c.field, RuleField.entries, { it.name.lowercase().replace('_', ' ') }, { conds[i] = c.copy(field = it) }, Modifier.weight(1f))
                    Picker("Op", c.op, RuleOp.entries, { it.name.lowercase() }, { conds[i] = c.copy(op = it) }, Modifier.weight(1f))
                }
                OutlinedTextField(c.value, { conds[i] = c.copy(value = it) }, Modifier.fillMaxWidth(), label = { Text(hintFor(c.field)) }, singleLine = true)
                if (c.op == RuleOp.BETWEEN) OutlinedTextField(c.value2, { conds[i] = c.copy(value2 = it) }, Modifier.fillMaxWidth(), label = { Text("and") }, singleLine = true)
                if (conds.size > 1) TextButton(onClick = { conds.removeAt(i) }) { Text("Remove condition", color = Palette.muted) }
            }
        }
        item { OutlinedButton(onClick = { conds += Condition(RuleField.MERCHANT, RuleOp.CONTAINS, "") }) { Text("Add condition") }; Label("Then") }
        items(acts.size) { i ->
            val a = acts[i]
            Panel {
                Picker("Action", a.type, ActionType.entries, { describeType(it) }, { acts[i] = RuleAction(it, if (it == ActionType.SET_FLOW) FlowType.TRANSFER.name else "") }, Modifier.fillMaxWidth())
                when (a.type) {
                    ActionType.SET_CATEGORY -> OutlinedButton(onClick = { catFor = i }, modifier = Modifier.fillMaxWidth()) { Text("Category: ${Categories.name(a.value)}") }
                    ActionType.SET_FLOW -> Picker("Flow", a.value, FlowType.entries.filter { it != FlowType.EXCLUDED }.map { it.name }, { it.lowercase() }, { acts[i] = a.copy(value = it) }, Modifier.fillMaxWidth())
                    ActionType.EXCLUDE -> Muted("Matching transactions won't count in any total")
                    else -> OutlinedTextField(a.value, { acts[i] = a.copy(value = it) }, Modifier.fillMaxWidth(), label = { Text(if (a.type == ActionType.ADD_TAG) "Tag" else "Merchant name") }, singleLine = true)
                }
                if (acts.size > 1) TextButton(onClick = { acts.removeAt(i) }) { Text("Remove action", color = Palette.muted) }
            }
        }
        item {
            OutlinedButton(onClick = { acts += RuleAction(ActionType.ADD_TAG, "") }) { Text("Add action") }
            error?.let { Text(it, color = Palette.up) }
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                val c = conds.filter { it.value.isNotBlank() }
                if (c.isEmpty()) { error = "Add at least one condition with a value"; return@Button }
                val r = Rule(if (id > 0) id else 0, name.ifBlank { describe(c.first()) }, c, matchAll, acts.toList(), true)
                scope.launch { Store.repo.addRule(r, recomputeAfter = true); onBack() }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save and apply to all transactions") }
            if (id > 0) TextButton(onClick = { scope.launch { Store.repo.deleteRule(id); onBack() } }) { Text("Delete rule", color = Palette.up) }
        }
    }
    catFor?.let { i -> CategoryDialog(acts[i].value, { catFor = null }) { acts[i] = acts[i].copy(value = it); catFor = null } }
}

private fun describeType(t: ActionType) = when (t) {
    ActionType.SET_CATEGORY -> "Set category"; ActionType.SET_FLOW -> "Set flow (transfer, investment…)"; ActionType.SET_MERCHANT -> "Rename merchant"
    ActionType.ADD_TAG -> "Add tag"; ActionType.EXCLUDE -> "Don't count"
}

private fun hintFor(f: RuleField) = when (f) {
    RuleField.AMOUNT -> "Amount in ₹"; RuleField.BODY -> "Text in the SMS (regex ok with op regex)"; RuleField.DAY_OF_WEEK -> "1 = Monday … 7 = Sunday"
    RuleField.DAY_OF_MONTH -> "1–31"; RuleField.HOUR -> "0–23"; RuleField.CHANNEL -> "UPI, CARD, ATM, NACH…"; RuleField.DIRECTION -> "DEBIT or CREDIT"
    RuleField.ACCOUNT -> "Account key, e.g. HDFC Bank:1234"; else -> "Value"
}
