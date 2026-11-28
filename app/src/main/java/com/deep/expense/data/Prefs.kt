package com.deep.expense.data

import android.content.Context
import com.deep.expense.core.model.OwnIdentity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Non-secret settings. Secrets (DB key, backup passphrase, PDF passwords) live in Crypto's secure store. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var onboarded: Boolean get() = p.getBoolean("onboarded", false); set(v) = p.edit().putBoolean("onboarded", v).apply()
    var lastSweepAt: Long get() = p.getLong("lastSweepAt", 0); set(v) = p.edit().putLong("lastSweepAt", v).apply()
    var initialScanDone: Boolean get() = p.getBoolean("initialScanDone", false); set(v) = p.edit().putBoolean("initialScanDone", v).apply()
    var parserVersion: Int get() = p.getInt("parserVersion", 0); set(v) = p.edit().putInt("parserVersion", v).apply()

    var lockEnabled: Boolean get() = p.getBoolean("lockEnabled", false); set(v) = p.edit().putBoolean("lockEnabled", v).apply()
    var lockTimeoutMin: Int get() = p.getInt("lockTimeoutMin", 1); set(v) = p.edit().putInt("lockTimeoutMin", v).apply()
    var secureScreen: Boolean get() = p.getBoolean("secureScreen", false); set(v) = p.edit().putBoolean("secureScreen", v).apply()
    private val _hide = MutableStateFlow(p.getBoolean("hideAmounts", false))
    val hideAmounts: StateFlow<Boolean> = _hide
    fun setHideAmounts(v: Boolean) { p.edit().putBoolean("hideAmounts", v).apply(); _hide.value = v }

    var txnNotifications: Boolean get() = p.getBoolean("txnNotif", true); set(v) = p.edit().putBoolean("txnNotif", v).apply()
    var weeklyDigest: Boolean get() = p.getBoolean("digest", true); set(v) = p.edit().putBoolean("digest", v).apply()
    var budgetAlerts: Boolean get() = p.getBoolean("budgetAlerts", true); set(v) = p.edit().putBoolean("budgetAlerts", v).apply()
    /** Payments to people below this (paise) count as spend before review. Default ₹1,000. */
    var p2pThresholdPaise: Long get() = p.getLong("p2pThreshold", 100_000); set(v) = p.edit().putLong("p2pThreshold", v).apply()
    /** Data window start (epoch ms, IST). Default: start of FY 2026-27 (1 Apr 2026). 0 = everything. */
    var historyStart: Long
        get() {
            // v2: you asked to track from 1 Oct 2026 — applied once, after that your own choice in Settings wins
            if (!p.getBoolean("windowOct26", false)) p.edit().putLong("historyStart", OCT_2026).putBoolean("windowOct26", true).apply()
            return p.getLong("historyStart", OCT_2026)
        }
        set(v) = p.edit().putLong("historyStart", v).putBoolean("windowOct26", true).apply()
    /** Set when the window is widened: the next sweep re-reads the inbox from here. */
    var rescanFrom: Long get() = p.getLong("rescanFrom", -1); set(v) = p.edit().putLong("rescanFrom", v).apply()
    var purgedBefore: Long get() = p.getLong("purgedBefore", 0); set(v) = p.edit().putLong("purgedBefore", v).apply()
    /** Axio's cash setting: count ATM withdrawals as spend (then cash spends you add are not counted twice). */
    var atmAsSpend: Boolean get() = p.getBoolean("atmAsSpend", false); set(v) = p.edit().putBoolean("atmAsSpend", v).apply()
    var dailySummary: Boolean get() = p.getBoolean("dailySummary", true); set(v) = p.edit().putBoolean("dailySummary", v).apply()
    var locationTagging: Boolean get() = p.getBoolean("locationTagging", false); set(v) = p.edit().putBoolean("locationTagging", v).apply()
    var billRemindDays: Int get() = p.getInt("billRemindDays", 2); set(v) = p.edit().putInt("billRemindDays", v).apply()
    var sentBillAlerts: Set<String> get() = p.getStringSet("sentBillAlerts", emptySet())!!; set(v) = p.edit().putStringSet("sentBillAlerts", v).apply()
    /** Overall monthly budget in paise (0 = none), Axio's "Overall budget". */
    var overallBudget: Long get() = p.getLong("overallBudget", 0); set(v) = p.edit().putLong("overallBudget", v).apply()
    var dismissedRecurring: Set<String> get() = p.getStringSet("dismissedRecurring", emptySet())!!; set(v) = p.edit().putStringSet("dismissedRecurring", v).apply()
    var themeMode: String get() = p.getString("themeMode", "dark")!!; set(v) = p.edit().putString("themeMode", v).apply()
    var customCategories: String get() = p.getString("customCategories", "")!!; set(v) = p.edit().putString("customCategories", v).apply()
    var useContacts: Boolean get() = p.getBoolean("useContacts", false); set(v) = p.edit().putBoolean("useContacts", v).apply()
    var notificationCapture: Boolean get() = p.getBoolean("notifCapture", false); set(v) = p.edit().putBoolean("notifCapture", v).apply()

    var backupTreeUri: String? get() = p.getString("backupTree", null); set(v) = p.edit().putString("backupTree", v).apply()
    var lastBackupAt: Long get() = p.getLong("lastBackupAt", 0); set(v) = p.edit().putLong("lastBackupAt", v).apply()
    var lastBackupResult: String? get() = p.getString("lastBackupResult", null); set(v) = p.edit().putString("lastBackupResult", v).apply()

    var ownVpas: Set<String> get() = p.getStringSet("ownVpas", emptySet())!!; set(v) = p.edit().putStringSet("ownVpas", v).apply()
    var ownNames: Set<String> get() = p.getStringSet("ownNames", emptySet())!!; set(v) = p.edit().putStringSet("ownNames", v).apply()
    var extraInvestment: Set<String> get() = p.getStringSet("extraInvestment", emptySet())!!; set(v) = p.edit().putStringSet("extraInvestment", v).apply()

    /** Budget alert dedup: "category|yyyy-mm|80" keys already sent. */
    var sentBudgetAlerts: Set<String> get() = p.getStringSet("sentBudgetAlerts", emptySet())!!; set(v) = p.edit().putStringSet("sentBudgetAlerts", v).apply()

    fun ownIdentity(ownAccountKeys: Set<String>) = OwnIdentity(ownVpas.map { it.lowercase() }.toSet(), ownNames, ownAccountKeys)

    fun export(): Map<String, Any?> = p.all
    fun import(m: Map<String, Any?>) {
        val e = p.edit()
        for ((k, v) in m) when (v) {
            is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
            is String -> e.putString(k, v); is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
        }
        e.apply(); _hide.value = p.getBoolean("hideAmounts", false)
    }
    companion object {
        val OCT_2026: Long = java.time.LocalDate.of(2026, 10, 1).atStartOfDay(java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
    }
}
