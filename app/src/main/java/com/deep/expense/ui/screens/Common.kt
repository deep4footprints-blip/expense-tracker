package com.deep.expense.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deep.expense.Store
import com.deep.expense.core.insights.Fact
import com.deep.expense.data.AccountEntity
import com.deep.expense.data.TxnEntity

@Composable
fun rememberFacts(): List<Fact> {
    val flow = remember { Store.repo.factsFlow() }
    val v by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    return v
}

@Composable
fun rememberTxns(): List<TxnEntity> {
    val flow = remember { Store.repo.dao.txnsFlow() }
    val v by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    return v
}

@Composable
fun rememberAccounts(): Map<String, AccountEntity> {
    val flow = remember { Store.repo.dao.accountsFlow() }
    val v by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    return remember(v) { v.associateBy { it.accountKey } }
}

@Composable
fun hideAmounts(): Boolean { val v by Store.prefs.hideAmounts.collectAsStateWithLifecycle(); return v }

fun enc(s: String): String = android.net.Uri.encode(s)
