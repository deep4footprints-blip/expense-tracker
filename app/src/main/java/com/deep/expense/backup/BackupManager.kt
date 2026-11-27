package com.deep.expense.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.deep.expense.Store
import com.deep.expense.data.AccountEntity
import com.deep.expense.data.AliasEntity
import com.deep.expense.data.BudgetEntity
import com.deep.expense.data.EventEntity
import com.deep.expense.data.ImportBatchEntity
import com.deep.expense.data.OverrideEntity
import com.deep.expense.data.RawMessageEntity
import com.deep.expense.data.RuleEntity
import com.deep.expense.data.TxnEntity
import com.deep.expense.security.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * K4: encrypted backup and restore. The raw vault is the source of truth; SMS-derived txns are rebuilt by re-parsing.
 * Imported and manual txns are stored as rows because they can't be re-derived. Files: expense-backup-YYYYMMDD-HHmm.etbak
 */
object BackupManager {
    private const val PASS = "backup_passphrase"

    fun hasPassphrase(c: Context) = Crypto.getSecret(c, PASS) != null
    fun setPassphrase(c: Context, pass: String) = Crypto.putSecret(c, PASS, pass)

    private fun o(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }
    private fun JSONObject.s(k: String): String? = if (isNull(k)) null else optString(k)
    private fun JSONObject.l(k: String): Long? = if (isNull(k) || !has(k)) null else optLong(k)
    private fun JSONObject.b(k: String): Boolean? = if (isNull(k) || !has(k)) null else optBoolean(k)

    suspend fun serialize(): ByteArray = withContext(Dispatchers.IO) {
        val d = Store.repo.dao
        val root = JSONObject()
        root.put("version", 1); root.put("createdAt", System.currentTimeMillis())
        root.put("raw", JSONArray(d.allRaw().map { r -> o("hash" to r.hash, "source" to r.source, "sender" to r.sender, "body" to r.body, "receivedAt" to r.receivedAt,
            "simId" to r.simId, "importBatch" to r.importBatch, "ignored" to r.ignored) }))
        root.put("txn", JSONArray(d.importedAndManualTxns().map { t -> o("key" to t.key, "source" to t.source, "sender" to t.sender, "institution" to t.institution,
            "accountKey" to t.accountKey, "accountType" to t.accountType, "direction" to t.direction, "amount" to t.amount, "at" to t.at, "dateOnly" to t.dateOnly,
            "channel" to t.channel, "counterpartyRaw" to t.counterpartyRaw, "refNo" to t.refNo, "msgType" to t.msgType, "balanceAfter" to t.balanceAfter,
            "body" to t.body, "importBatch" to t.importBatch) }))
        root.put("overrides", JSONArray(d.allOverrides().map { v -> o("key" to v.key, "category" to v.category, "flow" to v.flow, "merchant" to v.merchant,
            "excluded" to v.excluded, "tags" to v.tags, "note" to v.note) }))
        root.put("accounts", JSONArray(d.allAccounts().map { a -> o("accountKey" to a.accountKey, "institution" to a.institution, "last4" to a.last4, "type" to a.type,
            "displayName" to a.displayName, "confirmedOwn" to a.confirmedOwn, "mergedInto" to a.mergedInto, "limitGroup" to a.limitGroup, "creditLimit" to a.creditLimit,
            "firstSeen" to a.firstSeen, "lastSeen" to a.lastSeen) }))
        root.put("aliases", JSONArray(d.allAliases().map { a -> o("raw" to a.raw, "canonical" to a.canonical, "isPerson" to a.isPerson) }))
        root.put("rules", JSONArray(d.allRules().map { r -> o("id" to r.id, "encoded" to r.encoded, "sortOrder" to r.sortOrder) }))
        root.put("budgets", JSONArray(d.allBudgets().map { b -> o("category" to b.category, "limit" to b.limitPaise, "rollover" to b.rollover) }))
        root.put("events", JSONArray(d.allEvents().map { e -> o("name" to e.name, "from" to e.fromAt, "to" to e.toAt) }))
        root.put("batches", JSONArray(d.allBatches().map { b -> o("id" to b.id, "createdAt" to b.createdAt, "fileName" to b.fileName, "kind" to b.kind, "bank" to b.bank,
            "accountKey" to b.accountKey, "rowsFound" to b.rowsFound, "added" to b.added, "duplicates" to b.duplicates, "fromDate" to b.fromDate, "toDate" to b.toDate, "undone" to b.undone) }))
        val prefs = JSONObject()
        Store.prefs.export().forEach { (k, v) -> when (v) { is Set<*> -> prefs.put(k, JSONArray(v.toList())); else -> prefs.put(k, v) } }
        root.put("prefs", prefs)
        val bytes = java.io.ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(root.toString().toByteArray()) }
        bytes.toByteArray()
    }

    suspend fun backupNow(c: Context): String = withContext(Dispatchers.IO) {
        val tree = Store.prefs.backupTreeUri?.let { Uri.parse(it) } ?: error("Choose a backup folder first")
        val pass = Crypto.getSecret(c, PASS) ?: error("Set a backup passphrase first")
        val blob = Crypto.encryptWithPassphrase(serialize(), pass)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = "expense-backup-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".etbak"
        val file = DocumentsContract.createDocument(c.contentResolver, parent, "application/octet-stream", name) ?: error("Couldn't create the backup file")
        c.contentResolver.openOutputStream(file)?.use { it.write(blob) } ?: error("Couldn't write the backup file")
        prune(c, tree, keep = 7)
        Store.prefs.lastBackupAt = System.currentTimeMillis()
        Store.prefs.lastBackupResult = "Saved $name (${blob.size / 1024} KB)"
        name
    }

    private fun prune(c: Context, tree: Uri, keep: Int) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val files = mutableListOf<Pair<String, String>>()
        c.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cur ->
            while (cur.moveToNext()) { val n = cur.getString(1) ?: continue; if (n.startsWith("expense-backup-") && n.endsWith(".etbak")) files += cur.getString(0) to n }
        }
        files.sortedByDescending { it.second }.drop(keep).forEach { (id, _) ->
            runCatching { DocumentsContract.deleteDocument(c.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
        }
    }

    suspend fun restore(c: Context, uri: Uri, pass: String, progress: (String) -> Unit) = withContext(Dispatchers.IO) {
        val blob = c.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't read the file")
        val plain = runCatching { Crypto.decryptWithPassphrase(blob, pass) }.getOrElse { error("Wrong passphrase or not a backup file") }
        val json = JSONObject(String(GZIPInputStream(plain.inputStream()).readBytes()))
        val d = Store.repo.dao
        progress("Clearing current data")
        d.clearAll()
        progress("Restoring settings and metadata")
        json.optJSONObject("prefs")?.let { p ->
            val m = mutableMapOf<String, Any?>()
            p.keys().forEach { k -> val v = p.get(k); m[k] = if (v is JSONArray) (0 until v.length()).map { v.getString(it) }.toSet() else v }
            Store.prefs.import(m)
        }
        fun arr(k: String) = json.optJSONArray(k) ?: JSONArray()
        arr("batches").let { a -> for (i in 0 until a.length()) { val b = a.getJSONObject(i)
            d.insertBatch(ImportBatchEntity(b.getLong("id"), b.getLong("createdAt"), b.getString("fileName"), b.getString("kind"), b.s("bank"), b.s("accountKey"),
                b.getInt("rowsFound"), b.getInt("added"), b.getInt("duplicates"), b.getLong("fromDate"), b.getLong("toDate"), b.optBoolean("undone"))) } }
        arr("accounts").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
            d.upsertAccount(AccountEntity(x.getString("accountKey"), x.s("institution"), x.s("last4"), x.getString("type"), x.s("displayName"), x.b("confirmedOwn"),
                x.s("mergedInto"), x.s("limitGroup"), x.l("creditLimit"), x.optLong("firstSeen"), x.optLong("lastSeen"))) } }
        arr("aliases").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); d.upsertAlias(AliasEntity(x.getString("raw"), x.getString("canonical"), x.optBoolean("isPerson"))) } }
        arr("rules").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); d.upsertRule(RuleEntity(x.getLong("id"), x.getString("encoded"), x.optInt("sortOrder"))) } }
        arr("budgets").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); d.upsertBudget(BudgetEntity(x.getString("category"), x.getLong("limit"), x.optBoolean("rollover"))) } }
        arr("events").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); d.upsertEvent(EventEntity(0, x.getString("name"), x.getLong("from"), x.getLong("to"))) } }
        arr("overrides").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
            d.upsertOverride(OverrideEntity(x.getString("key"), x.s("category"), x.s("flow"), x.s("merchant"), x.b("excluded"), x.optString("tags"), x.s("note"))) } }
        progress("Restoring raw messages")
        arr("raw").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
            d.insertRaw(RawMessageEntity(hash = x.getString("hash"), source = x.getString("source"), sender = x.getString("sender"), body = x.s("body"),
                receivedAt = x.getLong("receivedAt"), simId = x.optInt("simId", -1), importBatch = x.l("importBatch"), ignored = x.optBoolean("ignored"))) } }
        arr("txn").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
            d.insertTxn(TxnEntity(rawId = null, key = x.getString("key"), source = x.getString("source"), sender = x.getString("sender"), institution = x.s("institution"),
                accountKey = x.s("accountKey"), accountType = x.getString("accountType"), direction = x.getString("direction"), amount = x.getLong("amount"),
                at = x.getLong("at"), dateOnly = x.optBoolean("dateOnly"), channel = x.getString("channel"), counterpartyRaw = x.s("counterpartyRaw"),
                refNo = x.s("refNo"), msgType = x.getString("msgType"), balanceAfter = x.l("balanceAfter"), body = x.optString("body"), confidence = 1f,
                parserId = "import", importBatch = x.l("importBatch"))) } }
        progress("Re-parsing messages")
        Store.repo.reparseAll()
        progress("Restore complete")
    }
}
