package com.deep.expense.core.insights

import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.FlowType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

/** Final, de-duplicated ledger row used by every insight. */
data class Fact(
    val id: Long,
    val at: Long,
    val amount: Long,
    val direction: Direction,
    val flow: FlowType,
    val category: String,
    val merchant: String?,
    val person: String?,
    val account: String,
    val channel: Channel,
    val countsAsSpend: Boolean,
    val isLive: Boolean,            // not a duplicate / superseded / failed
    val tags: List<String> = emptyList(),
)

data class Range(val from: Long, val to: Long) { operator fun contains(ms: Long) = ms in from until to }

object Time {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    fun date(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(IST).toLocalDate()
    fun start(d: LocalDate): Long = d.atStartOfDay(IST).toInstant().toEpochMilli()
    fun month(ym: YearMonth) = Range(start(ym.atDay(1)), start(ym.plusMonths(1).atDay(1)))
    fun days(from: LocalDate, toExclusive: LocalDate) = Range(start(from), start(toExclusive))
    /** Indian financial year: April to March. fyStartYear 2026 = Apr 2026 – Mar 2027. */
    fun fy(fyStartYear: Int) = days(LocalDate.of(fyStartYear, 4, 1), LocalDate.of(fyStartYear + 1, 4, 1))
    fun fyOf(d: LocalDate) = if (d.monthValue >= 4) d.year else d.year - 1
}

data class Slice(val key: String, val amount: Long, val count: Int)
data class Mover(val key: String, val now: Long, val before: Long) { val delta get() = now - before }
data class HomeSummary(val mtd: Long, val sameDayLastMonth: Long, val projected: Long, val movers: List<Mover>, val refundsMtd: Long)
data class Variance(val key: String, val before: Long, val now: Long, val countBefore: Int, val countNow: Int,
                    val frequencyEffect: Long, val ticketEffect: Long, val interaction: Long)
data class CashFlowMonth(val month: YearMonth, val income: Long, val spend: Long, val invested: Long) {
    val savingsRate: Double? get() = if (income > 0) (income - spend).toDouble() / income else null
}
data class Anomaly(val factId: Long, val kind: String, val detail: String)
data class YearReview(val total: Long, val prevTotal: Long, val topMerchants: List<Slice>, val topCategories: List<Slice>,
                      val biggest: Fact?, val busiestMonth: YearMonth?, val biggestRise: Mover?, val biggestFall: Mover?)

object Insights {
    fun spend(facts: List<Fact>, r: Range): Long {
        var s = 0L
        for (f in facts) if (f.at in r && f.isLive) {
            if (f.countsAsSpend) s += f.amount
            else if (f.flow == FlowType.REFUND) s -= f.amount
        }
        return s
    }

    private fun spendRows(facts: List<Fact>, r: Range) = facts.filter { it.at in r && it.isLive && it.countsAsSpend }

    /** G1 */
    fun home(facts: List<Fact>, today: LocalDate): HomeSummary {
        val ym = YearMonth.from(today)
        val mtdRange = Time.days(ym.atDay(1), today.plusDays(1))
        val last = ym.minusMonths(1)
        val lastSameDay = Time.days(last.atDay(1), last.atDay(minOf(today.dayOfMonth, last.lengthOfMonth())).plusDays(1))
        val mtd = spend(facts, mtdRange)
        val projected = if (today.dayOfMonth >= 1) mtd * ym.lengthOfMonth() / today.dayOfMonth else mtd
        val now = by(spendRows(facts, mtdRange)) { it.category }.associateBy { it.key }
        val before = by(spendRows(facts, lastSameDay)) { it.category }.associateBy { it.key }
        val movers = (now.keys + before.keys).map { Mover(it, now[it]?.amount ?: 0, before[it]?.amount ?: 0) }
            .sortedByDescending { abs(it.delta) }.take(3)
        val refunds = facts.filter { it.at in mtdRange && it.isLive && it.flow == FlowType.REFUND }.sumOf { it.amount }
        return HomeSummary(mtd, spend(facts, lastSameDay), projected, movers, refunds)
    }

    /** G2: group spend rows by any key. */
    fun by(rows: List<Fact>, key: (Fact) -> String?): List<Slice> =
        rows.groupBy { key(it) ?: "Unknown" }.map { (k, v) -> Slice(k, v.sumOf { it.amount }, v.size) }.sortedByDescending { it.amount }

    fun breakdown(facts: List<Fact>, r: Range, dim: String): List<Slice> {
        val rows = spendRows(facts, r)
        return when (dim) {
            "category" -> by(rows) { Categories.name(it.category) }
            "group" -> by(rows) { Categories.get(it.category).group }
            "merchant" -> by(rows) { it.merchant ?: it.person }
            "source" -> by(rows) { it.account }
            "channel" -> by(rows) { channelLabel(it.channel) }
            "person" -> by(rows.filter { it.person != null }) { it.person }
            "tag" -> rows.flatMap { f -> f.tags.map { it to f } }.groupBy { it.first }
                .map { (k, v) -> Slice(k, v.sumOf { it.second.amount }, v.size) }.sortedByDescending { it.amount }
            else -> by(rows) { it.category }
        }
    }

    fun channelLabel(c: Channel) = when (c) {
        Channel.UPI, Channel.UPI_LITE -> "UPI"
        Channel.POS, Channel.ECOM, Channel.CARD -> "Card"
        Channel.CASH, Channel.ATM -> "Cash"
        Channel.IMPS, Channel.NEFT, Channel.RTGS, Channel.NETBANKING -> "Bank transfer"
        Channel.NACH, Channel.AUTOPAY -> "Auto-debit"
        else -> "Other"
    }

    /** G4: calendar heatmap — spend per day. */
    fun daily(facts: List<Fact>, r: Range): Map<LocalDate, Long> {
        val m = sortedMapOf<LocalDate, Long>()
        for (f in facts) if (f.at in r && f.isLive && f.countsAsSpend) { val d = Time.date(f.at); m[d] = (m[d] ?: 0) + f.amount }
        return m
    }

    /** G5: Δspend = Δcount×avg0 + count0×Δavg + Δcount×Δavg, per category. */
    fun variance(facts: List<Fact>, before: Range, now: Range, key: (Fact) -> String = { Categories.name(it.category) }): List<Variance> {
        val b = spendRows(facts, before).groupBy(key)
        val a = spendRows(facts, now).groupBy(key)
        return (a.keys + b.keys).map { k ->
            val n0 = b[k]?.size ?: 0; val n1 = a[k]?.size ?: 0
            val s0 = b[k]?.sumOf { it.amount } ?: 0; val s1 = a[k]?.sumOf { it.amount } ?: 0
            val avg0 = if (n0 > 0) s0.toDouble() / n0 else 0.0
            val avg1 = if (n1 > 0) s1.toDouble() / n1 else 0.0
            val freq = ((n1 - n0) * avg0).toLong()
            val ticket = (n0 * (avg1 - avg0)).toLong()
            Variance(k, s0, s1, n0, n1, freq, ticket, (s1 - s0) - freq - ticket)
        }.sortedByDescending { abs(it.now - it.before) }
    }

    /** G6 */
    fun cashFlow(facts: List<Fact>, months: List<YearMonth>): List<CashFlowMonth> = months.map { ym ->
        val r = Time.month(ym)
        val rows = facts.filter { it.at in r && it.isLive }
        CashFlowMonth(ym,
            income = rows.filter { it.flow == FlowType.INCOME }.sumOf { it.amount },
            spend = spend(facts, r),
            invested = rows.filter { it.flow == FlowType.INVESTMENT }.sumOf { if (it.direction == Direction.DEBIT) it.amount else -it.amount })
    }

    /** G7: fixed = fixed categories or recurring merchants. */
    fun fixedVsVariable(facts: List<Fact>, r: Range, recurringMerchants: Set<String>): Pair<Long, Long> {
        var fixed = 0L; var variable = 0L
        for (f in spendRows(facts, r)) {
            if (Categories.isFixed(f.category) || f.flow == FlowType.EMI || (f.merchant != null && f.merchant in recurringMerchants)) fixed += f.amount else variable += f.amount
        }
        return fixed to variable
    }

    /** G8: small-ticket UPI leakage. */
    fun leakage(facts: List<Fact>, r: Range, thresholdPaise: Long = 20_000): Pair<Slice, List<Slice>> {
        val rows = spendRows(facts, r).filter { (it.channel == Channel.UPI || it.channel == Channel.UPI_LITE) && it.amount < thresholdPaise }
        return Slice("Small UPI spends", rows.sumOf { it.amount }, rows.size) to by(rows) { it.merchant ?: it.person ?: Categories.name(it.category) }
    }

    /** G9 */
    fun fees(facts: List<Fact>, r: Range): List<Fact> = facts.filter { it.at in r && it.isLive && (it.flow == FlowType.FEE || it.category in Categories.feeCategories) }

    /** G10: unusual amount (median + 3×MAD), big new merchant, possible duplicate charge, charge after mandate revoked. */
    fun anomalies(facts: List<Fact>, since: Long, revokedMandates: Map<String, Long> = emptyMap()): List<Anomaly> {
        val out = mutableListOf<Anomaly>()
        val spends = facts.filter { it.isLive && it.countsAsSpend }.sortedBy { it.at }
        val history = HashMap<String, MutableList<Long>>()
        val lastByMerchantAmount = HashMap<String, Long>()
        for (f in spends) {
            val m = (f.merchant ?: f.person)?.lowercase()
            if (f.at >= since && m != null) {
                val h = history[m]
                if (h != null && h.size >= 5) {
                    val med = median(h)
                    val mad = median(h.map { abs(it - med) }).coerceAtLeast(med / 20)
                    if (f.amount > med + 3 * mad && f.amount > med * 2) out += Anomaly(f.id, "Unusual amount", "₹${f.amount / 100} vs usual ₹${med / 100} at ${f.merchant ?: f.person}")
                } else if (h == null && f.amount >= 500_000) out += Anomaly(f.id, "Large first spend", "₹${f.amount / 100} at new merchant ${f.merchant ?: f.person}")
                val k = "$m|${f.amount}"
                lastByMerchantAmount[k]?.let { prev -> if (f.at - prev <= 86_400_000) out += Anomaly(f.id, "Possible duplicate charge", "Same amount at ${f.merchant ?: f.person} within 24h") }
                revokedMandates[m]?.let { revokedAt -> if (f.at > revokedAt) out += Anomaly(f.id, "Charge after mandate revoked", "${f.merchant} charged after you revoked the mandate") }
            }
            if (m != null) { history.getOrPut(m) { mutableListOf() }.add(f.amount); lastByMerchantAmount["$m|${f.amount}"] = f.at }
        }
        return out.sortedByDescending { a -> facts.firstOrNull { it.id == a.factId }?.at ?: 0 }
    }

    fun median(v: List<Long>): Long { if (v.isEmpty()) return 0; val s = v.sorted(); return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }

    /** G11 */
    fun yearReview(facts: List<Fact>, r: Range, prev: Range): YearReview {
        val rows = spendRows(facts, r)
        val months = rows.groupBy { YearMonth.from(Time.date(it.at)) }.mapValues { e -> e.value.sumOf { it.amount } }
        val now = by(rows) { Categories.name(it.category) }.associateBy { it.key }
        val before = by(spendRows(facts, prev)) { Categories.name(it.category) }.associateBy { it.key }
        val moves = (now.keys + before.keys).map { Mover(it, now[it]?.amount ?: 0, before[it]?.amount ?: 0) }
        return YearReview(spend(facts, r), spend(facts, prev), by(rows) { it.merchant ?: it.person }.take(10), now.values.take(10),
            rows.maxByOrNull { it.amount }, months.maxByOrNull { it.value }?.key,
            moves.filter { it.delta > 0 }.maxByOrNull { it.delta }, moves.filter { it.delta < 0 }.minByOrNull { it.delta })
    }

    /** D7: cash withdrawn minus cash spends you recorded. */
    fun unallocatedCash(facts: List<Fact>, r: Range): Long {
        val withdrawn = facts.filter { it.at in r && it.isLive && it.channel == Channel.ATM && it.direction == Direction.DEBIT }.sumOf { it.amount }
        val recorded = facts.filter { it.at in r && it.isLive && it.channel == Channel.CASH && it.countsAsSpend }.sumOf { it.amount }
        return (withdrawn - recorded).coerceAtLeast(0)
    }
}
