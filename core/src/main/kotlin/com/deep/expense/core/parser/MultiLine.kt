package com.deep.expense.core.parser

import com.deep.expense.core.model.Direction

/**
 * Line-oriented alert layouts (e.g. Axis 2025+):
 *   Debit INR 236.00 / Axis Bank A/c XX1234 / 06-10-26 09:57:17 / NBSM/123/FINVASIA SE / footer
 *   Spent / Card no. XX1234 / INR 122 / 02-10-21 / Bundl techn / Avl Lmt INR 99,999 / footer
 */
object MultiLine {
    data class Hit(val id: String, val direction: Direction, val amount: Long, val last4: String?, val counterparty: String?, val card: Boolean)

    private val head = Regex("(?i)^(debit|credit|spent|received|sent|paid|txn)\\b\\s*(?:(?:inr|rs\\.?|₹)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?))?$")
    private val amountLine = Regex("(?i)^(?:inr|rs\\.?|₹)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)$")
    private val acctLine = Regex("(?i)(a/c|card no\\.?|card|account)\\s*[x*]*\\s*([0-9]{3,6})")
    private val dateLine = Regex("^\\d{1,2}[-/.][0-9A-Za-z]{1,3}[-/.]\\d{2,4}([ ,T]+\\d{1,2}:\\d{2}(:\\d{2})?)?$")
    private val footer = Regex("(?i)(whatsapp|not you|sms block|call |query\\?|avl|avail|bal\\b|limit|lmt|http|-axis bank|if not)")

    fun match(lines: List<String>): Hit? {
        if (lines.size < 3) return null
        val h = head.matchEntire(lines[0]) ?: return null
        val verb = h.groupValues[1].lowercase()
        val dir = if (verb == "credit" || verb == "received") Direction.CREDIT else Direction.DEBIT
        var amount = h.groupValues[2].takeIf { it.isNotEmpty() }?.let { Extract.toPaise(it) }
        var last4: String? = null
        var cp: String? = null
        var card = verb == "spent"
        for (l in lines.drop(1).take(6)) {
            if (amount == null) amountLine.matchEntire(l)?.let { amount = Extract.toPaise(it.groupValues[1]); return@let }
            if (amountLine.matches(l)) continue
            if (last4 == null) acctLine.find(l)?.let { m -> last4 = m.groupValues[2].takeLast(4); if (m.groupValues[1].lowercase().startsWith("card")) card = true; return@let }
            if (acctLine.containsMatchIn(l) || dateLine.matches(l) || footer.containsMatchIn(l)) continue
            if (Regex("(?i)^(by upi|on \\d{1,2}[-/]\\d{1,2}|ref|upi ref)").containsMatchIn(l)) continue
            if (cp == null) cp = narration(l.replace(Regex("(?i)^(at|to|towards|from)\\s+"), ""))
        }
        val a = amount ?: return null
        return Hit("multiline.${if (card) "card" else "acct"}.v1", dir, a, last4, cp, card)
    }

    /** "NBSM/999999999/FINVASIA SE" -> "FINVASIA SE"; "UPI/P2M/123/BLINKIT" -> "BLINKIT"; plain text kept. */
    fun narration(l: String): String? {
        val parts = l.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        val name = parts.lastOrNull { p -> p.any { it.isLetter() } && !p.all { it.isDigit() } } ?: return null
        return name.takeIf { it.length >= 2 }
    }
}
