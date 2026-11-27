package com.deep.expense.core.ledger

import com.deep.expense.core.model.AccountType
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.LedgerTxn
import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.ParsedMessage
import com.deep.expense.core.model.Source
import com.deep.expense.core.parser.Senders

/** Converts a parsed message into a ledger row, or null when the message is not a money movement. */
object Build {
    fun accountKey(institution: String?, last4: String?, type: AccountType): String? = when (type) {
        AccountType.UPI_LITE -> "upilite"
        AccountType.CASH -> "cash"
        AccountType.WALLET -> "${institution ?: "Wallet"}:wallet"
        else -> if (last4 != null) "${institution ?: "Unknown"}:$last4" else null
    }

    fun fromParsed(id: Long, key: String, source: Source, senderRaw: String, body: String, receivedAt: Long, p: ParsedMessage, importBatch: Long? = null): LedgerTxn? {
        val moneyTypes = setOf(MsgType.DEBIT, MsgType.CREDIT, MsgType.REFUND, MsgType.REVERSAL, MsgType.CARD_PAYMENT_RECEIVED,
            MsgType.UPI_LITE_LOAD, MsgType.UPI_LITE_SUMMARY, MsgType.FAILED)
        if (p.type !in moneyTypes) return null
        val amount = p.amount ?: return null
        if (amount <= 0) return null
        val dir = p.direction ?: if (p.type == MsgType.FAILED) Direction.DEBIT else return null
        val type = p.accountKind ?: AccountType.SAVINGS
        val sender = Senders.normalise(senderRaw)
        return LedgerTxn(
            id = id, key = key, source = source, sender = sender.header, institution = p.institution,
            accountKey = accountKey(p.institution, p.accountHint, type), accountType = type,
            direction = dir, amount = amount, at = p.txnAt ?: receivedAt, channel = p.channel ?: Channel.OTHER,
            counterpartyRaw = p.counterpartyRaw, refNo = p.refNo, msgType = p.type, balanceAfter = p.balanceAfter,
            body = body, confidence = p.confidence, importBatch = importBatch,
        )
    }
}
