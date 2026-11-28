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
        "card bill by amount, self by account no" to cardAndSelfByAccount(),
        "duplicate bank + app sms" to duplicate(),
        "refund after 20 days" to refund(),
        "failed never counts" to failed(),
        "broker pay-in is investment" to investment(),
        "atm is cash transfer" to atm(),
        "people: big not spend, small spend, rule flips" to people(),
    )

    private fun people(): List<String> {
        val msgs = listOf(
            Triple("VM-AXISBK-S", "INR 25,000.00 debited A/c no. XX3344 27-11-26 09:12:11 UPI/P2A/633155556666/RAHUL MEHTA Not you? Axis Bank", base),
            Triple("VM-AXISBK-S", "INR 60.00 debited A/c no. XX3344 27-11-26 10:12:11 UPI/P2A/633155557777/RAMESH TEA Not you? Axis Bank", base + 60 * MIN),
            Triple("VM-AXISBK-S", "INR 18,000.00 debited A/c no. XX3344 27-11-26 11:12:11 UPI/P2A/633155558888/SUNITA PATIL Not you? Axis Bank", base + 120 * MIN),
        )
        val (t0, d0) = build(msgs)
        val e = mutableListOf<String>()
        val spend0 = Insights.spend(facts(t0, d0), Range(0, Long.MAX_VALUE))
        if (spend0 != 6_000L) e += "default spend=$spend0 want 6000 (only the ₹60 small payment); cats=${d0.map { it.category }}"
        val rentRule = com.deep.expense.core.ledger.Rule(1, "Sunita = household help",
            listOf(com.deep.expense.core.ledger.Condition(com.deep.expense.core.ledger.RuleField.MERCHANT, com.deep.expense.core.ledger.RuleOp.EQUALS, "Sunita Patil")), true,
            listOf(com.deep.expense.core.ledger.RuleAction(com.deep.expense.core.ledger.ActionType.SET_FLOW, "EXPENSE"),
                com.deep.expense.core.ledger.RuleAction(com.deep.expense.core.ledger.ActionType.SET_CATEGORY, "home.help")))
        val (t1, d1) = build(msgs, LedgerContext(rules = listOf(rentRule)))
        val spend1 = Insights.spend(facts(t1, d1), Range(0, Long.MAX_VALUE))
        if (spend1 != 1_806_000L) e += "after review spend=$spend1 want 1806000; ${d1.map { it.person to it.flow }}"
        return e
    }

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

    private fun cardAndSelfByAccount(): List<String> {
        val H = 60 * MIN
        val msgs = listOf(
            Triple("VM-HDFCBK", "Sent Rs.5000.00\nFrom HDFC Bank A/C *1111\nTo ICICI BANK LTD\nOn 01/11/26\nRef 630512345678\nNot You?", base),
            Triple("VM-ICICIT", "Dear Customer, Payment of INR 5,000.00 has been received on your ICICI Bank Credit Card Account 4xxx2222 on 02-Nov-26. Thank you.", base + 20 * H),
            Triple("AX-AXISBK", "INR 3000.00 debited from A/c no. XX0865 on 05-11-26 at 10:00:00 IST. Info: IMPS/P2A/6301/TO A/c XX7906. Not you? SMS BLOCK", base + 96 * H),
            Triple("AX-SBIUPI", "Dear UPI user A/C X7906 credited by 100.00 on date 03Nov26 trf from RAHUL Refno 630512345600 -SBI", base + 100 * H),
        )
        val txns = msgs.mapIndexedNotNull { i, (s, b, at) -> Build.fromParsed(i + 1L, "k$i", Source.SMS, s, b, at, SmsParser.parse(s, b, at)) }
        val d = Ledger.process(txns, LedgerContext(own = OwnIdentity(accountKeys = txns.mapNotNull { it.accountKey }.toSet())))
        val byId = d.associate { it.id to it.category }
        val cats = listOf(byId[1L], byId[2L], byId[3L])
        return if (cats != listOf("flow.cardbill", "flow.cardbill", "flow.self")) listOf("cats=$byId") else emptyList()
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
