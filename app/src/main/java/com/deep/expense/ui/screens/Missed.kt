package com.deep.expense.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.model.Direction
import com.deep.expense.core.parser.SmsParser
import com.deep.expense.data.RawMessageEntity
import com.deep.expense.ui.*
import com.deep.expense.ui.Label
import com.deep.expense.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Values handed to the Add screen when you report a missed SMS. */
object AddPrefill {
    data class P(val amount: Long?, val credit: Boolean, val merchant: String?, val at: Long, val note: String?, val rawId: Long?, val last4: String? = null)
    var pending: P? = null
    fun from(r: RawMessageEntity): P {
        val body = r.body ?: ""
        val p = SmsParser.parse(r.sender, body, r.receivedAt)
        val low = body.lowercase()
        val credit = p.direction?.let { it == Direction.CREDIT }
            ?: (Regex("^\\s*cr\\b|credited|received|deposited").containsMatchIn(low) && !Regex("^\\s*dr\\b|debited|spent|paid|sent").containsMatchIn(low))
        val amount = p.amount ?: com.deep.expense.core.parser.Extract.amount(body)
        val cp = p.counterpartyRaw ?: com.deep.expense.core.parser.Extract.counterparty(body)
        val last4 = p.accountHint ?: Regex("(?i)a/?c\\s*[x*]*(\\d{3,6})").find(body)?.groupValues?.get(1)
        return P(amount, credit, cp?.let { com.deep.expense.core.ledger.Merchants.clean(it) }, p.txnAt ?: r.receivedAt, "From SMS: ${r.sender}", r.id, last4)
    }
}

/** Axio's "Missed transaction" + "Report undetected SMS": money-looking SMS with no transaction, and a search over every stored SMS. */
@Composable
fun MissedScreen(nav: NavController, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val missed by remember { Store.repo.dao.missedFlow() }.collectAsStateWithLifecycle(emptyList())
    val review by remember { Store.repo.dao.reviewFlow() }.collectAsStateWithLifecycle(emptyList())
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RawMessageEntity>?>(null) }
    LaunchedEffect(q) {
        results = if (q.trim().length < 3) null else withContext(Dispatchers.IO) { Store.repo.dao.searchRaw(q.trim()) }
    }
    val list = (results ?: (review + missed).distinctBy { it.id }.sortedByDescending { it.receivedAt })
    Screen("Missed transactions", onBack) {
        item {
            Muted("Bank SMS that look like money moved but didn't become a transaction. Add the real ones; dismiss the rest.")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Report undetected SMS: search sender or text") })
            Label(if (results != null) "${list.size} matching SMS" else "${list.size} to check")
        }
        if (list.isEmpty()) item { EmptyNote("Nothing missed", "Every money SMS became a transaction") }
        items(list, key = { it.id }) { r ->
            AxCard {
                Muted("${r.sender} · ${Fmt.dateTime(r.receivedAt)}")
                Spacer(Modifier.height(4.dp))
                Text(r.body ?: "(not stored)", style = MaterialTheme.typography.bodyMedium, maxLines = 6)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        scope.launch {
                            val t = withContext(Dispatchers.IO) { Store.repo.dao.txnByRaw(r.id) }
                            if (t != null) nav.navigate("txn/${t.id}") else { AddPrefill.pending = AddPrefill.from(r); nav.navigate("add") }
                        }
                    }) { Text("Add transaction") }
                    TextButton(onClick = { scope.launch { Store.repo.ignoreRaw(r.id) } }) { Text("Not a transaction") }
                }
            }
        }
    }
}
