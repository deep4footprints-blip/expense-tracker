package com.deep.expense.core.parser

import com.deep.expense.core.model.MsgType

/** Phase 0 sender census + L1 coverage. */
data class CensusRow(
    val header: String,
    val institution: String?,
    val suffixes: String,
    val count: Int,
    val withAmount: Int,
    val financial: Int,
    val parsed: Int,
    val samples: List<String>,
) {
    val amountPct get() = if (count == 0) 0 else withAmount * 100 / count
    val coveragePct get() = if (financial == 0) 100 else parsed * 100 / financial
}

object Census {
    data class Msg(val sender: String, val body: String, val receivedAt: Long)

    fun build(msgs: List<Msg>, sampleCount: Int = 3): List<CensusRow> {
        val groups = msgs.groupBy { Senders.normalise(it.sender).header }
        return groups.map { (h, list) ->
            val sid = Senders.normalise(list.first().sender)
            var withAmt = 0; var fin = 0; var parsed = 0
            val samples = mutableListOf<String>()
            val failSamples = mutableListOf<String>()
            val suffixes = sortedSetOf<Char>()
            for (m in list) {
                val s = Senders.normalise(m.sender)
                s.suffix?.let { suffixes += it }
                if (Extract.hasAmount(m.body)) withAmt++
                if (Classifier.looksFinancial(s, m.body)) {
                    fin++
                    val p = SmsParser.parse(m.sender, m.body, m.receivedAt)
                    val ok = p.type != MsgType.UNKNOWN && (p.amount != null || !p.type.isMoneyMovement) && (p.confidence >= SmsParser.REVIEW_THRESHOLD || !p.type.isMoneyMovement)
                    if (ok) parsed++
                    // v2: failures first, so the export shows exactly what to fix
                    if (!ok && failSamples.size < sampleCount) failSamples += "[UNPARSED ${p.type}] " + redact(m.body)
                    else if (ok && samples.size < sampleCount) samples += redact(m.body)
                }
            }
            CensusRow(h, Senders.institutionFor(sid), suffixes.joinToString(""), list.size, withAmt, fin, parsed, (failSamples + samples).take(sampleCount * 2))
        }.filter { Senders.isBusiness(Senders.normalise(it.header)) }
            .sortedWith(compareByDescending<CensusRow> { it.financial }.thenByDescending { it.count })
    }

    /** Redact for export: digits in long runs, names after "to"/"from", VPAs. Structure is kept. */
    fun redact(body: String): String = body
        .replace(Extract.vpaRe) { m -> "user" + m.value.substringAfter('@').let { "@$it" } }
        .replace(Regex("\\b\\d{6,}\\b")) { m -> "9".repeat(m.value.length) }
        .replace(Regex("(?i)([x*]{2,})\\d{3,6}")) { m -> m.groupValues[1] + "1234" }
}
