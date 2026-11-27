package com.deep.expense.core.parser

import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.SenderId

/** B2 + B3: message-type classification. The failed/declined guard runs before any debit rule. */
object Classifier {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** Not a money movement on your account: trades, depository moves, balances reported by brokers, data usage, applications, collect requests. */
    private val info = r("(stock broker|traded value|securities balance|fund balance|order to (buy|sell)|has been (completely |partially )?traded|\\bcdsl\\b|\\bnsdl\\b|contract note|payable to you|receivable from you|derivative margin|margin (shortfall|obligation)|\\bdemat\\b|data balance|gb data|of your [0-9.]+ ?gb|recharge plans|thank you for applying|welcome to|txn limit|transaction limit|cooling period|has requested money|collect request|refund (of rs\\.? ?[0-9,.]+ )?(is |has been )?initiated|initiated a refund|passbook balance|contribution of)")
    private val otp = r("\\b(otp|one[- ]time password|verification code|security code|auth(?:entication)? code|\\bcode is\\b)")
    private val movedPast = r("\\b(debited|credited|spent|withdrawn|deducted|sent|received|paid|transferred|deposited|reversed|refunded)\\b")
    private val promo = r("\\b(congrats|you can increase|increase the limit|offer|apply now|pre-?approved|eligible for|upgrade|limited period|hurry|congratulations|you have won|click here|t&c|lowest|exclusive|reward points? (worth|expir)|get up to|avail now|loan of up ?to|instant loan|special rate)\\b")
    private val failed = r("\\b(failed|declined|unsuccessful|could not be (processed|completed)|not been processed|was not (successful|processed)|rejected|insufficient (balance|funds)|txn (has )?failed|transaction failed|incorrect pin|blocked due)\\b")
    private val reversal = r("\\b(reversed|reversal|has been reverted|re-credited|recredited)\\b")
    private val refund = r("\\b(refund|refunded|chargeback)\\b")
    private val mandate = r("\\b(mandate|e-mandate|emandate|autopay|auto pay|auto-debit|autodebit|standing instruction|\\bsi\\b|nach|recurring)\\b")
    private val future = r("\\b(will be (debited|charged|deducted|processed)|is scheduled|scheduled (for|on)|due for debit|upcoming|pre-?debit|to be debited|shall be debited|will be presented)\\b")
    private val registered = r("\\b(registered|created|set ?up|activated|successfully (set|created|registered)|has been approved)\\b")
    private val revoked = r("\\b(revoked|cancelled|canceled|paused|deactivated|deleted|stopped)\\b")
    private val statement = r("\\b(statement)\\b")
    private val due = r("\\b(total (amt\\.?|amount)? ?due|min(imum)?\\.? (amt\\.?|amount)? ?due|total outstanding|amt\\.? due|amount due)\\b")
    private val dueReminder = r("\\b(payment (is )?due|due (on|by|date)|pay (your|the) (bill|dues))\\b")
    private val cardPayment = r("(payment|pymt|amount) of (rs\\.?|inr|₹)\\s*[0-9,.]+ (has been |was )?(received|credited|realised|realized)|received (your |a )?payment|payment received|towards your .{0,30}card|credited to your (credit )?card|towards your (sbi )?(credit )?card( account)?|thank(s| you) for (your |the )?payment")
    private val lite = r("\\bupi ?lite\\b")
    private val liteLoad = r("\\b(added|loaded|load|top ?-?up|topped up)\\b")
    private val emiConv = r("(converted (in)?to (an )?emi|emi conversion|emi (has been|is) (booked|created)|emi request)")
    private val debitWords = r("w/d|recd in dr\\.? ?clg|\\bpayment for .{2,160}? (is )?successful|\\b(debited|spent|withdrawn|sent|paid|purchase|transferred|deducted|used (at|for|on)|charged|debit of|dr\\.? (of|for)|txn of|transaction of|payment of|withdrawal)\\b|\\bdr\\.?\\s+(from|to)\\b")
    private val creditWords = r("\\b(credited|received|deposited|added to|cr\\.? (of|for)|credit of)\\b|\\bcr\\.?\\s+(to|in)\\b")
    private val balanceOnly = r("\\b(avl\\.? bal|available bal(ance)?|a/c bal|balance (in|of|is))\\b")

    fun classify(sender: SenderId, body: String): MsgType {
        val b = body
        if (otp.containsMatchIn(b) && Regex("\\b\\d{4,8}\\b").containsMatchIn(b) && !movedPast.containsMatchIn(b)) return MsgType.OTP
        if (Senders.isInfoSender(sender) || info.containsMatchIn(b)) return MsgType.INFO
        if (sender.isPromotional && !movedPast.containsMatchIn(b)) return MsgType.PROMO
        if (promo.containsMatchIn(b) && !movedPast.containsMatchIn(b)) return MsgType.PROMO

        if (mandate.containsMatchIn(b) && future.containsMatchIn(b)) return MsgType.MANDATE_PREDEBIT
        if (future.containsMatchIn(b) && Extract.hasAmount(b) && !movedPast.containsMatchIn(future.replace(b, " "))) return MsgType.MANDATE_PREDEBIT
        if (mandate.containsMatchIn(b) && revoked.containsMatchIn(b)) return MsgType.MANDATE_REVOKED
        if (mandate.containsMatchIn(b) && registered.containsMatchIn(b) && !Regex("(?i)\\b(debited|deducted)\\b").containsMatchIn(b)) return MsgType.MANDATE_REGISTERED

        if (failed.containsMatchIn(b)) return MsgType.FAILED
        if (emiConv.containsMatchIn(b)) return MsgType.EMI_CONVERSION
        if (statement.containsMatchIn(b) && due.containsMatchIn(b)) return MsgType.CARD_STATEMENT
        if (cardPayment.containsMatchIn(b) && !Regex("(?i)savings|current a/c|\\bsb a/c").containsMatchIn(b)) return MsgType.CARD_PAYMENT_RECEIVED
        if (lite.containsMatchIn(b)) {
            return if (liteLoad.containsMatchIn(b) && !Regex("(?i)\\b(spent|paid to|payments? made)\\b").containsMatchIn(b)) MsgType.UPI_LITE_LOAD
            else MsgType.UPI_LITE_SUMMARY
        }
        if (reversal.containsMatchIn(b)) return MsgType.REVERSAL
        if (refund.containsMatchIn(b) && creditWords.containsMatchIn(b)) return MsgType.REFUND
        if (due.containsMatchIn(b) || (dueReminder.containsMatchIn(b) && !movedPast.containsMatchIn(b))) return MsgType.PAYMENT_DUE_REMINDER

        val d = debitWords.find(b)?.range?.first
        val c = creditWords.find(b)?.range?.first
        if (d != null || c != null) {
            if (!Extract.hasAmount(b)) return MsgType.UNKNOWN
            return when {
                d != null && c == null -> MsgType.DEBIT
                c != null && d == null -> MsgType.CREDIT
                else -> if (d!! <= c!!) MsgType.DEBIT else MsgType.CREDIT
            }
        }
        if (balanceOnly.containsMatchIn(b) && Extract.hasAmount(b)) return MsgType.BALANCE
        return MsgType.UNKNOWN
    }

    /** Coverage metric: does this look like a money message at all (so it should have been parsed)? */
    fun looksFinancial(sender: SenderId, body: String): Boolean {
        if (!Senders.isBusiness(sender) || sender.isPromotional) return false
        if (!Extract.hasAmount(body)) return false
        val t = classify(sender, body)
        return t != MsgType.OTP && t != MsgType.PROMO && t != MsgType.INFO
    }
}
