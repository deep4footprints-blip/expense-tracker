package com.deep.expense.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.deep.expense.Store
import com.deep.expense.core.importers.Csv
import com.deep.expense.core.importers.StatementKind
import com.deep.expense.core.importers.StatementResult
import com.deep.expense.core.importers.StatementRow
import com.deep.expense.core.importers.Statements
import com.deep.expense.core.model.AccountType
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.Source
import com.deep.expense.core.parser.Extract
import com.deep.expense.data.AccountEntity
import com.deep.expense.data.ImportBatchEntity
import com.deep.expense.data.RawMessageEntity
import com.deep.expense.data.TxnEntity
import com.deep.expense.security.Crypto
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.math.abs

/** A10, A11, A13, A16, L4: statement import with preview, de-dup against the SMS ledger, commit and undo. */
object ImportManager {
    class NeedPassword : Exception("This PDF is password-protected")

    data class Loaded(val name: String, val bytes: ByteArray)
    data class PreviewRow(val row: StatementRow, val duplicateOf: Long?)
    data class Preview(
        val fileName: String, val kind: StatementKind, val accountKey: String?, val result: StatementResult, val rows: List<PreviewRow>,
    ) {
        val newRows get() = rows.filter { it.duplicateOf == null }
        val dupRows get() = rows.filter { it.duplicateOf != null }
        val from get() = rows.minOfOrNull { it.row.date }
        val to get() = rows.maxOfOrNull { it.row.date }
    }

    suspend fun load(c: Context, uri: Uri): Loaded = withContext(Dispatchers.IO) {
        var name = "statement"
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
        Loaded(name, c.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't read the file"))
    }

    fun savedPassword(c: Context, key: String) = Crypto.getSecret(c, "pdfpass:$key")
    fun savePassword(c: Context, key: String, pass: String) = Crypto.putSecret(c, "pdfpass:$key", pass)
    fun passwordKey(fileName: String) = fileName.lowercase().replace(Regex("[^a-z]"), "").take(8)

    /** Parses the file into statement rows. Throws NeedPassword for encrypted PDFs without the right password. */
    suspend fun parse(c: Context, f: Loaded, kind: StatementKind, password: String?): StatementResult = withContext(Dispatchers.IO) {
        val n = f.name.lowercase()
        when {
            n.endsWith(".pdf") || (f.bytes.size > 4 && String(f.bytes, 0, 4) == "%PDF") -> {
                val pass = password ?: savedPassword(c, passwordKey(f.name)) ?: ""
                val text = try {
                    PDDocument.load(f.bytes, pass).use { doc -> PDFTextStripper().apply { setSortByPosition(true) }.getText(doc) }
                } catch (e: InvalidPasswordException) { throw NeedPassword() }
                if (pass.isNotEmpty()) savePassword(c, passwordKey(f.name), pass)
                Statements.fromText(text, kind)
            }
            n.endsWith(".xlsx") -> Statements.fromTable(readXlsx(f.bytes), kind)
            n.endsWith(".xls") -> StatementResult(kind, emptyList(), null, listOf("Old .xls files aren't supported. Download the statement as CSV, XLSX or PDF."))
            else -> {
                val text = String(f.bytes)
                val table = Csv.parse(text)
                val t = Statements.fromTable(table, kind)
                if (t.rows.isEmpty()) Statements.fromText(text, kind) else t
            }
        }
    }

    /** Minimal XLSX reader: shared strings + first worksheet. */
    fun readXlsx(bytes: ByteArray): List<List<String>> {
        var shared = listOf<String>()
        var sheet: ByteArray? = null
        ZipInputStream(bytes.inputStream()).use { z ->
            var e = z.nextEntry
            while (e != null) {
                when {
                    e.name == "xl/sharedStrings.xml" -> shared = sharedStrings(z.readBytes())
                    e.name.startsWith("xl/worksheets/sheet") && sheet == null -> sheet = z.readBytes()
                }
                e = z.nextEntry
            }
        }
        val s = sheet ?: return emptyList()
        val rows = mutableListOf<MutableList<String>>()
        val p = Xml.newPullParser(); p.setInput(s.inputStream(), "UTF-8")
        var row: MutableList<String>? = null; var col = 0; var type: String? = null; var inV = false; var value = StringBuilder()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> row = mutableListOf()
                    "c" -> { type = p.getAttributeValue(null, "t"); value = StringBuilder()
                        val ref = p.getAttributeValue(null, "r") ?: ""
                        col = ref.takeWhile { it.isLetter() }.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1 }
                    "v", "t" -> inV = true
                }
                XmlPullParser.TEXT -> if (inV) value.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "v", "t" -> inV = false
                    "c" -> row?.let { r ->
                        while (r.size < col) r.add("")
                        val v = value.toString()
                        r.add(if (type == "s") shared.getOrElse(v.toIntOrNull() ?: -1) { "" } else v)
                    }
                    "row" -> { row?.let { rows += it }; row = null }
                }
            }
        }
        // Excel stores dates as serial numbers; convert any numeric first-column-like dates in date columns
        return rows.map { r -> r.map { cell -> excelDate(cell) ?: cell } }
    }

    private fun excelDate(s: String): String? {
        val d = s.toDoubleOrNull() ?: return null
        if (s.contains('.').not() && d in 30000.0..60000.0) return java.time.LocalDate.of(1899, 12, 30).plusDays(d.toLong()).toString()
        return null
    }

    private fun sharedStrings(b: ByteArray): List<String> {
        val out = mutableListOf<String>()
        val p = Xml.newPullParser(); p.setInput(b.inputStream(), "UTF-8")
        var cur: StringBuilder? = null; var inT = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) { "si" -> cur = StringBuilder(); "t" -> inT = true }
                XmlPullParser.TEXT -> if (inT) cur?.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "si" -> { out += cur.toString(); cur = null } }
            }
        }
        return out
    }

    /** L4: match each statement row against the existing live ledger. */
    suspend fun preview(f: Loaded, kind: StatementKind, accountKey: String?, result: StatementResult): Preview = withContext(Dispatchers.Default) {
        val existing = Store.repo.dao.allTxns().filter { it.status == "SUCCESS" && it.linkType != "DUPLICATE_OF" }
        val byAmount = existing.groupBy { it.amount }
        val used = HashSet<Long>()
        val last4 = accountKey?.substringAfter(':', "")?.takeIf { it.length == 4 }
        val rows = result.rows.filter { it.epochMillis() >= Store.prefs.historyStart }.map { r ->
            val dir = if (r.isDebit) "DEBIT" else "CREDIT"
            val at = r.epochMillis()
            val window = if (r.time != null) 20 * 60_000L else 36 * 3_600_000L
            val match = byAmount[r.amount].orEmpty().firstOrNull { t ->
                t.id !in used && t.direction == dir && abs(t.at - at) <= window &&
                    (accountKey == null || kind == StatementKind.UPI_APP || t.accountKey == null || t.accountKey == accountKey || (last4 != null && t.accountKey.endsWith(":$last4")))
            }
            match?.let { used += it.id }
            PreviewRow(r, match?.id)
        }
        Preview(f.name, kind, accountKey, result, rows)
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    /** Commits only the rows not already in the ledger, as one undoable batch (A16). */
    suspend fun commit(p: Preview): ImportBatchEntity = withContext(Dispatchers.IO) {
        val dao = Store.repo.dao
        val acct = p.accountKey?.let { dao.account(it) }
        if (p.accountKey == "upilite" && acct == null) dao.insertAccount(AccountEntity("upilite", null, null, AccountType.UPI_LITE.name, "UPI Lite", true))
        val type = acct?.type ?: when { p.accountKey == "upilite" -> AccountType.UPI_LITE.name; p.kind == StatementKind.CARD -> AccountType.CREDIT_CARD.name; else -> AccountType.SAVINGS.name }
        val now = System.currentTimeMillis()
        val bank = p.result.detectedBank
        val batchId = dao.insertBatch(ImportBatchEntity(createdAt = now, fileName = p.fileName, kind = p.kind.name, bank = bank, accountKey = p.accountKey,
            rowsFound = p.rows.size, added = p.newRows.size, duplicates = p.dupRows.size,
            fromDate = p.from?.let { com.deep.expense.core.insights.Time.start(it) } ?: 0L, toDate = p.to?.let { com.deep.expense.core.insights.Time.start(it) } ?: 0L))
        val seen = HashMap<String, Int>()
        for (pr in p.newRows) {
            val r = pr.row
            val base = "${p.kind}|${p.accountKey}|${r.date}|${r.time}|${r.amount}|${r.isDebit}|${r.description}"
            val n = (seen[base] ?: 0) + 1; seen[base] = n
            val h = "imp:" + sha("$base|$n")
            val rawId = dao.insertRaw(RawMessageEntity(hash = h, source = Source.IMPORT.name, sender = "import:${bank ?: p.kind.name}", body = r.description,
                receivedAt = r.epochMillis(), importBatch = batchId, parsedType = if (r.isDebit) "DEBIT" else "CREDIT", parserId = "import", confidence = 1f, financial = true))
            if (rawId <= 0) continue
            val lower = r.description.lowercase()
            val channel = if (p.kind == StatementKind.UPI_APP) (if (p.accountKey == "upilite") Channel.UPI_LITE else Channel.UPI) else Extract.channel(lower)
            val msgType = when { !r.isDebit && Regex("refund|reversal|reversed").containsMatchIn(lower) -> MsgType.REFUND; r.isDebit -> MsgType.DEBIT; else -> MsgType.CREDIT }
            val cp = if (p.kind == StatementKind.UPI_APP) r.description else Extract.counterparty(r.description) ?: Extract.vpas(r.description).firstOrNull() ?: descriptionCounterparty(r.description)
            dao.insertTxn(TxnEntity(rawId = rawId, key = h, source = Source.IMPORT.name, sender = "import:${bank ?: p.kind.name}", institution = acct?.institution ?: bank,
                accountKey = p.accountKey, accountType = type, direction = if (r.isDebit) Direction.DEBIT.name else Direction.CREDIT.name, amount = r.amount,
                at = r.epochMillis(), dateOnly = r.time == null, channel = channel.name, counterpartyRaw = cp, refNo = r.ref, msgType = msgType.name,
                balanceAfter = r.balance, body = r.description, confidence = 1f, parserId = "import", importBatch = batchId))
        }
        Store.repo.recompute()
        dao.batch(batchId)!!
    }

    /** Bank narrations like "UPI-SWIGGY-swiggy@icici-..." or "POS 1234 DMART ANDHERI". */
    private fun descriptionCounterparty(d: String): String? {
        val parts = d.split(Regex("[-/]")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 2 && parts[0].uppercase() in setOf("UPI", "IMPS", "NEFT", "RTGS", "ACH", "NACH", "POS", "ATM")) return parts.drop(1).firstOrNull { p -> p.any { it.isLetter() } && !p.contains('@') }
        return d.takeIf { it.isNotBlank() }?.take(40)
    }

    suspend fun undo(batchId: Long) = withContext(Dispatchers.IO) {
        val dao = Store.repo.dao
        dao.deleteTxnBatch(batchId); dao.deleteRawBatch(batchId)
        dao.batch(batchId)?.let { dao.updateBatch(it.copy(undone = true)) }
        Store.repo.recompute()
    }
}
