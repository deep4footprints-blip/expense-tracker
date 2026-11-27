package com.deep.expense.core.importers

import com.deep.expense.core.parser.Extract
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** A10, A11, A13: bank, UPI-app and card statement parsing. Input is a table (CSV/XLSX) or text lines (PDF). */
data class StatementRow(
    val date: LocalDate,
    val time: LocalTime?,
    val description: String,
    val debit: Long?,
    val credit: Long?,
    val balance: Long?,
    val ref: String?,
) {
    val amount get() = debit ?: credit ?: 0
    val isDebit get() = debit != null
    fun epochMillis(): Long = LocalDateTime.of(date, time ?: LocalTime.NOON).atZone(Extract.IST).toInstant().toEpochMilli()
}

enum class StatementKind { BANK, UPI_APP, CARD }
data class StatementResult(val kind: StatementKind, val rows: List<StatementRow>, val detectedBank: String?, val warnings: List<String>)

object Csv {
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val delim = if (text.lineSequence().take(20).sumOf { l -> l.count { it == ';' } } > text.lineSequence().take(20).sumOf { l -> l.count { it == ',' } }) ';' else ','
        var cur = mutableListOf<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                q && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> q = !q
                !q && c == delim -> { cur.add(sb.toString().trim()); sb.clear() }
                !q && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    cur.add(sb.toString().trim()); sb.clear()
                    if (cur.any { it.isNotEmpty() }) rows.add(cur)
                    cur = mutableListOf()
                }
                else -> sb.append(c)
            }
            i++
        }
        cur.add(sb.toString().trim()); if (cur.any { it.isNotEmpty() }) rows.add(cur)
        return rows
    }

    fun write(rows: List<List<String>>): String = rows.joinToString("\n") { r ->
        r.joinToString(",") { v -> if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v }
    }
}

object Statements {
    private val dateCell = Regex("^\\s*(\\d{1,2}[-/. ](?:\\d{1,2}|[A-Za-z]{3,9})[-/. ,]*\\d{2,4}|\\d{4}-\\d{2}-\\d{2})")
    private val months = mapOf("jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12)

    fun parseDate(s: String): LocalDate? {
        val t = s.trim()
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(t)?.let { return runCatching { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.getOrNull() }
        Regex("^(\\d{1,2})[-/. ](\\d{1,2})[-/. ](\\d{2,4})").find(t)?.let {
            val y = it.groupValues[3].let { y -> if (y.length == 2) 2000 + y.toInt() else y.toInt() }
            return runCatching { LocalDate.of(y, it.groupValues[2].toInt(), it.groupValues[1].toInt()) }.getOrNull()
        }
        Regex("(?i)^(\\d{1,2})[-/. ]?([a-z]{3})[a-z]*[-/. ,]*(\\d{2,4})").find(t)?.let {
            val mo = months[it.groupValues[2].lowercase()] ?: return null
            val y = it.groupValues[3].let { y -> if (y.length == 2) 2000 + y.toInt() else y.toInt() }
            return runCatching { LocalDate.of(y, mo, it.groupValues[1].toInt()) }.getOrNull()
        }
        Regex("(?i)^([a-z]{3})[a-z]*\\s+(\\d{1,2}),?\\s+(\\d{4})").find(t)?.let {
            val mo = months[it.groupValues[1].lowercase()] ?: return null
            return runCatching { LocalDate.of(it.groupValues[3].toInt(), mo, it.groupValues[2].toInt()) }.getOrNull()
        }
        return null
    }

    private fun money(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val t = s.replace("₹", "").replace(Regex("(?i)inr|rs\\.?"), "").replace(Regex("(?i)\\s*(cr|dr)\\.?$"), "").trim()
        if (t.isEmpty() || t == "-" || t == "0" || t == "0.00") return null
        return Extract.toPaise(t.replace(" ", ""))?.takeIf { it > 0 }
    }

    // ---------------------------------------------------------------------------------- tables
    fun fromTable(rows: List<List<String>>, kind: StatementKind = StatementKind.BANK): StatementResult {
        val warnings = mutableListOf<String>()
        val headerIdx = rows.indexOfFirst { r ->
            val j = r.joinToString(" ").lowercase()
            ("date" in j) && (Regex("debit|withdrawal|credit|deposit|amount|dr|cr").containsMatchIn(j)) && Regex("narration|description|particulars|details|remarks|transaction").containsMatchIn(j)
        }
        if (headerIdx < 0) return StatementResult(kind, emptyList(), null, listOf("Couldn't find a header row with date, description and amount columns"))
        val h = rows[headerIdx].map { it.lowercase() }
        fun col(vararg names: String) = h.indexOfFirst { c -> names.any { c.contains(it) } }
        val cDate = col("txn date", "transaction date", "tran date", "value date", "date")
        val cDesc = col("narration", "description", "particulars", "details", "remarks", "transaction details")
        val cDebit = col("withdrawal", "debit", "dr amount", "paid out")
        val cCredit = col("deposit", "credit", "cr amount", "paid in")
        val cAmt = col("amount")
        val cType = col("dr/cr", "cr/dr", "type")
        val cBal = col("balance")
        val cRef = col("ref", "chq", "cheque", "utr")
        val out = mutableListOf<StatementRow>()
        for (r in rows.drop(headerIdx + 1)) {
            val d = r.getOrNull(cDate)?.let { parseDate(it) } ?: continue
            val desc = r.getOrNull(cDesc).orEmpty()
            var debit = if (cDebit >= 0 && cDebit != cCredit) money(r.getOrNull(cDebit)) else null
            var credit = if (cCredit >= 0 && cCredit != cDebit) money(r.getOrNull(cCredit)) else null
            if (debit == null && credit == null && cAmt >= 0) {
                val raw = r.getOrNull(cAmt).orEmpty()
                val a = money(raw)
                val type = (r.getOrNull(cType).orEmpty() + " " + raw).lowercase()
                if (a != null) if (Regex("\\bcr\\b|credit").containsMatchIn(type)) credit = a else debit = a
            }
            if (debit == null && credit == null) continue
            out += StatementRow(d, null, desc, debit, credit, money(r.getOrNull(cBal)), r.getOrNull(cRef)?.takeIf { it.isNotBlank() })
        }
        if (out.isEmpty()) warnings += "Header found but no transaction rows parsed"
        return StatementResult(kind, out, detectBank(rows.take(headerIdx + 1).flatten().joinToString(" ")), warnings)
    }

    // ---------------------------------------------------------------------------------- text (PDF)
    private val amountTok = Regex("(?<![\\w.])(?:₹\\s?)?([0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{2})|[0-9]+\\.[0-9]{2})(\\s?(?:cr|dr)\\b)?", RegexOption.IGNORE_CASE)

    fun fromText(text: String, kind: StatementKind): StatementResult = when (kind) {
        StatementKind.UPI_APP -> upiApp(text)
        else -> bankOrCardText(text, kind)
    }

    /**
     * Lines starting with a date. Amounts are the numeric tokens with 2 decimals at the end of the line.
     * With a running balance we infer debit/credit from the balance movement; otherwise from Cr/Dr markers.
     */
    private fun bankOrCardText(text: String, kind: StatementKind): StatementResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val out = mutableListOf<StatementRow>()
        var prevBal: Long? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val dm = dateCell.find(line)
            if (dm == null) { i++; continue }
            val date = parseDate(dm.value)
            if (date == null) { i++; continue }
            var full = line
            // descriptions often wrap onto following lines without a date
            var k = i + 1
            while (k < lines.size && dateCell.find(lines[k]) == null && amountTok.findAll(full).count() == 0 && k - i < 3) { full += " " + lines[k]; k++ }
            val toks = amountTok.findAll(full.substring(dm.range.last + 1)).toList()
            if (toks.isEmpty()) { i = k; continue }
            val desc = full.substring(dm.range.last + 1, dm.range.last + 1 + toks.first().range.first).replace(Regex("^[\\s\\d/-]{0,12}"), "").trim()
            val vals = toks.map { (Extract.toPaise(it.groupValues[1]) ?: 0L) to it.groupValues[2].trim().lowercase() }
            var debit: Long? = null; var credit: Long? = null; var bal: Long? = null
            if (kind == StatementKind.BANK && vals.size >= 2) {
                bal = vals.last().first
                val amt = vals[vals.size - 2].first
                if (prevBal != null) { if (bal < prevBal) debit = amt else credit = amt }
                else if (vals[vals.size - 2].second == "cr" || Regex("(?i)\\b(cr|credit|by transfer|received|deposit)\\b").containsMatchIn(desc)) credit = amt else debit = amt
                prevBal = bal
            } else {
                val (amt, mark) = vals.last()
                if (mark == "cr" || Regex("(?i)\\b(payment received|thank you|refund|reversal|cashback|credit)\\b").containsMatchIn(desc)) credit = amt else debit = amt
            }
            if ((debit ?: credit ?: 0) > 0 && desc.isNotEmpty()) out += StatementRow(date, null, desc, debit, credit, bal, Extract.refNo(full))
            i = k
        }
        val warnings = if (out.isEmpty()) listOf("No dated transaction lines found. Try the CSV/XLSX export from netbanking.") else emptyList()
        return StatementResult(kind, out, detectBank(text.take(3000)), warnings)
    }

    /** GPay / PhonePe / Paytm statement text: "Paid to X", "Received from X", "Debit/Credit", "₹amount", date and time. */
    private fun upiApp(text: String): StatementResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val out = mutableListOf<StatementRow>()
        val actionRe = Regex("(?i)\\b(paid to|sent to|received from|money sent to|payment to|transfer to|transferred to|refund from)\\s+(.+?)(?=\\s+(?:₹|rs\\.?|inr|debit|credit|upi|transaction)|\\s*₹|\\s*$)")
        val timeRe = Regex("(?i)\\b(\\d{1,2}):(\\d{2})\\s*([ap]m)?")
        var lastDate: LocalDate? = null
        var lastTime: LocalTime? = null
        for ((idx, line) in lines.withIndex()) {
            dateCell.find(line)?.let { parseDate(it.value)?.let { d -> lastDate = d } }
                ?: Regex("(?i)([a-z]{3}\\s+\\d{1,2},?\\s+\\d{4})").find(line)?.let { parseDate(it.value)?.let { d -> lastDate = d } }
            timeRe.find(line)?.let { m ->
                var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt(); val ap = m.groupValues[3].lowercase()
                if (ap == "pm" && h < 12) h += 12; if (ap == "am" && h == 12) h = 0
                if (h in 0..23 && mi in 0..59) lastTime = LocalTime.of(h, mi)
            }
            val a = actionRe.find(line) ?: continue
            val window = (listOf(line) + lines.drop(idx + 1).take(3)).joinToString(" ")
            val amt = Regex("(?:₹|rs\\.?|inr)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE).find(window)?.groupValues?.get(1)?.let { Extract.toPaise(it) }
                ?: amountTok.find(window.substring(a.range.last))?.groupValues?.get(1)?.let { Extract.toPaise(it) } ?: continue
            val verb = a.groupValues[1].lowercase()
            val isCredit = verb.startsWith("received") || verb.startsWith("refund") || Regex("(?i)\\bcredit\\b").containsMatchIn(window.take(160)) && !Regex("(?i)\\bdebit\\b").containsMatchIn(window.take(160))
            val d = lastDate ?: continue
            val name = a.groupValues[2].trim().trimEnd('.', ',')
            out += StatementRow(d, lastTime, name, if (isCredit) null else amt, if (isCredit) amt else null, null,
                Regex("(?i)(upi (transaction )?id|utr|transaction id)[:\\s]*([A-Za-z0-9]{8,})").find(window)?.groupValues?.get(3))
        }
        val app = when {
            Regex("(?i)phonepe").containsMatchIn(text) -> "PhonePe"
            Regex("(?i)google pay|gpay").containsMatchIn(text) -> "Google Pay"
            Regex("(?i)paytm").containsMatchIn(text) -> "Paytm"
            else -> null
        }
        return StatementResult(StatementKind.UPI_APP, out, app, if (out.isEmpty()) listOf("No 'Paid to / Received from' rows found") else emptyList())
    }

    fun detectBank(text: String): String? {
        val t = text.lowercase()
        return listOf("hdfc" to "HDFC Bank", "icici" to "ICICI Bank", "state bank" to "SBI", "sbi card" to "SBI Card", "sbi" to "SBI",
            "axis" to "Axis Bank", "kotak" to "Kotak Bank", "idfc" to "IDFC First", "indusind" to "IndusInd Bank", "yes bank" to "Yes Bank",
            "bank of baroda" to "Bank of Baroda", "federal" to "Federal Bank", "american express" to "American Express", "phonepe" to "PhonePe",
            "google pay" to "Google Pay", "paytm" to "Paytm").firstOrNull { it.first in t }?.second
    }
}
