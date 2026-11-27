package com.deep.expense.core

import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.MsgType
import com.deep.expense.core.parser.Extract
import com.deep.expense.core.parser.SmsParser
import java.io.File

/**
 * B7: golden-corpus runner. corpus.tsv columns:
*   sender | body (use \\n for line breaks) | type | amount_rupees | direction | last4 | counterparty_contains
 * Empty expected cells are not checked. Lines starting with # are comments.
 * Every parse bug you find should become a line here BEFORE the fix.
 */
object CorpusRunner {
    data class Result(val total: Int, val exact: Int, val failures: List<String>) {
        val precision get() = if (total == 0) 1.0 else exact.toDouble() / total
    }

    private val received = java.time.LocalDateTime.of(2026, 11, 27, 18, 0).atZone(Extract.IST).toInstant().toEpochMilli()

    fun run(lines: List<String>): Result {
        var total = 0; var ok = 0
        val fails = mutableListOf<String>()
        for ((n, line) in lines.withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val c = line.split('\t')
            if (c.size < 3) { fails += "line ${n + 1}: malformed"; continue }
            total++
            val body = c[1].replace("\\n", "\n")   // corpus keeps real line breaks as \n
            val p = SmsParser.parse(c[0], body, received)
            val errs = mutableListOf<String>()
            val expType = MsgType.valueOf(c[2].trim())
            if (p.type != expType) errs += "type=${p.type} want $expType"
            c.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }?.let { want ->
                val w = Extract.toPaise(want); if (p.amount != w) errs += "amount=${p.amount} want $w"
            }
            c.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }?.let { want -> if (p.direction != Direction.valueOf(want)) errs += "dir=${p.direction} want $want" }
            c.getOrNull(5)?.trim()?.takeIf { it.isNotEmpty() }?.let { want -> if (p.accountHint != want) errs += "acct=${p.accountHint} want $want" }
            c.getOrNull(6)?.trim()?.takeIf { it.isNotEmpty() }?.let { want ->
                if (p.counterpartyRaw?.contains(want, ignoreCase = true) != true) errs += "cp='${p.counterpartyRaw}' want ~'$want'"
            }
            if (errs.isEmpty()) ok++ else fails += "line ${n + 1} [${p.parserId}]: ${errs.joinToString("; ")} :: ${c[1].take(90)}"
        }
        return Result(total, ok, fails)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val f = File(args.firstOrNull() ?: "core/src/test/resources/corpus.tsv")
        val r = run(f.readLines())
        println("Corpus: ${r.exact}/${r.total} exact (precision ${"%.1f".format(r.precision * 100)}%)")
        r.failures.forEach { println("  FAIL $it") }
    }
}
