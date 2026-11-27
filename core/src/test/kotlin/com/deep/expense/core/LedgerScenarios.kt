package com.deep.expense.core

import com.deep.expense.core.insights.Fact
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Range
import com.deep.expense.core.ledger.Build
import com.deep.expense.core.ledger.Ledger
import com.deep.expense.core.ledger.LedgerContext
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.FlowType
import com.deep.expense.core.model.LinkType
import com.deep.expense.core.model.OwnIdentity
import com.deep.expense.core.model.Source
import com.deep.expense.core.parser.Extract
import com.deep.expense.core.parser.SmsParser

/** Ledger scenario fixtures: each returns a list of failures (empty = pass). */
object LedgerScenarios {
    private val base = java.time.LocalDateTime.of(2026, 11, 27, 9, 0).atZone(Extract.IST).toInstant().toEpochMilli()
    private const val MIN = 60_000L

    private fun build(msgs: List<Triple<String, String, Long>>, ctx: LedgerContext = LedgerContext()): Pair<List<com.deep.expense.core.model.LedgerTxn>, List<com.deep.expense.core.model.DerivedTxn>> {
        val txns = msgs.mapIndexedNotNull { i, (s, b, at) -> Build.fromParsed(i + 1L, "k$i", Source.SMS, s, b, at, SmsParser.parse(s, b, at)) }
        return txns to Ledger.process(txns, ctx)
    }

    private fun facts(t: List<com.deep.expense.core.model.LedgerTxn>, d: List<com.deep.expense.core.model.DerivedTxn>): List<Fact> {
        val byId = d.associateBy { it.id }
        return t.map { x -> val y = byId[x.id]!!
            Fact(x.id, x.at, x.amount, x.direction, y.flow, y.category, y.merchant, y.person, x.accountKey ?: "?", x.channel, y.countsAsSpend,
                y.linkType != LinkType.DUPLICATE_OF && y.linkType != LinkType.SUMMARY_SUPERSEDED && y.status == com.deep.expense.core.model.TxnStatus.SUCCESS)
        }
    }

    fun all(): Map<String, List<String>> = mapOf(
        "card bill month" to cardBill(),
        "self transfer pair" to selfTransfer(),
        "duplicate bank + app sms" to duplicate(),
        "refund after 20 days" to refund(),
        "failed never counts" to failed(),
        "broker pay-in is investment" to investment(),
        "atm is cash transfer" to atm(),
    )

    private fun cardBill(): List<String> {
        val (t, d) = build(listOf(
            Triple("JD-HDFCBK-T", "Spent Rs.24580 On HDFC Bank Card 5678 At CROMA On 2026-11-02:10:00:00 Not You? Call", base - 20 * 86_400_000L),
            Triple("VM-HDFCBK-S", "Rs.24580.00 debited from a/c **1234 on 27-11-26 to CRED Club. Ref 633100009999", base),
            Triple("VM-HDFCBK-T", "Payment of Rs.24,580.00 has been received towards your HDFC Bank Credit Card ending 5678 on 27-11-26. Thank you.", base + 5 * MIN),
        ))
        val spend = Insights.spend(facts(t, d), Range(0, Long.MAX_VALUE))
        return if (spend != 2_458_000L) listOf("spend=$spend want 2458000 (bill must not double count); flows=${d.map { it.flow }}") else emptyList()
    }

    private fun selfTransfer(): List<String> {
        val (t, d) = build(listOf(
            Triple("VM-HDFCBK-S", "Rs.5000.00 debited from a/c **1234 on 27-11-26 to VPA deep@okicici. Ref 633111112222", base),
            Triple("VM-ICICIT-S", "Dear Customer, ICICI Bank Account XX901 is credited with Rs 5,000.00 on 27-Nov-26 by deep@okhdfcbank. UPI Ref 633111112222", base + 2 * MIN),
        ))
        val bad = d.filter { it.flow != FlowType.TRANSFER }
        return if (bad.isNotEmpty() || Insights.spend(facts(t, d), Range(0, Long.MAX_VALUE)) != 0L) listOf("flows=${d.map { it.flow }}") else emptyList()
    }

    private fun duplicate(): List<String> {
        val (_, d) = build(listOf(
            Triple("AX-HDFCBK-S", "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 27/11/26 Ref 633112345678 Not You?", base),
            Triple("AX-HDFCBK-S", "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 27/11/26 Ref 633112345678 Not You?", base + MIN),
            Triple("JD-SWIGGY-S", "Payment of Rs.450.00 successful for order 12345. UPI ref 633112345678. Enjoy your meal!", base + 2 * MIN),
        ))
        val counted = d.count { it.countsAsSpend }
        return if (counted != 1) listOf("counted=$counted want 1; links=${d.map { it.linkType }}") else emptyList()
    }

    private fun refund(): List<String> {
        val (t, d) = build(listOf(
            Triple("VK-ICICIT-S", "INR 1,299.00 spent using ICICI Bank Card XX4321 on 07-Nov-26 on AMAZON. Avl Limit: INR 1,85,320.00.", base - 20 * 86_400_000L),
            Triple("VK-ICICIT-S", "Dear Customer, refund of INR 1,299.00 from AMAZON has been credited to your ICICI Bank Credit Card XX4321 on 27-Nov-26.", base),
        ))
        val r = d.first { it.id == 2L }
        val spend = Insights.spend(facts(t, d), Range(0, Long.MAX_VALUE))
        return if (r.flow != FlowType.REFUND || r.linkType != LinkType.REFUND_OF || spend != 0L) listOf("refund=${r.flow}/${r.linkType} spend=$spend") else emptyList()
    }

    private fun failed(): List<String> {
        val (_, d) = build(listOf(Triple("AD-ICICIT-S", "Your UPI transaction of Rs 1,500.00 to merchant@ybl has failed. Amount debited, if any, will be reversed.", base)))
        return if (d.any { it.countsAsSpend }) listOf("failed counted") else emptyList()
    }

    private fun investment(): List<String> {
        val (_, d) = build(listOf(Triple("BW-IDFCFB-S", "Your A/C XXXXXX6677 has been debited for INR 5,000.00 towards NACH for ZERODHA BROKING on 27/11/2026.", base)))
        return if (d.single().flow != FlowType.INVESTMENT) listOf("flow=${d.single().flow}") else emptyList()
    }

    private fun atm(): List<String> {
        val (t, d) = build(listOf(Triple("VM-SBIINB-T", "Rs.10,000 withdrawn at ATM S1AW0123 from A/c X7788 on 27Nov26. Avl Bal Rs.52,113.40.", base)))
        return if (d.single().flow != FlowType.TRANSFER || t.single().direction != Direction.DEBIT) listOf("flow=${d.single().flow}") else emptyList()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        var fails = 0
        for ((name, errs) in all()) { if (errs.isEmpty()) println("PASS $name") else { fails++; println("FAIL $name: ${errs.joinToString()}") } }
        println(if (fails == 0) "All ledger scenarios pass" else "$fails scenario(s) failed")
        @Suppress("UNUSED_VARIABLE") val unused = OwnIdentity()
    }
}
