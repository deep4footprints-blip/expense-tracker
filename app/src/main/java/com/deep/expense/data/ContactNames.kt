package com.deep.expense.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/**
 * Maps phone numbers to your contact names, so "9876543210@ybl" or "UPI/P2A/.../9876543210" shows as the
 * person you saved. Read on the device only; nothing is stored except the names you then edit.
 */
class ContactNames private constructor(private val byNumber: Map<String, String>) {
    private val digits = Regex("(?<!\\d)(?:\\+?91[- ]?)?([6-9]\\d{9})(?!\\d)")

    fun nameFor(counterparty: String): String? {
        val m = digits.find(counterparty) ?: return null
        return byNumber[m.groupValues[1]]
    }

    companion object {
        fun load(c: Context): ContactNames? {
            if (ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
            val map = HashMap<String, String>()
            c.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null)?.use { cur ->
                while (cur.moveToNext()) {
                    val num = cur.getString(0)?.filter { it.isDigit() }?.takeLast(10) ?: continue
                    val name = cur.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    if (num.length == 10) map.putIfAbsent(num, name)
                }
            }
            return ContactNames(map)
        }
    }
}
