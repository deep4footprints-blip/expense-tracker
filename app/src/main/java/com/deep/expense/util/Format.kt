package com.deep.expense.util

import com.deep.expense.Store
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

object Fmt {
    private val IST = ZoneId.of("Asia/Kolkata")

    /** Indian digit grouping: ₹1,23,456. Hidden when "hide amounts" is on (K3). */
    fun money(paise: Long, decimals: Boolean = false, force: Boolean = false): String {
        if (!force && Store.prefs.hideAmounts.value) return "₹ ••••"
        val neg = paise < 0
        val p = abs(paise)
        val rupees = p / 100
        val s = rupees.toString()
        val grouped = if (s.length <= 3) s else {
            val last3 = s.takeLast(3)
            val rest = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
            "$rest,$last3"
        }
        val frac = if (decimals && p % 100 != 0L) "." + (p % 100).toString().padStart(2, '0') else ""
        return (if (neg) "−₹" else "₹") + grouped + frac
    }

    fun compact(paise: Long): String {
        if (Store.prefs.hideAmounts.value) return "••"
        val r = abs(paise) / 100.0
        val sign = if (paise < 0) "−" else ""
        return sign + when {
            r >= 1_00_00_000 -> "₹%.1fCr".format(r / 1_00_00_000)
            r >= 1_00_000 -> "₹%.1fL".format(r / 1_00_000)
            r >= 1_000 -> "₹%.1fk".format(r / 1_000)
            else -> "₹%.0f".format(r)
        }
    }

    private val day = DateTimeFormatter.ofPattern("d MMM yyyy")
    private val dayTime = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a")
    private val short = DateTimeFormatter.ofPattern("d MMM")
    fun date(ms: Long): String = Instant.ofEpochMilli(ms).atZone(IST).format(day)
    fun dateTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(IST).format(dayTime)
    fun shortDate(ms: Long): String = Instant.ofEpochMilli(ms).atZone(IST).format(short)

    /** Parse "1,234.50" typed by the user into paise. */
    fun parseRupees(s: String): Long? = com.deep.expense.core.parser.Extract.toPaise(s.trim().removePrefix("₹").trim())
}
