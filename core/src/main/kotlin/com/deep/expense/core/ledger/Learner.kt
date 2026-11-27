package com.deep.expense.core.ledger

import com.deep.expense.core.model.Channel
import kotlin.math.ln

/**
 * F6: learned categoriser trained only on your own corrections. A tiny naive-Bayes over merchant tokens,
 * channel and amount band. No LLM, deterministic, fast.
 */
class Learner private constructor(
    private val tokenCat: Map<String, Map<String, Int>>,
    private val catCount: Map<String, Int>,
    private val total: Int,
) {
    data class Example(val merchant: String, val channel: Channel, val amountPaise: Long, val category: String)
    data class Guess(val category: String, val confidence: Double)

    fun predict(merchant: String?, channel: Channel, amountPaise: Long): Guess? {
        if (total < 5 || merchant.isNullOrBlank()) return null
        val feats = features(merchant, channel, amountPaise)
        val known = feats.filter { it in tokenCat }
        if (known.none { it.startsWith("t:") }) return null
        val vocab = tokenCat.size.toDouble()
        val scores = catCount.mapValues { (cat, n) ->
            var s = ln(n.toDouble() / total)
            for (f in known) {
                val c = tokenCat[f]?.get(cat) ?: 0
                val fTotal = tokenCat[f]!!.values.sum()
                s += ln((c + 0.5) / (fTotal + 0.5 * vocab))
            }
            s
        }
        val best = scores.maxByOrNull { it.value } ?: return null
        val max = best.value
        val z = scores.values.sumOf { Math.exp(it - max) }
        val conf = 1.0 / z
        return if (conf >= 0.6) Guess(best.key, conf) else null
    }

    companion object {
        fun features(merchant: String, channel: Channel, amountPaise: Long): List<String> {
            val toks = merchant.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.map { "t:$it" }
            val band = when (amountPaise / 100) { in 0..199 -> "a:xs"; in 200..999 -> "a:s"; in 1000..4999 -> "a:m"; in 5000..24999 -> "a:l"; else -> "a:xl" }
            return toks + "c:${channel.name}" + band
        }

        fun train(examples: List<Example>): Learner {
            val tc = HashMap<String, HashMap<String, Int>>()
            val cc = HashMap<String, Int>()
            for (e in examples) {
                cc[e.category] = (cc[e.category] ?: 0) + 1
                for (f in features(e.merchant, e.channel, e.amountPaise)) {
                    val m = tc.getOrPut(f) { HashMap() }
                    m[e.category] = (m[e.category] ?: 0) + 1
                }
            }
            return Learner(tc, cc, examples.size)
        }

        val EMPTY = Learner(emptyMap(), emptyMap(), 0)
    }
}
