package com.deep.expense

import android.app.Application
import com.deep.expense.data.AppDatabase
import com.deep.expense.data.Prefs
import com.deep.expense.data.Repository
import com.deep.expense.notify.Notifier
import com.deep.expense.work.Schedules
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Manual service locator: one DB, one repository, one app-wide scope. */
object Store {
    lateinit var app: ExpenseApp
    val prefs by lazy { Prefs(app) }
    val db by lazy { AppDatabase.open(app) }
    val repo by lazy { Repository(db, prefs) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

class ExpenseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.app = this
        PDFBoxResourceLoader.init(this)
        Notifier.createChannels(this)
        com.deep.expense.core.ledger.Categories.custom = com.deep.expense.core.ledger.Categories.decodeCustom(Store.prefs.customCategories)
        Schedules.ensure(this)
        if (Store.prefs.useContacts) Store.scope.launch { Store.repo.contacts = com.deep.expense.data.ContactNames.load(this@ExpenseApp) }
    }
}
