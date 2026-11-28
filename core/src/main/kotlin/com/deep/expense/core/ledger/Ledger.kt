package com.deep.expense.core.ledger

import com.deep.expense.core.model.AccountType
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.DerivedTxn
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.FlowType
import com.deep.expense.core.model.LedgerTxn
import com.deep.expense.core.model.LinkType
import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.OwnIdentity
import com.deep.expense.core.model.Source
import com.deep.expense.core.model.TxnOverride
import com.deep.expense.core.model.TxnStatus
import kotlin.math.abs

data class LedgerContext(
    val own: OwnIdentity = OwnIdentity(),
    val overrides: Map<String, TxnOverride> = emptyMap(),
    val rules: List<Rule> = emptyList(),
    val aliases: Map<String, String> = emptyMap(),     // lower-case raw/cleaned -> canonical merchant (E6)
    val people: Set<String> = emptySet(),             // canonical names marked as people (E4)
    val learner: Learner = Learner.EMPTY,
    val extraInvestmentPatterns: List<String> = emptyList(),
    /** Payments to people below this still count as spend (local shops often use personal UPI IDs). 0 = none. */
    val p2pSpendThreshold: Long = 100_000,
)

/** D1-D7 + categorisation. Pure function over the whole ledger; cheap enough to run after every ingest. */
object Ledger {
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val DAY = 24 * HOUR

    private val cardBill = Regex("(?i)(credit ?card (bill|payment|pymt|dues)|\\bcc (bill|payment|pymt)\\b|card ?bill|towards (your )?(credit )?card|card ?payment|billdesk.*card|\\bcred\\b|cred\\.club|cred club|dreamplug|@cred|cc ?autopay|card ?dues|sbi ?card|sbicard|amex|onecard|bobcard|creditcard)")
    private val investment = Regex("(?i)(zerodha|groww|nextbillion|upstox|rksv|angel ?one|angel ?broking|\\bdhan\\b|raise securities|kotak ?securities|shoonya|finvasia|icici ?direct|icici ?securities|hdfc ?sec|motilal|sharekhan|5paisa|paytm ?money|indmoney|kuvera|\\bcoin by|mutual ?fund|\\bmf\\b|\\bsip\\b|bse ?star|bse limited|nse clearing|nsccl|indian clearing|iccl|\\bcams\\b|kfin|karvy|\\bnps\\b|pran|ppf\\b|nsdl|cdsl|smallcase|wint ?wealth|goldenpi|grip invest|\\bamc\\b|aditya birla sun life|axis mf|hdfc mf|icici pru(dential)? mf|sbi mf|parag parikh|ppfas|nippon india|mirae|uti mf|quant mf|motilal oswal amc)")
    private val selfWords = Regex("(?i)(\\bself\\b|own account|to self|self transfer|\\bown a/c|sweep (in|out)|auto ?sweep|fd (booked|created|opened)|fixed deposit|recurring deposit|\\brd (instal|booked))")
    private val emiWords = Regex("(?i)(\\bemi\\b|loan (repayment|instal)|\\bloan a/c|bajaj fin|home ?loan|car ?loan|personal ?loan)")
    private val otherAcct = Regex("(?i)(?:a/?c|acct|account|card|ac)\\s*(?:no\\.?|number|ending(?: with)?)?\\s*[:.-]?\\s*[x*•]*\\s*(\\d{4,6})\\b")
    private val cardRefundWords = Regex("(?i)(refund|reversal|reversed|cashback|cash back|chargeback|dispute|credit adjustment|waiver|waived)")
    private val cardBillWords = Regex("(?i)(\\bcred\\b|cred club|dreamplug|credit ?card (bill|payment|dues)|card ?bill ?pay|cc ?bill|billdesk.*card|towards your card)")
    private val cashbackWords = Regex("(?i)(cashback|cash back|reward(s)? credited|points redeemed)")
    private val salaryWords = Regex("(?i)(salary|sal for|payroll|neft.*(pvt|ltd|limited))")

    private fun srcRank(s: Source) = when (s) { Source.SMS -> 0; Source.NOTIFICATION -> 1; Source.SHARE -> 2; Source.IMPORT -> 3; Source.MANUAL -> 4 }
    private fun norm(body: String) = body.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun accountsCompatible(a: LedgerTxn, b: LedgerTxn): Boolean =
        a.accountKey == null || b.accountKey == null || a.accountKey == b.accountKey ||
            (a.accountKey.substringAfterLast(':') == b.accountKey.substringAfterLast(':') && a.accountKey.substringAfterLast(':').length == 4)

    fun process(input: List<LedgerTxn>, ctx: LedgerContext = LedgerContext()): List<DerivedTxn> {
        val txns = input.sortedWith(compareBy<LedgerTxn> { it.at }.thenBy { srcRank(it.source) }.thenBy { it.id })
        val n = txns.size
        val link = arrayOfNulls<LinkType>(n)
        val linkTo = arrayOfNulls<Long>(n)
        val flow = arrayOfNulls<FlowType>(n)
        val status = Array(n) { i -> if (txns[i].msgType == MsgType.FAILED) TxnStatus.FAILED else TxnStatus.SUCCESS }
        val byAmount = HashMap<Long, MutableList<Int>>()
        txns.forEachIndexed { i, t -> byAmount.getOrPut(t.amount) { mutableListOf() }.add(i) }

        // ---- D1 duplicate collapse ------------------------------------------------------------
        for (i in 0 until n) {
            val t = txns[i]
            if (t.source == Source.MANUAL || status[i] == TxnStatus.FAILED) continue
            val cands = byAmount[t.amount] ?: continue
            for (j in cands) {
                if (j >= i) break
                if (link[j] == LinkType.DUPLICATE_OF) continue
                val o = txns[j]
                if (o.direction != t.direction || o.source == Source.MANUAL || status[j] == TxnStatus.FAILED) continue
                val dt = abs(t.at - o.at)
                val sameRef = !t.refNo.isNullOrBlank() && t.refNo == o.refNo && t.refNo.length >= 6
                val sameBody = t.sender == o.sender && norm(t.body) == norm(o.body) && dt <= DAY
                val crossSource = t.source != o.source && accountsCompatible(t, o) &&
                    dt <= (if (t.dateOnly || o.dateOnly) 36 * HOUR else 15 * MIN)
                val crossSender = t.source != Source.IMPORT && o.source != Source.IMPORT && t.sender != o.sender &&
                    dt <= 10 * MIN && (t.accountKey == null || o.accountKey == null || t.accountKey == o.accountKey)
                if (sameRef || sameBody || crossSource || crossSender) {
                    val keepJ = srcRank(o.source) <= srcRank(t.source)
                    if (keepJ) { link[i] = LinkType.DUPLICATE_OF; linkTo[i] = o.id }
                    else { link[j] = LinkType.DUPLICATE_OF; linkTo[j] = t.id }
                    break
                }
            }
        }

        // ---- UPI Lite daily summary superseded by itemised rows (A11 / D6) ------------------------
        val liteItemDays = txns.indices.filter { txns[it].accountType == AccountType.UPI_LITE && txns[it].msgType != MsgType.UPI_LITE_SUMMARY && link[it] == null }
            .map { day(txns[it].at) }.toSet()
        for (i in 0 until n) if (txns[i].msgType == MsgType.UPI_LITE_SUMMARY && day(txns[i].at) in liteItemDays && link[i] == null) link[i] = LinkType.SUMMARY_SUPERSEDED

        val live = { i: Int -> link[i] == null && status[i] == TxnStatus.SUCCESS }
        val hay = { t: LedgerTxn -> (t.counterpartyRaw.orEmpty() + " " + t.body) }

        // ---- D2a: the SMS names another of YOUR accounts ("to A/c XX1234", "Card ending 5678") --------
        val ownLast4 = ctx.own.accountKeys.mapNotNull { k -> k.substringAfterLast(':', "").takeIf { it.length in 3..6 && it.all(Char::isDigit) }?.takeLast(4) }.toSet()
        val selfIdx = HashSet<Int>()
        val cardIdx = HashSet<Int>()
        if (ownLast4.isNotEmpty()) for (i in 0 until n) {
            val t = txns[i]
            if (!live(i) || flow[i] != null) continue
            val mine = t.accountKey?.substringAfterLast(':', "")?.takeLast(4)
            val other = otherAcct.findAll(t.body).map { it.groupValues[1].takeLast(4) }.firstOrNull { it != mine && it in ownLast4 } ?: continue
            flow[i] = FlowType.TRANSFER
            val ctxText = t.body.lowercase()
            if (t.direction == Direction.DEBIT && Regex("card[^.]{0,30}$other|$other[^.]{0,20}card").containsMatchIn(ctxText)) cardIdx += i else selfIdx += i
        }

        // ---- D2 self-transfer pairing ---------------------------------------------------------
        for (i in 0 until n) {
            val t = txns[i]
            if (!live(i) || t.direction != Direction.DEBIT || flow[i] != null) continue
            val cp = t.counterpartyRaw?.lowercase()
            if (cp != null && (cp in ctx.own.vpas || ctx.own.names.any { it.isNotBlank() && cp.contains(it.lowercase()) }) || selfWords.containsMatchIn(t.body)) {
                flow[i] = FlowType.TRANSFER
            }
            val window = when {
                t.dateOnly -> 2 * DAY
                t.channel == Channel.NEFT || t.channel == Channel.RTGS -> 2 * DAY
                t.amount >= 100_000 -> 6 * 60 * MIN      // ≥ ₹1,000 between your accounts can land hours later
                else -> 30 * MIN
            }
            for (j in byAmount[t.amount].orEmpty()) {
                if (j == i || !live(j) || flow[j] != null) continue
                val c = txns[j]
                if (c.direction != Direction.CREDIT || abs(c.at - t.at) > window) continue
                if (c.accountKey == null || t.accountKey == null || c.accountKey == t.accountKey) continue
                if (c.accountType == AccountType.CREDIT_CARD) continue // handled as bill payment
                if (c.msgType == MsgType.REFUND || c.msgType == MsgType.REVERSAL) continue
                flow[i] = FlowType.TRANSFER; flow[j] = FlowType.TRANSFER
                link[j] = LinkType.TRANSFER_PAIR; linkTo[j] = t.id
                break
            }
        }
        // credits from own VPA/names are transfers too
        for (i in 0 until n) {
            val t = txns[i]
            if (!live(i) || t.direction != Direction.CREDIT || flow[i] != null) continue
            val cp = t.counterpartyRaw?.lowercase() ?: continue
            if (cp in ctx.own.vpas || ctx.own.names.any { it.isNotBlank() && cp.contains(it.lowercase()) }) flow[i] = FlowType.TRANSFER
        }

        // ---- D3 credit-card bill = transfer -----------------------------------------------------
        for (i in 0 until n) {
            val t = txns[i]
            if (!live(i)) continue
            if (t.msgType == MsgType.CARD_PAYMENT_RECEIVED || (t.accountType == AccountType.CREDIT_CARD && t.direction == Direction.CREDIT && flow[i] == null &&
                    t.msgType != MsgType.REFUND && t.msgType != MsgType.REVERSAL && !cardRefundWords.containsMatchIn(t.body))) { flow[i] = FlowType.TRANSFER; cardIdx += i; continue }
            if (flow[i] != null || t.direction != Direction.DEBIT || t.accountType == AccountType.CREDIT_CARD) continue
            // words in the SMS, or a same-amount payment landing on one of your cards within 5 days
            val cardHit = byAmount[t.amount].orEmpty().firstOrNull { j -> val c = txns[j]
                live(j) && c.accountType == AccountType.CREDIT_CARD && c.direction == Direction.CREDIT && link[j] == null &&
                    c.msgType != MsgType.REFUND && c.msgType != MsgType.REVERSAL && !cardRefundWords.containsMatchIn(c.body) && c.at >= t.at - DAY && c.at <= t.at + 5 * DAY }
            if (!cardBill.containsMatchIn(hay(t)) && cardHit == null) continue
            flow[i] = FlowType.TRANSFER; cardIdx += i
            if (cardHit != null) { link[cardHit] = LinkType.BILL_PAYMENT_FOR; linkTo[cardHit] = t.id; flow[cardHit] = FlowType.TRANSFER; continue }
            for (j in byAmount[t.amount].orEmpty()) {
                val c = txns[j]
                if (live(j) && (c.msgType == MsgType.CARD_PAYMENT_RECEIVED || (c.accountType == AccountType.CREDIT_CARD && c.direction == Direction.CREDIT)) && c.at >= t.at - DAY && c.at <= t.at + 5 * DAY && link[j] == null) {
                    link[j] = LinkType.BILL_PAYMENT_FOR; linkTo[j] = t.id; break
                }
            }
        }

        // ---- D4 investments, D6 UPI Lite load, D7 ATM cash --------------------------------------
        val invPatterns = ctx.extraInvestmentPatterns.mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
        for (i in 0 until n) {
            val t = txns[i]
            if (!live(i) || flow[i] != null) continue
            val h = hay(t)
            when {
                investment.containsMatchIn(h) || invPatterns.any { it.containsMatchIn(h) } -> flow[i] = FlowType.INVESTMENT
                t.msgType == MsgType.UPI_LITE_LOAD -> flow[i] = FlowType.TRANSFER
                t.channel == Channel.ATM && t.direction == Direction.DEBIT -> flow[i] = FlowType.TRANSFER
                t.direction == Direction.DEBIT && t.accountType != AccountType.CREDIT_CARD && cardBillWords.containsMatchIn(h) -> flow[i] = FlowType.TRANSFER
            }
        }

        // ---- D5 refunds and reversals ------------------------------------------------------------
        val memo = HashMap<String, MerchantHit?>()
        val p2mRe = Regex("(?i)\\bp2m\\b"); val p2pRe = Regex("(?i)\\bp2[ap]\\b")
        val resolved = txns.map { t ->
            val cp = t.counterpartyRaw
            if (cp.isNullOrBlank()) Merchants.resolve(cp, t.body, ctx.aliases, ctx.people)
            else {
                val key = cp + "|" + (if (p2mRe.containsMatchIn(t.body)) "m" else "") + (if (p2pRe.containsMatchIn(t.body)) "p" else "")
                memo.getOrPut(key) { Merchants.resolve(cp, t.body, ctx.aliases, ctx.people) }
            }
        }
        for (i in 0 until n) {
            val t = txns[i]
            if (!live(i) || flow[i] != null || t.direction != Direction.CREDIT) continue
            val isRefund = t.msgType == MsgType.REFUND || t.msgType == MsgType.REVERSAL || cashbackWords.containsMatchIn(t.body) ||
                (t.accountType == AccountType.CREDIT_CARD && t.msgType != MsgType.CARD_PAYMENT_RECEIVED)
            if (!isRefund) continue
            flow[i] = FlowType.REFUND
            val m = resolved[i]?.name?.lowercase()
            var best = -1
            for (j in i - 1 downTo 0) {
                val o = txns[j]
                if (t.at - o.at > 60 * DAY) break
                if (o.direction != Direction.DEBIT || !live(j) || o.amount < t.amount) continue
                val sameMerchant = m != null && resolved[j]?.name?.lowercase() == m
                val quickReversal = t.msgType == MsgType.REVERSAL && o.amount == t.amount && t.at - o.at <= 3 * DAY && accountsCompatible(o, t)
                if (sameMerchant || quickReversal) { best = j; break }
            }
            if (best >= 0) { link[i] = LinkType.REFUND_OF; linkTo[i] = txns[best].id }
        }

        // ---- remaining flows ----------------------------------------------------------------------
        for (i in 0 until n) {
            if (flow[i] != null) continue
            val t = txns[i]
            flow[i] = if (t.direction == Direction.CREDIT) FlowType.INCOME
            else if (emiWords.containsMatchIn(hay(t))) FlowType.EMI
            else FlowType.EXPENSE
        }

        // ---- categorisation + rules + overrides ------------------------------------------------
        val pairedDebitIds = (0 until n).filter { link[it] == LinkType.TRANSFER_PAIR }.mapNotNull { linkTo[it] }.toHashSet()
        val linkedSelf = { i: Int -> txns[i].id in pairedDebitIds }
        return txns.mapIndexed { i, t ->
            val hit = resolved[i]
            var merchant = if (hit?.isPerson == true) null else hit?.name
            var person = if (hit?.isPerson == true) hit.name else null
            var f = flow[i]!!
            var cat: String
            var catSrc: String
            when (f) {
                FlowType.TRANSFER -> { cat = if (t.channel == Channel.ATM) Categories.CASH else if (i in cardIdx || link[i] == LinkType.BILL_PAYMENT_FOR || cardBillWords.containsMatchIn(hay(t)) || (t.accountType == AccountType.CREDIT_CARD && t.direction == Direction.CREDIT)) Categories.CARD_BILL else if (i in selfIdx || link[i] == LinkType.TRANSFER_PAIR || linkedSelf(i)) Categories.SELF else Categories.TRANSFER; catSrc = "flow" }
                FlowType.INVESTMENT -> { cat = Categories.INVESTMENT; catSrc = "flow" }
                FlowType.INCOME -> if (person != null) { f = FlowType.TRANSFER; cat = Categories.PEOPLE; catSrc = "people-default" } else { cat = Merchants.incomeCategory(t.body, t.counterpartyRaw); catSrc = "flow" }
                FlowType.REFUND -> { cat = Categories.REFUND; catSrc = "flow" }
                FlowType.EMI -> { cat = "fin.emi"; catSrc = "flow" }
                else -> {
                    val dict = hit?.category?.takeIf { hit.isPerson.not() }
                    val guess = ctx.learner.predict(merchant ?: person, t.channel, t.amount)
                    when {
                        dict != null -> { cat = dict; catSrc = "dictionary" }
                        guess != null -> { cat = guess.category; catSrc = "learned" }
                        person == null && Merchants.keywordCategory(merchant) != null -> { cat = Merchants.keywordCategory(merchant)!!; catSrc = "keyword" }
                        person != null && t.amount < ctx.p2pSpendThreshold -> { cat = "other.p2p"; catSrc = "small-p2p" }
                        person != null -> { f = FlowType.TRANSFER; cat = Categories.PEOPLE; catSrc = "people-default" }
                        else -> { cat = Categories.UNCATEGORISED; catSrc = "default" }
                    }
                    if (cat in Categories.feeCategories) f = FlowType.FEE
                }
            }
            val r = RulesEngine.apply(ctx.rules, t, merchant ?: person)
            var excluded = r.excluded
            r.merchant?.let { merchant = it; person = null }
            r.flow?.let { f = it }
            r.category?.let { cat = it; catSrc = "rule:${r.ruleIds.first()}" }
            val ov = ctx.overrides[t.key]
            ov?.merchant?.let { merchant = it; person = null }
            ov?.flow?.let { f = it }
            ov?.category?.let { cat = it; catSrc = "user" }
            ov?.excluded?.let { excluded = it }
            if (f == FlowType.EXPENSE && cat in Categories.feeCategories) f = FlowType.FEE
            if (excluded) f = FlowType.EXCLUDED
            val tags = (r.tags + ov?.tags.orEmpty()).distinct()
            val counts = status[i] == TxnStatus.SUCCESS && (link[i] == null || link[i] == LinkType.REFUND_OF || link[i] == LinkType.TRANSFER_PAIR || link[i] == LinkType.BILL_PAYMENT_FOR) &&
                (f == FlowType.EXPENSE || f == FlowType.FEE || f == FlowType.EMI)
            DerivedTxn(t.id, f, status[i], merchant, person, cat, catSrc, link[i], linkTo[i], tags, counts)
        }
    }

    fun day(ms: Long): Long = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate().toEpochDay()
}
