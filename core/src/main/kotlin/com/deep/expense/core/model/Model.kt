package com.deep.expense.core.model

/** Money is always stored as Long paise. Never Double. */
typealias Paise = Long

enum class MsgType {
    DEBIT, CREDIT, FAILED, REVERSAL, REFUND, OTP, PROMO,
    MANDATE_PREDEBIT, MANDATE_REGISTERED, MANDATE_REVOKED,
    CARD_STATEMENT, CARD_PAYMENT_RECEIVED, PAYMENT_DUE_REMINDER,
    UPI_LITE_LOAD, UPI_LITE_SUMMARY, EMI_CONVERSION, BALANCE, INFO, UNKNOWN;

    val isMoneyMovement: Boolean
        get() = this == DEBIT || this == CREDIT || this == REVERSAL || this == REFUND ||
            this == CARD_PAYMENT_RECEIVED || this == UPI_LITE_LOAD || this == UPI_LITE_SUMMARY
}

enum class Direction { DEBIT, CREDIT }

enum class Channel { UPI, UPI_LITE, IMPS, NEFT, RTGS, POS, ECOM, CARD, ATM, NACH, AUTOPAY, CHEQUE, NETBANKING, WALLET, CASH, OTHER }

enum class FlowType { EXPENSE, INCOME, TRANSFER, INVESTMENT, REFUND, FEE, EMI, EXCLUDED }

enum class TxnStatus { SUCCESS, FAILED, REVERSED }

enum class AccountType { SAVINGS, CREDIT_CARD, WALLET, UPI_LITE, CASH, LOAN, INVESTMENT, UNKNOWN }

enum class LinkType { DUPLICATE_OF, TRANSFER_PAIR, REFUND_OF, BILL_PAYMENT_FOR, SUMMARY_SUPERSEDED }

enum class Source { SMS, IMPORT, NOTIFICATION, SHARE, MANUAL }

data class SenderId(val raw: String, val header: String, val suffix: Char?) {
    val isPromotional get() = suffix == 'P'
}

data class ParsedMessage(
    val type: MsgType,
    val amount: Paise? = null,
    val direction: Direction? = null,
    val accountHint: String? = null,
    val accountKind: AccountType? = null,
    val channel: Channel? = null,
    val counterpartyRaw: String? = null,
    val refNo: String? = null,
    val txnAt: Long? = null,
    val balanceAfter: Paise? = null,
    val availableLimit: Paise? = null,
    val dueDate: Long? = null,
    val totalDue: Paise? = null,
    val minDue: Paise? = null,
    val institution: String? = null,
    val confidence: Float = 0f,
    val parserId: String = "none",
)

/** A transaction as the ledger engine sees it. Built from a parsed message, an import row or a manual entry. */
data class LedgerTxn(
    val id: Long,
    val key: String,                // stable across re-parse (raw hash / import row hash)
    val source: Source,
    val sender: String,             // normalised header or "import:<bank>" etc.
    val institution: String?,
    val accountKey: String?,        // "<institution>:<last4>" or "cash" / "upilite"
    val accountType: AccountType,
    val direction: Direction,
    val amount: Paise,
    val at: Long,                   // epoch millis
    val dateOnly: Boolean = false,  // imports often only have a date
    val channel: Channel = Channel.OTHER,
    val counterpartyRaw: String? = null,
    val refNo: String? = null,
    val msgType: MsgType = MsgType.UNKNOWN,
    val balanceAfter: Paise? = null,
    val body: String = "",
    val confidence: Float = 1f,
    val importBatch: Long? = null,
)

/** User overrides that survive re-parsing (keyed by LedgerTxn.key). */
data class TxnOverride(
    val key: String,
    val category: String? = null,
    val flow: FlowType? = null,
    val merchant: String? = null,
    val excluded: Boolean? = null,
    val tags: List<String> = emptyList(),
    val note: String? = null,
)

data class OwnIdentity(
    val vpas: Set<String> = emptySet(),
    val names: Set<String> = emptySet(),
    val accountKeys: Set<String> = emptySet(),
)

/** Output of the ledger engine for one transaction. */
data class DerivedTxn(
    val id: Long,
    val flow: FlowType,
    val status: TxnStatus,
    val merchant: String?,
    val person: String?,
    val category: String,
    val categorySource: String,      // user / rule:<id> / dictionary / learned / default
    val linkType: LinkType? = null,
    val linkedTo: Long? = null,
    val tags: List<String> = emptyList(),
    val countsAsSpend: Boolean,
)
