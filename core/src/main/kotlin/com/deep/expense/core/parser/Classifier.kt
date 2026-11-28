package com.deep.expense.core.parser

import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.SenderId

/** B2 + B3: message-type classification. The failed/declined guard runs before any debit rule. */
object Classifier {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** Not a money movement on your account: trades, depository moves, balances reported by brokers, data usage, applications, collect requests. */
    private val info = r("(stock broker|traded value|securities balance|fund balance|order to (buy|sell)|has been (completely |partially )?traded|\\bcdsl\\b|\\bnsdl\\b|contract note|payable to you|receivable from you|derivative margin|margin (shortfall|obligation)|\\bdemat\\b|data balance|gb data|of your [0-9.]+ ?gb|recharge plans|thank you for applying|welcome to|txn limit|transaction limit|cooling period|has requested money|collect request|refund (of rs\\.? ?[0-9,.]+ )?(is |has been )?initiated|initiated a refund|passbook balance|contribution of|hold for (rs\\.?|inr)|has been blocked against application|\\basba\\b|neu ?coins|supercoins|reward points (credited|earned)|has requested (rs|inr)|payout (request )?(of|for)|processed to your source account|deposit a/c .{0,30}(is opened|will mature|has matured)|will mature on|(credit|spend) limit .{0,60}(changed|is inr|is rs)|total credit limit|positive pay|plan for .{0,20} expires|expires (in \\d+ days|soon|tomorrow)|lounge access|postpaid account|postpe account|simpl account|bonus is credited|free tickets|cash bonus|avg\\.? ?bal\\.? maintained|fund transfer limit|limit has been (temporarily )?(revised|reduced|modified|enhanced)|rummy account|average balance maintained)")
    /** Ledger rows only come from banks, cards and wallets. Unknown senders must at least talk about an account. */
    private val accountLanguage = r("a/c|acct|account|card (no|ending|xx)|card\\s*[x*]|wallet|upi ref|\\bvpa\\b|avl\\.? ?bal|available balance|updated balance|balance is")
    private val otp = r("\\b(otp|one[- ]time password|verification code|security code|auth(?:entication)? code|\\bcode is\\b)")
    private val movedPast = r("\\b(debited|credited|spent|withdrawn|deducted|sent|received|paid|transferred|deposited|reversed|refunded)\\b")
    private val promo = r("\\b(congrats|reward points\\*? for you|to qualify|guaranteed income|life cover|personali[sz]ed upi (handle|id)|activate new limit|authori[sz]e the transfer|convert outstanding|easy emis?|activate now|welcome gift|rs\\.? ?[0-9,]+ off\\b|flat (rs\\.? ?)?[0-9,]+ off|off (with|on|using)|who says no|zero cost|last day to use|you can convert|confirm your tenure|complete disbursal|increasing the limit|raise the limit|you can increase|avail easyemi|deal now|you will regret|welcome voucher|get your [a-z]+ now|offer of the day|special offer|use (your )?(exclusive )?code|increase the limit|increase (your )?credit limit|missed call|convert (it )?into emis?|access to funds|require consent|tenure selection|gift voucher|welcome bonus|claim now|download now|invest (now|in)|can be credited|offer|apply now|pre[- ]?approved|eligible for|upgrade|limited period|hurry|congratulations|you have won|click here|t&c|lowest|exclusive|reward points? (worth|expir)|get up to|avail now|loan of up ?to|instant loan|special rate)\\b")
    private val strongPromo = r("(can be credited|could be credited|welcome bonus|download now|claim now|& claim|apply now|pre[- ]?approved)")
    private val failed = r("\\b(failed|declined|unsuccessful|could not be (processed|completed)|not been processed|was not (successful|processed)|rejected|insufficient (balance|funds)|txn (has )?failed|transaction failed|incorrect pin|blocked due)\\b")
    private val reversal = r("\\b(reversed|reversal|has been reverted|re-credited|recredited)\\b")
    private val refund = r("\\b(refund|refunded|chargeback)\\b")
    private val mandate = r("\\b(mandate|e-mandate|emandate|autopay|auto pay|auto-debit|autodebit|standing instruction|\\bsi\\b|nach|recurring)\\b")
    private val future = r("\\b(will be (debited|charged|deducted|processed)|is scheduled|scheduled (for|on)|due for debit|upcoming|pre-?debit|to be debited|shall be debited|will be presented)\\b")
    private val registered = r("\\b(registered|created|set ?up|activated|is now active|successfully (set|created|registered)|has been approved)\\b")
    private val revoked = r("\\b(revoked|cancelled|canceled|paused|deactivated|deleted|stopped)\\b")
    private val statement = r("\\b(statement)\\b")
    private val due = r("\\b(total (amt\\.?|amount)? ?due|min(imum)?\\.? (amt\\.?|amount)? ?due|total outstanding|amt\\.? due|amount due)\\b")
    private val dueReminder = r("\\b(payment (is )?due|due (on|by|date)|pay (your|the) (bill|dues)|(is|are|was|falls?) due|due (tomorrow|today|in \\d+ days?|soon)|overdue|pay now (on|via|using|at)|last date (to|for) pay|kindly pay|please pay|pay (it )?before|bill (of|for) (rs|inr|₹).{0,25}\\bdue)\\b")
    private val ifPaid = r("(ignore|disregard)( this)?( message| sms)? if (already )?paid|if (you have )?already paid|if paid,? (please )?ignore")
    private val cardPayment = r("(payment|pymt|amount) of (rs\\.?|inr|₹)\\s*[0-9,.]+ (has been |was )?(received|credited|realised|realized)|received (your |a )?payment|payment received|towards your .{0,30}card|credited to your (credit )?card|towards your (sbi )?(credit )?card( account)?|thank(s| you) for (your |the )?payment")
    private val lite = r("\\bupi ?lite\\b")
    private val liteLoad = r("\\b(added|loaded|load|top ?-?up|topped up)\\b")
    private val emiConv = r("(converted (in)?to (an )?emi|emi conversion|emi (has been|is) (booked|created)|emi request)")
    private val debitWords = r("^\\s*debit\\b|^\\s*dr\\.?\\s+(rs|inr|₹)|^\\s*txn (rs|inr)|^\\s*spent\\b|autopay .{0,25}success|\\btxn amt|w/d|tx#\\S* for (rs|inr)|recd in dr\\.? ?clg|\\bpayment for .{2,160}? (is )?successful|\\b(debited|spent|withdrawn|sent|paid|purchase|transferred|deducted|used (at|for|on)|charged|debit of|dr\\.? (of|for)|txn of|transaction of|payment of|withdrawal)\\b|\\bdr\\.?\\s+(from|to)\\b")
    private val creditWords = r("^\\s*credit (inr|rs)|^\\s*cr\\.?\\s+(rs|inr|₹)|\\b(credited|received|deposited|added to|cr\\.? (of|for)|credit of)\\b|\\bcr\\.?\\s+(to|in)\\b")
    private val balanceOnly = r("\\b(avl\\.? bal|available bal(ance)?|a/c bal|balance (in|of|is))\\b")

    private val bankNames = r("\\b(hdfc|icici|axis|kotak|sbi|state bank|yes bank|indusind|idfc|federal|rbl|au bank|bank of baroda|canara|union bank|pnb|jupiter|paytm|amazon pay|phonepe|airtel payments)\\b")
    private fun knownInBody(b: String) = bankNames.containsMatchIn(b) && Regex("(?i)\\b(debited|credited|spent|card|a/c)\\b").containsMatchIn(b)

    fun classify(sender: SenderId, body: String): MsgType {
        val b = SmsParser.flatten(body)
        if (otp.containsMatchIn(b) && Regex("\\b\\d{4,8}\\b").containsMatchIn(b) && !movedPast.containsMatchIn(b)) return MsgType.OTP
        if (Senders.isInfoSender(sender) || info.containsMatchIn(b)) return MsgType.INFO
        if (Senders.isBusiness(sender) && Senders.institutionFor(sender) == null && !accountLanguage.containsMatchIn(b) && !knownInBody(b)) return MsgType.INFO
        if (sender.isPromotional && !movedPast.containsMatchIn(b)) return MsgType.PROMO
        if (promo.containsMatchIn(b) && (!movedPast.containsMatchIn(b) || strongPromo.containsMatchIn(b))) return MsgType.PROMO

        if (mandate.containsMatchIn(b) && future.containsMatchIn(b)) return MsgType.MANDATE_PREDEBIT
        if (future.containsMatchIn(b) && Extract.hasAmount(b) && !movedPast.containsMatchIn(future.replace(b, " "))) return MsgType.MANDATE_PREDEBIT
        if (mandate.containsMatchIn(b) && revoked.containsMatchIn(b)) return MsgType.MANDATE_REVOKED
        if (Regex("(?i)autopay .{0,25}success|txn amt").containsMatchIn(b) && Extract.hasAmount(b)) return MsgType.DEBIT
        if (mandate.containsMatchIn(b) && registered.containsMatchIn(b) && !Regex("(?i)\\b(debited|deducted)\\b").containsMatchIn(b)) return MsgType.MANDATE_REGISTERED

        if (failed.containsMatchIn(b)) return MsgType.FAILED
        if (emiConv.containsMatchIn(b)) return MsgType.EMI_CONVERSION
        if (statement.containsMatchIn(b) && due.containsMatchIn(b)) return MsgType.CARD_STATEMENT
        if (Regex("(?i)card.{0,40}\\bbill\\b.{0,40}(has been |is )?generated|statement (has been |is )?generated|bill of .{2,40} for (rs|inr).{0,20}generated|statement for .{0,20} is ready").containsMatchIn(b) && Extract.hasAmount(b)) return MsgType.CARD_STATEMENT
        if (cardPayment.containsMatchIn(b) && !Regex("(?i)savings|current a/c|\\bsb a/c").containsMatchIn(b)) return MsgType.CARD_PAYMENT_RECEIVED
        if (lite.containsMatchIn(b)) {
            return if (liteLoad.containsMatchIn(b) && !Regex("(?i)\\b(spent|paid to|payments? made)\\b").containsMatchIn(b)) MsgType.UPI_LITE_LOAD
            else MsgType.UPI_LITE_SUMMARY
        }
        if (reversal.containsMatchIn(b)) return MsgType.REVERSAL
        if (refund.containsMatchIn(b) && (creditWords.containsMatchIn(b) || Regex("(?i)adjusted against|reversed to|refunded to|refunded by").containsMatchIn(b))) return MsgType.REFUND
        if (due.containsMatchIn(b) || (dueReminder.containsMatchIn(b) && !movedPast.containsMatchIn(b.replace(ifPaid, " ")))) return MsgType.PAYMENT_DUE_REMINDER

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
    fun looksFinancial(sender: SenderId, raw: String): Boolean {
        val body = SmsParser.flatten(raw)
        if (!Senders.isBusiness(sender) || sender.isPromotional) return false
        if (!Extract.hasAmount(body)) return false
        val t = classify(sender, body)
        return t != MsgType.OTP && t != MsgType.PROMO && t != MsgType.INFO
    }
}
