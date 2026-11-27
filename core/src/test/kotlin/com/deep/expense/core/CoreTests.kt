package com.deep.expense.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** CI gate (B7): synthetic + your real corpus must stay >= 98% exact; ledger scenarios must all pass. */
class CoreTests {
    @Test fun corpusPrecision() {
        val f = listOf(File("src/test/resources/corpus.tsv"), File("core/src/test/resources/corpus.tsv")).first { it.exists() }
        val r = CorpusRunner.run(f.readLines())
        r.failures.forEach { println("FAIL $it") }
        println("Corpus precision ${r.exact}/${r.total}")
        assertTrue("Corpus precision ${r.precision} below 98%", r.precision >= 0.98)
    }

    @Test fun ledgerScenarios() {
        val failed = LedgerScenarios.all().filterValues { it.isNotEmpty() }
        failed.forEach { (k, v) -> println("FAIL $k: $v") }
        assertTrue("Ledger scenarios failed: ${failed.keys}", failed.isEmpty())
    }

    @Test fun statementsAndInsights() {
        val errs = MiscTests.all()
        errs.forEach { println("FAIL $it") }
        assertTrue("Misc tests failed: $errs", errs.isEmpty())
    }
}
