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
    val v by Store.repo.factsState.collectAsStateWithLifecycle()
    return v
}

@Composable
fun rememberTxns(): List<TxnEntity> {
    val v by Store.repo.txnsState.collectAsStateWithLifecycle()
    return v
}

@Composable
fun rememberAccounts(): Map<String, AccountEntity> {
    val v by Store.repo.accountsState.collectAsStateWithLifecycle()
    return remember(v) { v.associateBy { it.accountKey } }
}

@Composable
fun hideAmounts(): Boolean { val v by Store.prefs.hideAmounts.collectAsStateWithLifecycle(); return v }

fun enc(s: String): String = android.net.Uri.encode(s)
