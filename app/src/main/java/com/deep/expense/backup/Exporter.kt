package com.deep.expense.backup

import android.content.Context
import android.net.Uri
import com.deep.expense.Store
import com.deep.expense.core.importers.Csv
import com.deep.expense.core.ledger.Categories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** K6: export live transactions to CSV or XLSX (a minimal, dependency-free XLSX writer). */
object Exporter {
    private val ist = ZoneId.of("Asia/Kolkata")

    private suspend fun rows(): List<List<String>> {
        val repo = Store.repo
        val accts = repo.dao.allAccounts().associateBy { it.accountKey }
        val overrides = repo.dao.allOverrides().associateBy { it.key }
        val header = listOf("Date", "Time", "Amount", "Direction", "Flow", "Category", "Merchant/Person", "Account", "Channel", "Tags", "Note", "Counts as spend", "Source")
        val body = repo.dao.allTxns().filter { it.live }.sortedBy { it.at }.map { t ->
            val z = Instant.ofEpochMilli(t.at).atZone(ist)
            listOf(z.toLocalDate().toString(), z.toLocalTime().withNano(0).toString(), "%.2f".format(t.amount / 100.0), t.direction, t.flow,
                Categories.name(t.category), t.merchant ?: t.person ?: "", repo.accountLabel(t.accountKey, accts), t.channel, t.tags,
                overrides[t.key]?.note ?: "", if (t.countsAsSpend) "yes" else "no", t.source)
        }
        return listOf(header) + body
    }

    suspend fun exportCsv(c: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val r = rows()
        c.contentResolver.openOutputStream(uri)?.use { it.write(Csv.write(r).toByteArray()) }
        r.size - 1
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun colName(i: Int): String { var n = i + 1; val sb = StringBuilder(); while (n > 0) { val r = (n - 1) % 26; sb.insert(0, 'A' + r); n = (n - 1) / 26 }; return sb.toString() }

    suspend fun exportXlsx(c: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val r = rows()
        c.contentResolver.openOutputStream(uri)?.use { out ->
            ZipOutputStream(out).use { z ->
                fun put(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
                put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
                put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
                put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Transactions" sheetId="1" r:id="rId1"/></sheets></workbook>""")
                put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
                val sb = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                r.forEachIndexed { ri, row ->
                    sb.append("<row r=\"${ri + 1}\">")
                    row.forEachIndexed { ci, v ->
                        val ref = colName(ci) + (ri + 1)
                        if (ri > 0 && ci == 2) sb.append("<c r=\"$ref\"><v>$v</v></c>")
                        else sb.append("<c r=\"$ref\" t=\"inlineStr\"><is><t>${esc(v)}</t></is></c>")
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData></worksheet>")
                put("xl/worksheets/sheet1.xml", sb.toString())
            }
        }
        r.size - 1
    }
}
