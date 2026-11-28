package com.deep.expense.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A7: immutable raw vault. OTP bodies are never stored (body = null, hash kept so we don't re-read them). */
@Entity(tableName = "raw_message", indices = [Index(value = ["hash"], unique = true), Index("receivedAt"), Index("sender")])
data class RawMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hash: String,
    val source: String,            // SMS / NOTIFICATION / SHARE / IMPORT / MANUAL
    val sender: String,
    val body: String?,
    val receivedAt: Long,
    val simId: Int = -1,
    val importBatch: Long? = null,
    val parsedType: String = "UNKNOWN",
    val parserId: String = "none",
    val confidence: Float = 0f,
    val financial: Boolean = false,
    val needsReview: Boolean = false,
    val ignored: Boolean = false,  // user said "not a transaction" in the review inbox
)

@Entity(tableName = "txn", indices = [Index(value = ["key"], unique = true), Index("at"), Index("accountKey", "at"), Index("merchant", "at"), Index("rawId"), Index("importBatch")])
data class TxnEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawId: Long?,
    val key: String,
    val source: String,
    val sender: String,
    val institution: String?,
    val accountKey: String?,
    val accountType: String,
    val direction: String,
    val amount: Long,
    val at: Long,
    val dateOnly: Boolean = false,
    val channel: String,
    val counterpartyRaw: String?,
    val refNo: String?,
    val msgType: String,
    val balanceAfter: Long?,
    val body: String,
    val confidence: Float,
    val parserId: String,
    val importBatch: Long? = null,
    // ---- derived by the ledger engine (rewritten on every recompute)
    val flow: String = "EXPENSE",
    val status: String = "SUCCESS",
    val merchant: String? = null,
    val person: String? = null,
    val category: String = "other.uncategorised",
    val categorySource: String = "default",
    val linkType: String? = null,
    val linkedTo: Long? = null,
    val tags: String = "",
    val countsAsSpend: Boolean = false,
    val live: Boolean = true,
)

/** Survives re-parse; keyed by TxnEntity.key. */
@Entity(tableName = "txn_override")
data class OverrideEntity(
    @PrimaryKey val key: String,
    val category: String? = null,
    val flow: String? = null,
    val merchant: String? = null,
    val excluded: Boolean? = null,
    val tags: String = "",
    val note: String? = null,
    val receiptPath: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** C1-C6: discovered accounts with your metadata. */
@Entity(tableName = "account")
data class AccountEntity(
    @PrimaryKey val accountKey: String,
    val institution: String?,
    val last4: String?,
    val type: String,
    val displayName: String? = null,
    val confirmedOwn: Boolean? = null,
    val mergedInto: String? = null,
    val limitGroup: String? = null,     // C6: cards sharing one credit limit
    val creditLimit: Long? = null,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    // ---- Axio-style account settings (v2)
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,        // hidden from all views and totals
    @ColumnInfo(defaultValue = "0") val notExpense: Boolean = false,    // debits here never count as spend
    @ColumnInfo(defaultValue = "0") val notIncome: Boolean = false,     // credits here never count as income
    val color: Int? = null,
    val billingDay: Int? = null,                                        // card statement day, 1..28
    val defaultCategory: String? = null,                                // used when nothing else categorises a debit
)

/** E4/E6: merchant aliases, renames, merges and "this is a person" marks. */
@Entity(tableName = "alias")
data class AliasEntity(@PrimaryKey val raw: String, val canonical: String, val isPerson: Boolean = false)

@Entity(tableName = "rule")
data class RuleEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val encoded: String, val sortOrder: Int = 0)

@Entity(tableName = "budget")
data class BudgetEntity(@PrimaryKey val category: String, val limitPaise: Long, val rollover: Boolean = false)

/** F5: trip/event mode — every live txn in [fromAt, toAt) gets the tag. */
@Entity(tableName = "event")
data class EventEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val fromAt: Long, val toAt: Long)

/** A16: import batches with undo. */
@Entity(tableName = "import_batch")
data class ImportBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val fileName: String,
    val kind: String,
    val bank: String?,
    val accountKey: String?,
    val rowsFound: Int,
    val added: Int,
    val duplicates: Int,
    val fromDate: Long,
    val toDate: Long,
    val undone: Boolean = false,
)

/** Non-money messages that matter: mandate pre-debits, registrations/revocations, card statements, due reminders (H2-H4, C5). */
@Entity(tableName = "notice", indices = [Index(value = ["rawId"], unique = true), Index("type")])
data class NoticeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawId: Long,
    val type: String,
    val at: Long,
    val accountKey: String?,
    val merchant: String?,
    val amount: Long?,
    val dueDate: Long?,
    val totalDue: Long?,
    val minDue: Long?,
    val availableLimit: Long?,
)

/** Bill and income reminders (Axio "Bills"): yours, or confirmed from a detected recurring payment. */
@Entity(tableName = "reminder")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: String = "BILL",            // BILL (money out) or INCOME (money in)
    val amount: Long? = null,             // null = varies
    val dueDay: Int,                      // day of month 1..31 (clamped to month length)
    val everyMonths: Int = 1,             // 1 monthly, 3 quarterly, 6, 12 yearly; 0 = once
    val startMonth: String,               // yyyy-MM of the first occurrence
    val matchText: String? = null,        // payee text that marks it paid when a payment shows up
    val category: String? = null,
    val color: Int? = null,
    val hidden: Boolean = false,
    val manualPaid: String = "",          // comma list of yyyy-MM marked paid by hand
    val manualUnpaid: String = "",        // comma list of yyyy-MM marked unpaid by hand (overrides auto-match)
    val createdAt: Long = System.currentTimeMillis(),
)

/** Where you were when a transaction SMS arrived (only if you turn on location tagging). */
@Entity(tableName = "txn_location")
data class LocationEntity(@PrimaryKey val txnKey: String, val lat: Double, val lon: Double, val accuracy: Float, val at: Long)
