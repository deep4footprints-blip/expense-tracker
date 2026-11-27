package com.deep.expense.core

import com.deep.expense.core.importers.Csv
import com.deep.expense.core.importers.StatementKind
import com.deep.expense.core.importers.Statements
import com.deep.expense.core.insights.BalanceChain
import com.deep.expense.core.insights.Fact
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Recurring
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Learner
import com.deep.expense.core.ledger.Merchants
import com.deep.expense.core.ledger.RulesEngine
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.FlowType
import java.time.LocalDate
import java.time.YearMonth

object MiscTests {
    fun all(): List<String> {
        val e = mutableListOf<String>()
        fun check(name: String, ok: Boolean, detail: () -> String = { "" }) { if (!ok) e += "$name ${detail()}" }

        // CSV bank statement (A10)
        val csv = """Statement of account HDFC BANK
Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
01/11/26,UPI-SWIGGY-swiggy@icici-ICIC0001-633112345678,633112345678,01/11/26,450.00,,10000.00
02/11/26,"NEFT CR-ACME TECH, SALARY",N1234,02/11/26,,"72,500.00","82,500.00"
"""
        val s = Statements.fromTable(Csv.parse(csv))
        check("csv rows", s.rows.size == 2) { "got ${s.rows.size} ${s.warnings}" }
        check("csv debit", s.rows.firstOrNull()?.debit == 45_000L) { "${s.rows.firstOrNull()}" }
        check("csv credit", s.rows.getOrNull(1)?.credit == 7_250_000L) { "${s.rows.getOrNull(1)}" }
        check("csv bank", s.detectedBank == "HDFC Bank") { "${s.detectedBank}" }

        // PDF-like bank text with running balance
        val txt = """HDFC BANK LTD Statement
01/11/26 UPI-ZEPTO-zepto@ybl 349.00 9,651.00
02/11/26 NEFT CR ACME TECH 72,500.00 82,151.00
03/11/26 ATM WDL MUMBAI 2,000.00 80,151.00"""
        val t = Statements.fromText(txt, StatementKind.BANK)
        check("text rows", t.rows.size == 3) { "got ${t.rows}" }
        check("text credit via balance", t.rows.getOrNull(1)?.credit == 7_250_000L) { "${t.rows.getOrNull(1)}" }

        // UPI app statement text (A11)
        val upi = """Google Pay Transaction statement
25 Nov, 2026
08:15 PM
Paid to Ramesh Tea Stall
UPI Transaction ID: 633100001234
₹20
Received from Amit Verma ₹500"""
        val u = Statements.fromText(upi, StatementKind.UPI_APP)
        check("upi rows", u.rows.size == 2) { "got ${u.rows}" }
        check("upi debit", u.rows.firstOrNull()?.debit == 2_000L && u.rows.first().description.contains("Ramesh")) { "${u.rows.firstOrNull()}" }
        check("upi credit", u.rows.getOrNull(1)?.credit == 50_000L) { "${u.rows.getOrNull(1)}" }

        // Merchants (E1/E3)
        check("swiggy", Merchants.resolve("swiggy@icici", "")?.name == "Swiggy")
        check("person vpa", Merchants.resolve("9876543210@ybl", "")?.isPerson == true)
        check("person name", Merchants.resolve("AMIT VERMA", "UPI/P2A/1/AMIT VERMA")?.isPerson == true)
        check("qr", Merchants.resolve("paytmqr281005050101@paytm", "")?.name == "Local merchant (QR)") { "${Merchants.resolve("paytmqr281005050101@paytm", "")}" }

        // Rules round trip (F2)
        val r = RulesEngine.similarRule(7, "Swiggy", "food.delivery")
        check("rule codec", RulesEngine.decode(RulesEngine.encode(r)) == r)

        // Recurring (H1) + price change (H6)
        val day = 86_400_000L
        val start = Time.start(LocalDate.of(2026, 5, 3))
        val facts = (0 until 6).map { i ->
            Fact(i.toLong(), start + i * 30 * day, if (i == 5) 64_900 else 49_900, Direction.DEBIT, FlowType.EXPENSE, "util.ott", "Netflix", null, "x", Channel.CARD, true, true)
        }
        val rec = Recurring.detect(facts)
        check("recurring", rec.singleOrNull()?.cadence == "Monthly") { "$rec" }
        check("price change", rec.singleOrNull()?.priceChange == 15_000L) { "$rec" }

        // Balance chain (L3)
        val gaps = BalanceChain.gaps("a", listOf(BalanceChain.Row(1, -100_00, 900_00), BalanceChain.Row(2, -50_00, 850_00), BalanceChain.Row(3, -10_00, 700_00)))
        check("balance gap", gaps.size == 1 && gaps[0].gap == -140_00L) { "$gaps" }

        // Variance (G5)
        val ym = YearMonth.of(2026, 10)
        val vf = listOf(
            Fact(1, Time.start(ym.atDay(2)), 300_00, Direction.DEBIT, FlowType.EXPENSE, "food.delivery", "Swiggy", null, "x", Channel.UPI, true, true),
            Fact(2, Time.start(ym.plusMonths(1).atDay(2)), 300_00, Direction.DEBIT, FlowType.EXPENSE, "food.delivery", "Swiggy", null, "x", Channel.UPI, true, true),
            Fact(3, Time.start(ym.plusMonths(1).atDay(3)), 500_00, Direction.DEBIT, FlowType.EXPENSE, "food.delivery", "Swiggy", null, "x", Channel.UPI, true, true),
        )
        val v = Insights.variance(vf, Time.month(ym), Time.month(ym.plusMonths(1))).single()
        check("variance sums", v.frequencyEffect + v.ticketEffect + v.interaction == v.now - v.before) { "$v" }

        // Learner (F6)
        val l = Learner.train((1..6).map { Learner.Example("Ramesh Tea Stall", Channel.UPI, 2_000, "food.cafe") } +
            (1..6).map { Learner.Example("Sharma Medicals", Channel.UPI, 40_000, "health.pharmacy") })
        check("learner", l.predict("Ramesh Tea Stall", Channel.UPI, 2_500)?.category == "food.cafe")
        return e
    }

    @JvmStatic fun main(args: Array<String>) { val e = all(); e.forEach { println("FAIL $it") }; println(if (e.isEmpty()) "Misc tests pass" else "${e.size} failed") }
}
