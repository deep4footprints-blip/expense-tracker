package com.deep.expense.core.insights

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.sqrt

/** H1 + H6: recurring detection and price-change alerts. */
data class RecurringSeries(
    val merchant: String,
    val cadenceDays: Int,
    val cadence: String,
    val typicalAmount: Long,
    val lastAmount: Long,
    val lastAt: Long,
    val nextDue: LocalDate,
    val count: Int,
    val priceChange: Long?,          // lastAmount - previous typical if > 5%
)

object Recurring {
    fun detect(facts: List<Fact>): List<RecurringSeries> {
        val out = mutableListOf<RecurringSeries>()
        val groups = facts.filter { it.isLive && it.countsAsSpend && (it.merchant ?: it.person) != null }.groupBy { (it.merchant ?: it.person)!! }
        for ((m, rows0) in groups) {
            val rows = rows0.sortedBy { it.at }
            if (rows.size < 3) continue
            // collapse multiple charges on the same day
            val byDay = rows.groupBy { Time.date(it.at) }.map { (d, v) -> d to v.sumOf { it.amount } }.sortedBy { it.first }
            if (byDay.size < 3) continue
            val gaps = byDay.zipWithNext { a, b -> (b.first.toEpochDay() - a.first.toEpochDay()).toDouble() }
            val recent = gaps.takeLast(6)
            val mean = recent.average()
            if (mean < 5) continue
            val sd = sqrt(recent.map { (it - mean) * (it - mean) }.average())
            if (sd / mean > 0.25) continue
            val cadence = when (mean) {
                in 5.0..9.0 -> "Weekly"; in 12.0..17.0 -> "Fortnightly"; in 25.0..35.0 -> "Monthly"
                in 80.0..100.0 -> "Quarterly"; in 170.0..195.0 -> "Half-yearly"; in 350.0..380.0 -> "Yearly"; else -> continue
            }
            val amounts = byDay.map { it.second }
            val prevAmounts = amounts.dropLast(1).takeLast(5)
            val typical = Insights.median(prevAmounts)
            if (prevAmounts.count { abs(it - typical) <= typical / 10 } < (prevAmounts.size + 1) / 2) continue
            val last = amounts.last()
            val change = if (typical > 0 && abs(last - typical) * 100 / typical > 5) last - typical else null
            val lastDay = byDay.last().first
            out += RecurringSeries(m, mean.toInt(), cadence, typical, last, Time.start(lastDay), lastDay.plusDays(Math.round(mean)), byDay.size, change)
        }
        return out.sortedBy { it.nextDue }
    }
}

/** H2, H3, H4 inputs come from parsed messages (not ledger rows). */
data class UpcomingDebit(val merchant: String, val amount: Long?, val date: LocalDate, val sourceId: Long, val matched: Boolean)
data class CardDue(val card: String, val statementAt: Long, val totalDue: Long?, val minDue: Long?, val dueDate: LocalDate?, val paid: Long, val status: String)
data class Mandate(val merchant: String, val status: String, val since: Long, val sourceId: Long)

object Commitments {
    /** H3: paid = card payments received on that card after the statement. */
    fun cardDue(card: String, statementAt: Long, total: Long?, min: Long?, due: LocalDate?, paymentsAfter: Long, today: LocalDate): CardDue {
        val status = when {
            total != null && paymentsAfter >= total -> "Paid"
            min != null && paymentsAfter >= min -> "Min paid"
            due != null && today.isAfter(due) -> "Overdue"
            else -> "Unpaid"
        }
        return CardDue(card, statementAt, total, min, due, paymentsAfter, status)
    }
}

/** I1-I3: budgets with run-rate, rollover and safe-to-spend. */
data class Budget(val category: String, val limit: Long, val rollover: Boolean)
data class BudgetStatus(val budget: Budget, val spent: Long, val available: Long, val projected: Long) {
    val pct: Int get() = if (available > 0) (spent * 100 / available).toInt() else 0
}

object Budgets {
    fun status(facts: List<Fact>, budgets: List<Budget>, ym: YearMonth, today: LocalDate): List<BudgetStatus> {
        val r = Time.month(ym)
        val prev = Time.month(ym.minusMonths(1))
        val day = if (YearMonth.from(today) == ym) today.dayOfMonth else ym.lengthOfMonth()
        return budgets.map { b ->
            val spent = facts.filter { it.at in r && it.isLive && it.countsAsSpend && it.category == b.category }.sumOf { it.amount }
            val carry = if (b.rollover) {
                val lastSpent = facts.filter { it.at in prev && it.isLive && it.countsAsSpend && it.category == b.category }.sumOf { it.amount }
                (b.limit - lastSpent).coerceAtLeast(0)
            } else 0
            BudgetStatus(b, spent, b.limit + carry, spent * ym.lengthOfMonth() / day.coerceAtLeast(1))
        }
    }

    /** I2: (budgets total − committed still to come − spent) ÷ days left including today. */
    fun safeToSpendToday(statuses: List<BudgetStatus>, committedRemaining: Long, today: LocalDate): Long {
        val left = statuses.sumOf { it.available } - statuses.sumOf { it.spent } - committedRemaining
        val daysLeft = YearMonth.from(today).lengthOfMonth() - today.dayOfMonth + 1
        return (left / daysLeft).coerceAtLeast(0)
    }
}

/** L3: balance-chain gap detection. Input rows for ONE account sorted by time. */
data class BalanceGap(val account: String, val fromAt: Long, val toAt: Long, val expected: Long, val reported: Long) { val gap get() = reported - expected }

object BalanceChain {
    data class Row(val at: Long, val signedAmount: Long, val balanceAfter: Long?)

    fun gaps(account: String, rows: List<Row>, tolerance: Long = 100): List<BalanceGap> {
        val out = mutableListOf<BalanceGap>()
        var anchorBal: Long? = null; var anchorAt = 0L; var running = 0L
        for (r in rows.sortedBy { it.at }) {
            running += r.signedAmount
            if (r.balanceAfter != null) {
                if (anchorBal != null) {
                    val expected = anchorBal + running
                    if (abs(r.balanceAfter - expected) > tolerance) out += BalanceGap(account, anchorAt, r.at, expected, r.balanceAfter)
                }
                anchorBal = r.balanceAfter; anchorAt = r.at; running = 0
            }
        }
        return out
    }
}
