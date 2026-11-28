package com.deep.expense.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.ledger.RulesEngine
import com.deep.expense.data.TxnEntity
import com.deep.expense.data.toFact
import com.deep.expense.ui.CategoryDialog
import com.deep.expense.ui.Chips
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One person's unreviewed money flows, with a hint drawn from the pattern. */
data class PersonSummary(val name: String, val out: Long, val inn: Long, val outCount: Int, val inCount: Int, val lastAt: Long, val hint: String?)

fun summarisePeople(txns: List<TxnEntity>): List<PersonSummary> =
    txns.filter { it.live && it.category == Categories.PEOPLE && it.person != null }.groupBy { it.person!! }.map { (name, l) ->
        val outs = l.filter { it.direction == "DEBIT" }.sortedBy { it.at }
        val ins = l.filter { it.direction == "CREDIT" }
        val out = outs.sumOf { it.amount }; val inn = ins.sumOf { it.amount }
        val med = Insights.median(outs.map { it.amount })
        val regular = outs.size >= 3 && outs.count { abs(it.amount - med) <= med / 10 } >= outs.size * 2 / 3 &&
            outs.zipWithNext { a, b -> (b.at - a.at) / 86_400_000L }.let { g -> g.isNotEmpty() && g.count { it in 25..35 } >= g.size / 2 }
        val hint = when {
            out > 0 && inn >= out / 5 && ins.size >= 2 -> "Money goes both ways — likely you, family or a friend"
            regular -> "About ${Fmt.money(med)} every month — rent, household help or an EMI?"
            outs.size >= 8 && med < 50_000 -> "Many small payments — maybe a local shop"
            else -> null
        }
        PersonSummary(name, out, inn, outs.size, ins.size, l.maxOf { it.at }, hint)
    }.sortedByDescending { it.out + it.inn }

/** Review people and uncategorised merchants. Each answer becomes a rule over past and future transactions. */
@Composable
fun TidyScreen(nav: NavController, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val txns = rememberTxns()
    hideAmounts()
    val updating by Store.repo.updating.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf("People") }
    val handled = remember { mutableStateListOf<String>() }
    var spendFor by remember { mutableStateOf<String?>(null) }
    var catFor by remember { mutableStateOf<String?>(null) }

    val people = remember(txns) { summarisePeople(txns) }.filter { it.name !in handled }
    val uncats = remember(txns) {
        Insights.by(txns.filter { it.live && it.countsAsSpend && it.category == Categories.UNCATEGORISED && it.merchant != null }.map { it.toFact("") }) { it.merchant }
    }.filter { it.key !in handled }
    val totalOut = people.sumOf { it.out }
    val top10 = people.take(10).sumOf { it.out }

    com.deep.expense.ui.Screen("Review", onBack) {
        item {
            Chips(listOf("People", "Merchants"), tab) { tab = it }
            if (updating) Muted("Applying your answers to the whole ledger…", Modifier.padding(top = 6.dp))
        }
        if (tab == "People") {
            item {
                Label("Payments to people · not counted yet")
                Text(Fmt.money(totalOut) + " sent", style = MaterialTheme.typography.headlineSmall)
                Muted("${people.size} people. These don't count as spend or income until you say what they are" +
                    if (people.size > 10 && totalOut > 0) ". The top 10 cover ${top10 * 100 / totalOut}%." else ".")
                Muted("Payments under ${Fmt.money(Store.prefs.p2pThresholdPaise)} to people still count as spend (change in Settings).")
            }
            if (people.isEmpty()) item { Spacer(Modifier.height(16.dp)); Muted("Nobody left to review.") }
            items(people, key = { it.name }) { p ->
                Panel {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Muted("Sent ${Fmt.money(p.out)} (${p.outCount}×)" + (if (p.inn > 0) " · received ${Fmt.money(p.inn)} (${p.inCount}×)" else "") + " · last ${Fmt.date(p.lastAt)}")
                    p.hint?.let { Text(it, color = Palette.gold, style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                        OutlinedButton(onClick = { handled += p.name; scope.launch { Store.repo.classifyPerson(p.name, "me") } }) { Text("Me") }
                        OutlinedButton(onClick = { handled += p.name; scope.launch { Store.repo.classifyPerson(p.name, "transfer") } }) { Text("Transfer") }
                        OutlinedButton(onClick = { spendFor = p.name }) { Text("Spend…") }
                    }
                    TextButton(onClick = { nav.navigate("merchant/${enc(p.name)}") }) { Text("See payments", color = Palette.muted) }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Muted("Me: your own account at another bank (also added to your names). Transfer: money to family or friends that isn't your spending. Spend: rent, household help, a shop — pick the category.")
            }
        } else {
            item {
                Label("Uncategorised spend")
                Text(Fmt.money(uncats.sumOf { it.amount }), style = MaterialTheme.typography.headlineSmall)
                Muted("Pick a category once per merchant. It applies to every past and future payment there.")
            }
            items(uncats.take(60), key = { it.key }) { s ->
                Panel(onClick = { catFor = s.key }) {
                    Row { Text(s.key, Modifier.weight(1f)); Text(Fmt.money(s.amount)) }
                    Muted("${s.count} payments · tap to categorise")
                }
            }
        }
    }

    spendFor?.let { name ->
        CategoryDialog(null, { spendFor = null }) { cat ->
            spendFor = null; handled += name
            scope.launch { Store.repo.classifyPerson(name, "spend", cat) }
        }
    }
    catFor?.let { m ->
        CategoryDialog(null, { catFor = null }) { cat ->
            catFor = null; handled += m
            scope.launch { Store.repo.addRule(RulesEngine.similarRule(0, m, cat)); Store.repo.scheduleRecompute(100) }
        }
    }
}
