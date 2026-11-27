package com.deep.expense.sms

import android.content.Context
import android.provider.Telephony
import com.deep.expense.core.model.Source
import com.deep.expense.data.IncomingMsg

/** A2 + A4: reads the SMS inbox (all of it on first run, then a rolling window). Streams the cursor in pages. */
object SmsReader {
    suspend fun read(context: Context, since: Long, pageSize: Int = 500, onPage: suspend (List<IncomingMsg>, Int) -> Unit): Int = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val uri = Telephony.Sms.Inbox.CONTENT_URI
        val proj = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.SUBSCRIPTION_ID)
        var total = 0
        context.contentResolver.query(uri, proj, "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC")?.use { c ->
            val iAddr = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val iBody = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val iDate = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val iSub = c.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
            val page = ArrayList<IncomingMsg>(pageSize)
            while (c.moveToNext()) {
                val addr = c.getString(iAddr) ?: continue
                val body = c.getString(iBody) ?: continue
                page += IncomingMsg(addr, body, c.getLong(iDate), if (iSub >= 0) c.getInt(iSub) else -1, Source.SMS)
                if (page.size >= pageSize) { total += page.size; onPage(page.toList(), total); page.clear() }
            }
            if (page.isNotEmpty()) { total += page.size; onPage(page.toList(), total) }
        }
        total
    }

    fun inboxCount(context: Context): Int = runCatching {
        context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null, null)?.use { it.count } ?: 0
    }.getOrDefault(0)
}
