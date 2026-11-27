package com.deep.expense.core.parser

import com.deep.expense.core.model.AccountType
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.ParsedMessage
import com.deep.expense.core.model.SenderId

/** Orchestrates classify -> template -> generic fallback. Pure and deterministic (B1-B5, B8). */
object SmsParser {
    const val VERSION = 5
    const val REVIEW_THRESHOLD = 0.6f

    private val bodyInstitutions = listOf(
        "hdfc bank" to "HDFC Bank", "icici bank" to "ICICI Bank", "axis bank" to "Axis Bank", "kotak" to "Kotak Bank",
        "sbi card" to "SBI Card", "sbi credit card" to "SBI Card", "state bank" to "SBI", "sbi" to "SBI",
        "idfc first" to "IDFC First", "indusind" to "IndusInd Bank", "yes bank" to "Yes Bank", "bank of baroda" to "Bank of Baroda",
        "bobcard" to "BOBCARD", "federal bank" to "Federal Bank", "au small finance" to "AU Bank", "rbl bank" to "RBL Bank",
        "american express" to "American Express", "amex" to "American Express", "onecard" to "OneCard",
        "edge csb" to "Jupiter Edge (CSB)", "jupiter" to "Jupiter", "payzapp" to "PayZapp", "rbl" to "RBL Bank", "indusind credit card" to "IndusInd Bank",
    )

    fun parse(senderRaw: String, body: String, receivedAt: Long): ParsedMessage {
        val sender = Senders.normalise(senderRaw)
        val lower = body.lowercase()
        val type = Classifier.classify(sender, body)
        val bodyInst = bodyInstitutions.firstOrNull { it.first in lower }?.second
        val senderInst = Senders.institutionFor(sender)
        val institution = if (type == MsgType.CARD_STATEMENT && bodyInst != null && senderInst != bodyInst && senderInst in setOf("PayZapp", "CRED", "Amazon Pay", "PhonePe", "Google Pay", "Paytm")) bodyInst
            else senderInst ?: bodyInst
        if (type == MsgType.OTP || type == MsgType.PROMO || type == MsgType.INFO) return ParsedMessage(type, institution = institution, confidence = 1f, parserId = "classifier.v$VERSION")
        if (type == MsgType.UNKNOWN) return ParsedMessage(type, institution = institution, confidence = 0f, parserId = "none")

        val wantDir = when (type) {
            MsgType.DEBIT, MsgType.UPI_LITE_LOAD, MsgType.UPI_LITE_SUMMARY -> Direction.DEBIT
            MsgType.CREDIT, MsgType.REFUND, MsgType.REVERSAL, MsgType.CARD_PAYMENT_RECEIVED -> Direction.CREDIT
            MsgType.MANDATE_PREDEBIT -> Direction.DEBIT
            else -> null
        }

        var parserId = "generic.v$VERSION"
        var confidence: Float
        var amount: Long? = null
        var acct: String? = null
        var cp: String? = null
        var ref: String? = null
        var cardSpend = false

        val tpl = if (wantDir != null) Templates.all.firstOrNull { t ->
            t.direction == wantDir && (t.institution == null || t.institution == institution) && t.regex.containsMatchIn(body)
        } else null
        if (tpl != null) {
            val m = tpl.regex.find(body)!!
            amount = m.groups["amt"]?.value?.let { Extract.toPaise(it) }
            acct = runCatching { m.groups["acct"]?.value?.takeLast(4) }.getOrNull()
            cp = runCatching { m.groups["cp"]?.value?.trim()?.trimEnd('.', ',') }.getOrNull()
            ref = runCatching { m.groups["ref"]?.value }.getOrNull()
            cardSpend = tpl.cardSpend
            parserId = tpl.id
        }
        if (amount == null) amount = if (type == MsgType.CARD_STATEMENT || type == MsgType.PAYMENT_DUE_REMINDER) Extract.totalDue(body) ?: Extract.amount(body) else Extract.amount(body)
        if (acct == null) acct = Extract.accountLast4(body)
        if (cp == null && type != MsgType.CARD_STATEMENT && type != MsgType.PAYMENT_DUE_REMINDER) cp = Extract.counterparty(body)
        if (ref == null) ref = Extract.refNo(body)
        val dateFromBody = Extract.date(body, receivedAt)
        val bal = Extract.balance(body)
        val limit = Extract.availableLimit(body)

        val channel = Extract.channel(lower)
        val isCreditCard = when {
            type == MsgType.CARD_STATEMENT || type == MsgType.CARD_PAYMENT_RECEIVED || type == MsgType.EMI_CONVERSION -> true
            institution in Senders.cardOnlyIssuers -> true
            "credit card" in lower -> true
            "debit card" in lower -> false
            (cardSpend || channel == Channel.CARD || channel == Channel.ECOM || channel == Channel.POS) && limit != null -> true
            cardSpend && bal == null -> true
            else -> false
        }
        val kind = when {
            type == MsgType.UPI_LITE_SUMMARY -> AccountType.UPI_LITE
            isCreditCard -> AccountType.CREDIT_CARD
            channel == Channel.WALLET -> AccountType.WALLET
            else -> AccountType.SAVINGS
        }

        confidence = if (tpl != null) 0.95f else {
            var c = 0.5f
            if (acct != null) c += 0.12f
            if (cp != null) c += 0.12f
            if (dateFromBody != null) c += 0.08f
            if (ref != null) c += 0.05f
            if (institution != null) c += 0.1f
            minOf(c, 0.85f)
        }
        if (amount == null && type.isMoneyMovement) confidence = 0.2f

        return ParsedMessage(
            type = type,
            amount = amount,
            direction = wantDir,
            accountHint = acct,
            accountKind = kind,
            channel = if (type == MsgType.UPI_LITE_LOAD || type == MsgType.UPI_LITE_SUMMARY) Channel.UPI_LITE else channel,
            counterpartyRaw = cp,
            refNo = ref,
            txnAt = dateFromBody,
            balanceAfter = bal,
            availableLimit = limit,
            dueDate = if (type == MsgType.CARD_STATEMENT || type == MsgType.PAYMENT_DUE_REMINDER || type == MsgType.MANDATE_PREDEBIT) dueDate(body, receivedAt) else null,
            totalDue = if (type == MsgType.CARD_STATEMENT || type == MsgType.PAYMENT_DUE_REMINDER) Extract.totalDue(body) else null,
            minDue = if (type == MsgType.CARD_STATEMENT || type == MsgType.PAYMENT_DUE_REMINDER) Extract.minDue(body) else null,
            institution = institution,
            confidence = confidence,
            parserId = parserId,
        )
    }

    /** Due/debit date: prefer a date after words like "due"/"on"/"by"; may be in the future. */
    private fun dueDate(body: String, receivedAt: Long): Long? {
        val idx = Regex("(?i)(due (date|on|by)|payable by|will be debited on|on or before|scheduled (for|on)|debit date|due:)").find(body)?.range?.last
        val tail = if (idx != null) body.substring(idx) else body
        return Extract.date(tail, receivedAt, 60) ?: Extract.date(body, receivedAt, 60)
    }

    fun needsReview(p: ParsedMessage) = p.type.isMoneyMovement && (p.amount == null || p.confidence < REVIEW_THRESHOLD)

    fun senderOf(raw: String): SenderId = Senders.normalise(raw)
}
