package com.deep.expense.core.parser

import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Paise
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** B5: amount, date, account, VPA, reference and balance extraction for Indian SMS formats. */
object Extract {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private const val NUM = "([0-9][0-9,]*(?:\\.[0-9]{1,2})?)"

    val currencyAmount = Regex("(?i)(?:rs\\.?|inr|₹|mrp)\\s*:?\\s*$NUM")
    private val verbAmount = Regex("(?i)(?:debited|credited|deducted|withdrawn|charged|paid|spent|received)\\s+(?:by|for|with|of)?\\s*(?:rs\\.?|inr|₹)?\\s*$NUM")
    private val amountCurrencyAfter = Regex("(?i)$NUM\\s*(?:rs|inr)\\b")

    /** Parse "1,23,456.78" into paise. Returns null for junk. */
    fun toPaise(s: String): Paise? {
        val clean = s.replace(",", "").trim().trimEnd('.')
        if (clean.isEmpty() || clean.count { it == '.' } > 1) return null
        val parts = clean.split('.')
        val rupees = parts[0].toLongOrNull() ?: return null
        val frac = if (parts.size > 1) parts[1].padEnd(2, '0').take(2).toLongOrNull() ?: 0 else 0
        if (rupees > 10_000_000_000L) return null
        return rupees * 100 + frac
    }

    /**
     * First transaction amount in the message. Balance/limit amounts are skipped:
     * an amount immediately preceded by "bal"/"lmt"/"limit" words is not the transaction amount.
     */
    fun amount(body: String): Paise? {
        for (m in currencyAmount.findAll(body)) {
            val before = body.substring(maxOf(0, m.range.first - 22), m.range.first).lowercase()
            if (Regex("(bal|balance|lmt|limit|due|outstanding)[\\s.:]*(is)?[\\s.:]*$").containsMatchIn(before)) continue
            return toPaise(m.groupValues[1])
        }
        verbAmount.find(body)?.let { return toPaise(it.groupValues[1]) }
        amountCurrencyAfter.find(body)?.let { return toPaise(it.groupValues[1]) }
        return null
    }

    fun allAmounts(body: String): List<Paise> = currencyAmount.findAll(body).mapNotNull { toPaise(it.groupValues[1]) }.toList()

    fun hasAmount(body: String): Boolean = currencyAmount.containsMatchIn(body) || verbAmount.containsMatchIn(body)

    private val labelled = { labels: String -> Regex("(?i)(?:$labels)[\\s.:-]*(?:is|of)?[\\s.:-]*(?:rs\\.?|inr|₹)?\\s*(-?)$NUM") }
    private val balanceRe = labelled("avl\\.?\\s*bal(?:ance)?|avail(?:able)?\\.?\\s*bal(?:ance)?|a/c\\s*bal(?:ance)?|balance\\s*(?:is|:)|bal\\s*:|clr\\s*bal|net\\s*avbl\\s*bal")
    private val limitRe = labelled("avl\\.?\\s*(?:lmt|limit)|avail(?:able)?\\.?\\s*(?:credit\\s*)?(?:lmt|limit)|available\\s*credit\\s*limit")
    private val totalDueRe = labelled("total\\s*(?:amt\\.?|amount)?\\s*due|total\\s*outstanding|tad|amt\\.?\\s*due|amount\\s*due")
    private val minDueRe = labelled("min(?:imum)?\\.?\\s*(?:amt\\.?|amount)?\\s*due|mad")

    private fun signed(m: MatchResult?): Paise? = m?.let { r ->
        toPaise(r.groupValues[2])?.let { if (r.groupValues[1] == "-") -it else it }
    }

    fun balance(body: String): Paise? = signed(balanceRe.find(body))
    fun availableLimit(body: String): Paise? = signed(limitRe.find(body))
    fun totalDue(body: String): Paise? = signed(totalDueRe.find(body))
    fun minDue(body: String): Paise? = signed(minDueRe.find(body))

    private val acctRe = listOf(
        Regex("(?i)\\bcc\\s*[x*]*([0-9]{4})\\b"),
        Regex("(?i)(?:a/c|acct|account|ac|a\\.c\\.?)\\s*(?:no\\.?|number|num)?\\s*(?:ending\\s*(?:with|in)?)?\\s*[:.\\-]?\\s*[x*#.]*\\s*([0-9]{3,6})\\b"),
        Regex("(?i)card\\s*(?:no\\.?|number)?\\s*(?:ending\\s*(?:with|in)?)?\\s*[:.\\-]?\\s*[x*#.]*\\s*([0-9]{4,5})\\b"),
        Regex("(?i)(?:ending|ending with|ending in)\\s*[x*]*([0-9]{4})\\b"),
        Regex("(?i)\\b[x*]{2,}[-\\s]?([0-9]{3,6})\\b"),
    )

    fun accountLast4(body: String): String? {
        for (r in acctRe) r.find(body)?.let { return it.groupValues[1].takeLast(4) }
        return null
    }

    val vpaRe = Regex("([a-zA-Z0-9][a-zA-Z0-9.\\-_]{1,255}@[a-zA-Z][a-zA-Z0-9]{1,63})")
    fun vpas(body: String): List<String> = vpaRe.findAll(body).map { it.value.lowercase() }
        .filterNot { it.contains("@gmail") || it.contains("@yahoo") || it.contains("@outlook") }.toList()

    private val refRes = listOf(
        Regex("(?i)(?:upi\\s*ref(?:erence)?\\s*(?:no|number|id)?|upi\\s*txn\\s*id|rrn|utr(?:\\s*no)?|imps\\s*ref(?:\\s*no)?|ref(?:erence)?\\s*(?:no|number|id)?|txn\\s*(?:id|no))[\\s.:#-]*([A-Za-z0-9]{6,22})"),
        Regex("(?i)upi[:/\\s]+(?:p2[ampx]/)?([0-9]{12})\\b"),
        Regex("(?i)\\b(?:upi|imps|neft)/(?:p2[ampx]/|cr/|dr/)?([0-9]{9,16})"),
    )

    fun refNo(body: String): String? {
        for (r in refRes) r.find(body)?.let { m ->
            val v = m.groupValues[1]
            if (v.any { it.isDigit() } && v.lowercase() !in setOf("number", "rupees")) return v
        }
        return null
    }

    // --- Dates -------------------------------------------------------------------------------
    private val months = mapOf("jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12)
    private val timeRe = "(?:[\\s,:T-]*(?:at\\s*)?([0-9]{1,2}):([0-9]{2})(?::([0-9]{2}))?\\s*([ap]\\.?m\\.?)?)?"
    private val dateRes: List<Pair<Regex, String>> = listOf(
        Regex("(?i)\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})$timeRe") to "ymd",
        Regex("(?i)\\b(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})\\b$timeRe") to "dmy",
        Regex("(?i)\\b(\\d{1,2})[-\\s]?(jan|feb|mar|apr|may|jun|jul|aug|sept|sep|oct|nov|dec)[a-z]*[-,\\s]?(\\d{4}|\\d{2})\\b$timeRe") to "dMy",
    )

    /** Returns epoch millis (IST) from the body, or null. Sanity-checked against receivedAt. */
    fun date(body: String, receivedAt: Long, maxFutureDays: Int = 2): Long? {
        for ((re, kind) in dateRes) {
            for (m in re.findAll(body)) {
                val g = m.groupValues
                val (y, mo, d) = when (kind) {
                    "ymd" -> Triple(g[1].toInt(), g[2].toInt(), g[3].toInt())
                    "dmy" -> if (g[2].toInt() > 12 && g[1].toInt() <= 12) Triple(year(g[3]), g[1].toInt(), g[2].toInt()) else Triple(year(g[3]), g[2].toInt(), g[1].toInt())
                    else -> Triple(year(g[3]), months[g[2].lowercase().take(4).let { if (it == "sept") it else it.take(3) }] ?: continue, g[1].toInt())
                }
                if (mo !in 1..12 || d !in 1..31) continue
                val ld = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: continue
                var hh = g.getOrNull(4)?.toIntOrNull()
                val mm = g.getOrNull(5)?.toIntOrNull()
                val ss = g.getOrNull(6)?.toIntOrNull() ?: 0
                val ampm = g.getOrNull(7)?.lowercase()?.replace(".", "")
                if (hh != null && ampm == "pm" && hh < 12) hh += 12
                if (hh != null && ampm == "am" && hh == 12) hh = 0
                val lt = if (hh != null && mm != null && hh in 0..23 && mm in 0..59) LocalTime.of(hh, mm, ss.coerceIn(0, 59)) else null
                val receivedLocal = java.time.Instant.ofEpochMilli(receivedAt).atZone(IST).toLocalDateTime()
                val dt = if (lt != null) LocalDateTime.of(ld, lt)
                    else if (ld == receivedLocal.toLocalDate()) receivedLocal else LocalDateTime.of(ld, LocalTime.NOON)
                val ms = dt.atZone(IST).toInstant().toEpochMilli()
                if (ms > receivedAt + maxFutureDays * 86_400_000L || ms < receivedAt - 400L * 86_400_000) continue
                return ms
            }
        }
        return null
    }

    private fun year(s: String): Int = if (s.length == 2) 2000 + s.toInt() else s.toInt()

    // --- Counterparty ------------------------------------------------------------------------
    private val stop = "(?=\\s+on\\s|\\s+(?:has|have|is|was|will)\\s|\\s+dt\\b|\\s+ref|\\s+upi|\\s+avl|\\s+avail|\\s+info|\\s+txn|\\s+not\\s+you|\\s+if\\s|\\s+call|\\s+bal|\\s+using|\\s+via|\\s+from\\s|\\s+\\(|[.;,]\\s|[.;]$|\\s+-|\\s+\\d{1,2}[-/]|$)"
    private val cpRes = listOf(
        Regex("(?i)\\bfor\\s+([A-Za-z0-9][A-Za-z0-9 .&'*-]{1,40}?)\\s+txn amt"),
        Regex("(?i)\\bpayment (?:for|to)\\s+(.+?)(?=\\s+with\\s+reference|\\s+initiated|\\s+ref\\b)"),
        Regex("(?i)\\brefunded by\\s+(.+?)\\s{2,}"),
        Regex("(?i)\\brefunded by\\s+(.+?)\\s+on\\s"),
        Regex("(?i)\\bfvg\\s+(.+?)\\s+for\\s+(?:rs|inr)"),
        Regex("(?i)\\bw/d@\\s*([A-Za-z]+)"),
        Regex("(?i)\\bupi/(?:p2[ampx]|dr|cr)/[0-9]+/([^/\\n]{2,40})"),
        Regex("(?i)\\b(?:imps|neft|rtgs)/(?:dr|cr|p2a)?/?[A-Za-z0-9]*/([A-Za-z][^/\\n]{1,40})"),
        Regex("(?i)\\binfo[:\\s-]+(?:upi[/-])?([A-Za-z][^.\\n]{1,40}?)$stop"),
        Regex("(?i)\\b(?:to|trf to|transfer to|paid to|sent to|towards)\\s+(?:vpa\\s+)?([A-Za-z0-9@._\\- &']{2,60}?)$stop"),
        Regex("(?i)\\b(?:at|@)\\s+([A-Za-z0-9][A-Za-z0-9._\\- &'*]{1,60}?)$stop"),
        Regex("(?i)\\b(?:from|by|transfer from|received from|frm)\\s+(?:vpa\\s+)?([A-Za-z0-9@._\\- &']{2,60}?)$stop"),
        Regex("(?i);\\s*([A-Za-z][A-Za-z .&']{2,40}?)\\s+credited"),
    )
    private val cpJunk = setOf("your", "you", "a/c", "ac", "account", "the", "card", "your a/c", "bank", "self", "rs", "inr", "beneficiary", "merchant")

    fun counterparty(body: String): String? {
        for (r in cpRes) {
            for (m in r.findAll(body)) {
                val v = m.groupValues[1].trim().trim('-', '.', ',', ':', '*').replace(Regex("\\s{2,}"), " ")
                val lower = v.lowercase()
                if (v.length < 2 || lower in cpJunk) continue
                if (lower.startsWith("your ") || lower.startsWith("a/c") || lower.startsWith("ac ") || lower.startsWith("acct")) continue
                if (Regex("^[x*]*\\d+$").matches(lower) || lower.startsWith("rs") && lower.drop(2).trim().firstOrNull()?.isDigit() == true) continue
                if (Regex("(?i)^(\\d{1,2}[-/]|on\\b)").containsMatchIn(v)) continue
                return v
            }
        }
        return vpas(body).firstOrNull()
    }

    fun channel(lower: String): Channel = when {
        "upi lite" in lower || "upilite" in lower -> Channel.UPI_LITE
        Regex("\\b(atm|cash withdrawal|withdrawn at|cash wdl)\\b|w/d@|atm\\b").containsMatchIn(lower) -> Channel.ATM
        Regex("\\b(nach|ecs|ach)\\b").containsMatchIn(lower) -> Channel.NACH
        Regex("\\b(autopay|auto pay|e-mandate|emandate|standing instruction|recurring)\\b").containsMatchIn(lower) -> Channel.AUTOPAY
        Regex("\\b(upi|vpa)\\b").containsMatchIn(lower) || vpaRe.containsMatchIn(lower) -> Channel.UPI
        "imps" in lower -> Channel.IMPS
        "neft" in lower -> Channel.NEFT
        "rtgs" in lower -> Channel.RTGS
        Regex("\\b(pos|swipe|tap)\\b").containsMatchIn(lower) -> Channel.POS
        Regex("\\b(chq|cheque|clg|clearing)\\b").containsMatchIn(lower) -> Channel.CHEQUE
        Regex("\\b(net ?banking|internet banking|\\bib\\b)").containsMatchIn(lower) -> Channel.NETBANKING
        Regex("\\b(wallet|paytm wallet|amazon pay balance|apay balance|rwallet)\\b").containsMatchIn(lower) -> Channel.WALLET
        Regex("\\bcard\\b").containsMatchIn(lower) && Regex("\\b(online|ecom|e-com|internet)\\b").containsMatchIn(lower) -> Channel.ECOM
        Regex("\\bcard\\b").containsMatchIn(lower) -> Channel.CARD
        else -> Channel.OTHER
    }
}
