package com.deep.expense.core.ledger

import com.deep.expense.core.model.FlowType
import com.deep.expense.core.model.LedgerTxn
import java.time.Instant
import java.time.ZoneId

/** F2: rules engine. Conditions combined with AND (matchAll) or OR; one or more actions. */
enum class RuleField { MERCHANT, COUNTERPARTY, AMOUNT, ACCOUNT, CHANNEL, BODY, DIRECTION, INSTITUTION, DAY_OF_WEEK, DAY_OF_MONTH, HOUR }
enum class RuleOp { EQUALS, CONTAINS, REGEX, GT, LT, BETWEEN }
enum class ActionType { SET_CATEGORY, SET_MERCHANT, ADD_TAG, SET_FLOW, EXCLUDE }

data class Condition(val field: RuleField, val op: RuleOp, val value: String, val value2: String = "")
data class RuleAction(val type: ActionType, val value: String = "")
data class Rule(
    val id: Long,
    val name: String,
    val conditions: List<Condition>,
    val matchAll: Boolean = true,
    val actions: List<RuleAction>,
    val enabled: Boolean = true,
)

data class RuleOutcome(
    var category: String? = null, var merchant: String? = null, var flow: FlowType? = null,
    var excluded: Boolean = false, val tags: MutableList<String> = mutableListOf(), val ruleIds: MutableList<Long> = mutableListOf(),
)

object RulesEngine {
    private val ist = ZoneId.of("Asia/Kolkata")

    private fun fieldValue(f: RuleField, t: LedgerTxn, merchant: String?): String {
        val z = Instant.ofEpochMilli(t.at).atZone(ist)
        return when (f) {
            RuleField.MERCHANT -> merchant.orEmpty()
            RuleField.COUNTERPARTY -> t.counterpartyRaw.orEmpty()
            RuleField.AMOUNT -> (t.amount / 100.0).toString()
            RuleField.ACCOUNT -> t.accountKey.orEmpty()
            RuleField.CHANNEL -> t.channel.name
            RuleField.BODY -> t.body
            RuleField.DIRECTION -> t.direction.name
            RuleField.INSTITUTION -> t.institution.orEmpty()
            RuleField.DAY_OF_WEEK -> z.dayOfWeek.value.toString()
            RuleField.DAY_OF_MONTH -> z.dayOfMonth.toString()
            RuleField.HOUR -> z.hour.toString()
        }
    }

    fun matches(c: Condition, t: LedgerTxn, merchant: String?): Boolean {
        val v = fieldValue(c.field, t, merchant)
        return when (c.op) {
            RuleOp.EQUALS -> v.equals(c.value, ignoreCase = true)
            RuleOp.CONTAINS -> v.contains(c.value, ignoreCase = true)
            RuleOp.REGEX -> runCatching { Regex(c.value, RegexOption.IGNORE_CASE).containsMatchIn(v) }.getOrDefault(false)
            RuleOp.GT -> (v.toDoubleOrNull() ?: return false) > (c.value.toDoubleOrNull() ?: return false)
            RuleOp.LT -> (v.toDoubleOrNull() ?: return false) < (c.value.toDoubleOrNull() ?: return false)
            RuleOp.BETWEEN -> {
                val x = v.toDoubleOrNull() ?: return false
                val lo = c.value.toDoubleOrNull() ?: return false
                val hi = c.value2.toDoubleOrNull() ?: return false
                x in lo..hi
            }
        }
    }

    fun apply(rules: List<Rule>, t: LedgerTxn, merchant: String?): RuleOutcome {
        val out = RuleOutcome()
        for (r in rules) {
            if (!r.enabled || r.conditions.isEmpty()) continue
            val hit = if (r.matchAll) r.conditions.all { matches(it, t, merchant) } else r.conditions.any { matches(it, t, merchant) }
            if (!hit) continue
            out.ruleIds += r.id
            for (a in r.actions) when (a.type) {
                ActionType.SET_CATEGORY -> if (out.category == null) out.category = a.value
                ActionType.SET_MERCHANT -> if (out.merchant == null) out.merchant = a.value
                ActionType.ADD_TAG -> if (a.value.isNotBlank() && a.value !in out.tags) out.tags += a.value
                ActionType.SET_FLOW -> if (out.flow == null) out.flow = runCatching { FlowType.valueOf(a.value) }.getOrNull()
                ActionType.EXCLUDE -> out.excluded = true
            }
        }
        return out
    }

    // --- Compact serialisation so the app can store rules without a JSON library in core ---------
    private const val US = '\u001F'
    private const val RS = '\u001E'
    private const val GS = '\u001D'

    fun encode(r: Rule): String = listOf(
        r.id.toString(), r.name, if (r.matchAll) "1" else "0", if (r.enabled) "1" else "0",
        r.conditions.joinToString(RS.toString()) { listOf(it.field.name, it.op.name, it.value, it.value2).joinToString(US.toString()) },
        r.actions.joinToString(RS.toString()) { listOf(it.type.name, it.value).joinToString(US.toString()) },
    ).joinToString(GS.toString())

    fun decode(s: String): Rule? = runCatching {
        val p = s.split(GS)
        val conds = p[4].split(RS).filter { it.isNotEmpty() }.map { c ->
            val f = c.split(US); Condition(RuleField.valueOf(f[0]), RuleOp.valueOf(f[1]), f.getOrElse(2) { "" }, f.getOrElse(3) { "" })
        }
        val acts = p[5].split(RS).filter { it.isNotEmpty() }.map { a ->
            val f = a.split(US); RuleAction(ActionType.valueOf(f[0]), f.getOrElse(1) { "" })
        }
        Rule(p[0].toLong(), p[1], conds, p[2] == "1", acts, p[3] == "1")
    }.getOrNull()

    /** F3: "apply to all similar" builds a merchant-equals rule. */
    fun similarRule(id: Long, merchant: String, category: String) = Rule(
        id, "$merchant → ${Categories.name(category)}",
        listOf(Condition(RuleField.MERCHANT, RuleOp.EQUALS, merchant)), true,
        listOf(RuleAction(ActionType.SET_CATEGORY, category)),
    )
}
