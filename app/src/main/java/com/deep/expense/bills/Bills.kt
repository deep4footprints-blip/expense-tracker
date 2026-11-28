package com.deep.expense.bills

import com.deep.expense.core.insights.Commitments
import com.deep.expense.core.insights.Fact
import com.deep.expense.core.insights.Recurring
import com.deep.expense.core.insights.RecurringSeries
import com.deep.expense.core.insights.Time
import com.deep.expense.data.NoticeEntity
import com.deep.expense.data.ReminderEntity
import com.deep.expense.data.TxnEntity
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class BillStatus { PAID, OVERDUE, DUE_SOON, UPCOMING }

/** One bill occurrence: a reminder for one period, a card statement, or a bank's pre-debit notice. */
data class Bill(
    val key: String,
    val title: String,
    val amount: Long?,
    val due: LocalDate,
    val status: BillStatus,
    val source: String,              // reminder / card / autodebit
    val income: Boolean = false,
    val reminderId: Long? = null,
    val period: String? = null,      // yyyy-MM
    val paidTxnId: Long? = null,
    val accountKey: String? = null,
    val color: Int? = null,
    val minDue: Long? = null,
    val paidSoFar: Long = 0,
) {
    fun daysFrom(today: LocalDate) = ChronoUnit.DAYS.between(today, due)
}

object Bills {
    private fun status(paid: Boolean, due: LocalDate, today: LocalDate) = when {
        paid -> BillStatus.PAID
        due.isBefore(today) -> BillStatus.OVERDUE
        ChronoUnit.DAYS.between(today, due) <= 7 -> BillStatus.DUE_SOON
        else -> BillStatus.UPCOMING
    }

    fun occurrences(r: ReminderEntity, from: YearMonth, to: YearMonth): List<YearMonth> {
        val start = runCatching { YearMonth.parse(r.startMonth) }.getOrNull() ?: return emptyList()
        if (r.everyMonths <= 0) return if (start in from..to) listOf(start) else emptyList()
        val out = mutableListOf<YearMonth>()
        var m = if (start.isBefore(from)) {
            val gap = ChronoUnit.MONTHS.between(start, from)
            start.plusMonths(((gap + r.everyMonths - 1) / r.everyMonths) * r.everyMonths)
        } else start
        while (!m.isAfter(to)) { out += m; m = m.plusMonths(r.everyMonths.toLong()) }
        return out
    }

    fun dueDate(r: ReminderEntity, ym: YearMonth): LocalDate = ym.atDay(r.dueDay.coerceIn(1, ym.lengthOfMonth()))

    private fun matches(r: ReminderEntity, t: TxnEntity): Boolean {
        val wantDir = if (r.kind == "INCOME") "CREDIT" else "DEBIT"
        if (!t.live || t.direction != wantDir) return false
        val text = r.matchText?.trim()?.takeIf { it.isNotEmpty() }
        val textOk = text == null || listOfNotNull(t.merchant, t.person, t.counterpartyRaw, t.body).any { it.contains(text, ignoreCase = true) }
        val amtOk = r.amount == null || kotlin.math.abs(t.amount - r.amount) <= r.amount * 15 / 100
        return textOk && amtOk && (text != null || r.amount != null)
    }

    /** All bill occurrences between [from] and [to] months, newest statuses computed against your transactions. */
    fun build(reminders: List<ReminderEntity>, notices: List<NoticeEntity>, txns: List<TxnEntity>, from: YearMonth, to: YearMonth,
              today: LocalDate = LocalDate.now(Time.IST)): List<Bill> {
        val out = mutableListOf<Bill>()
        val used = HashSet<Long>()
        for (r in reminders.filter { !it.hidden }) for (ym in occurrences(r, from, to)) {
            val due = dueDate(r, ym)
            val period = ym.toString()
            val lo = Time.start(due.minusDays(12)); val hi = Time.start(due.plusDays(8))
            val hit = txns.firstOrNull { it.id !in used && it.at in lo until hi && matches(r, it) }
            val manualPaid = period in r.manualPaid.split(','); val manualUnpaid = period in r.manualUnpaid.split(',')
            val paid = manualPaid || (hit != null && !manualUnpaid)
            if (hit != null && paid) used += hit.id
            out += Bill("r${r.id}:$period", r.name, r.amount ?: hit?.amount, due, status(paid, due, today), "reminder", r.kind == "INCOME",
                r.id, period, if (paid) hit?.id else null, color = r.color)
        }
        // credit card statements (latest per card)
        notices.filter { it.type == "CARD_STATEMENT" && it.accountKey != null }.groupBy { it.accountKey!! }.forEach { (k, list) ->
            val s = list.maxBy { it.at }
            val dueD = s.dueDate?.let { Time.date(it) } ?: Time.date(s.at).plusDays(18)
            val paidAmt = txns.filter { it.accountKey == k && it.msgType == "CARD_PAYMENT_RECEIVED" && it.at >= s.at }.sumOf { it.amount }
            val cd = Commitments.cardDue(k, s.at, s.totalDue ?: s.amount, s.minDue, dueD, paidAmt, today)
            val ym = YearMonth.from(dueD)
            if (ym.isBefore(from) || ym.isAfter(to)) return@forEach
            out += Bill("c$k:${s.at}", "Card bill", cd.totalDue, dueD, status(cd.status == "Paid", dueD, today), "card", accountKey = k,
                minDue = cd.minDue, paidSoFar = paidAmt)
        }
        // bank pre-debit notices for mandates / autopay
        notices.filter { it.type == "MANDATE_PREDEBIT" }.forEach { n ->
            val dueD = Time.date(n.dueDate ?: n.at)
            val ym = YearMonth.from(dueD)
            if (ym.isBefore(from) || ym.isAfter(to)) return@forEach
            val hit = txns.firstOrNull { t -> t.live && t.direction == "DEBIT" && t.amount == n.amount && t.at in (Time.start(dueD) - 2 * 86_400_000L)..(Time.start(dueD) + 4 * 86_400_000L) }
            out += Bill("n${n.id}", n.merchant ?: "Auto-debit", n.amount, dueD, status(hit != null, dueD, today), "autodebit", paidTxnId = hit?.id, accountKey = n.accountKey)
        }
        return out.sortedBy { it.due }
    }

    /** Recurring payments the app spotted that you haven't turned into a reminder yet ("Is this a recurring spend?"). */
    fun suggestions(facts: List<Fact>, reminders: List<ReminderEntity>, dismissed: Set<String>): List<RecurringSeries> =
        Recurring.detect(facts).filter { s ->
            s.cadenceDays in 25..400 && s.merchant !in dismissed &&
                reminders.none { r -> r.name.equals(s.merchant, true) || (r.matchText != null && s.merchant.contains(r.matchText, true)) }
        }.sortedByDescending { it.typicalAmount }

    fun everyMonthsFor(cadenceDays: Int) = when { cadenceDays < 45 -> 1; cadenceDays < 75 -> 2; cadenceDays < 135 -> 3; cadenceDays < 270 -> 6; else -> 12 }
}
