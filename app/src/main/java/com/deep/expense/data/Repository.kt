package com.deep.expense.data

import com.deep.expense.core.insights.Fact
import com.deep.expense.core.ledger.Build
import com.deep.expense.core.ledger.Categories
import com.deep.expense.core.ledger.Learner
import com.deep.expense.core.ledger.Ledger
import com.deep.expense.core.ledger.LedgerContext
import com.deep.expense.core.ledger.Merchants
import com.deep.expense.core.ledger.RulesEngine
import com.deep.expense.core.model.AccountType
import com.deep.expense.core.model.Channel
import com.deep.expense.core.model.Direction
import com.deep.expense.core.model.FlowType
import com.deep.expense.core.model.LedgerTxn
import com.deep.expense.core.model.LinkType
import com.deep.expense.core.model.MsgType
import com.deep.expense.core.model.ParsedMessage
import com.deep.expense.core.model.Source
import com.deep.expense.core.model.TxnOverride
import com.deep.expense.core.model.TxnStatus
import com.deep.expense.core.parser.Classifier
import com.deep.expense.core.parser.Senders
import com.deep.expense.core.parser.SmsParser
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID

data class IncomingMsg(val sender: String, val body: String, val receivedAt: Long, val simId: Int = -1, val source: Source = Source.SMS)
data class IngestResult(val inserted: Int, val newTxnIds: List<Long>)

class Repository(val db: AppDatabase, val prefs: Prefs) {
    val dao = db.dao()
    private val recomputeLock = Mutex()
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pending: Job? = null
    private val _updating = MutableStateFlow(false)
    /** True while a background recompute is applying your changes to the whole ledger. */
    val updating: StateFlow<Boolean> = _updating

    /** Debounced background recompute: several quick edits collapse into one pass. */
    fun scheduleRecompute(delayMs: Long = 400) {
        pending?.cancel()
        pending = bg.launch { delay(delayMs); _updating.value = true; try { recompute() } finally { _updating.value = false } }
    }

    // ------------------------------------------------------------------------------- ingest
    fun hash(sender: String, body: String, receivedAt: Long, simId: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        val s = Senders.normalise(sender).header + "|" + body.trim() + "|" + (receivedAt / 60_000) + "|" + simId
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    suspend fun ingest(msgs: List<IncomingMsg>, recompute: Boolean = true): IngestResult = withContext(Dispatchers.IO) {
        var inserted = 0
        val newTxns = mutableListOf<Long>()
        val start = prefs.historyStart
        for (m in msgs) {
            if (m.body.isBlank() || m.receivedAt < start) continue
            val h = hash(m.sender, m.body, m.receivedAt, m.simId)
            val p = SmsParser.parse(m.sender, m.body, m.receivedAt)
            val sid = Senders.normalise(m.sender)
            val raw = RawMessageEntity(
                hash = h, source = m.source.name, sender = m.sender,
                body = if (p.type == MsgType.OTP) null else m.body,   // K5: OTP bodies are never stored
                receivedAt = m.receivedAt, simId = m.simId, parsedType = p.type.name, parserId = p.parserId,
                confidence = p.confidence, financial = Classifier.looksFinancial(sid, m.body),
                needsReview = SmsParser.needsReview(p) || (Classifier.looksFinancial(sid, m.body) && p.type == MsgType.UNKNOWN),
            )
            val id = dao.insertRaw(raw)
            if (id <= 0) continue
            inserted++
            materialise(id, raw.copy(id = id), m.body, p)?.let { newTxns += it }
        }
        if (recompute && inserted > 0) recompute()
        IngestResult(inserted, newTxns)
    }

    /** Turns one raw message into a txn and/or notice. Returns the new txn id. */
    private suspend fun materialise(rawId: Long, raw: RawMessageEntity, body: String, p: ParsedMessage): Long? {
        val src = runCatching { Source.valueOf(raw.source) }.getOrDefault(Source.SMS)
        val noticeTypes = setOf(MsgType.MANDATE_PREDEBIT, MsgType.MANDATE_REGISTERED, MsgType.MANDATE_REVOKED, MsgType.CARD_STATEMENT, MsgType.PAYMENT_DUE_REMINDER, MsgType.EMI_CONVERSION)
        val acctKey = Build.accountKey(p.institution, p.accountHint, p.accountKind ?: AccountType.SAVINGS)
        if (p.type in noticeTypes || p.availableLimit != null) {
            dao.upsertNotice(NoticeEntity(rawId = rawId, type = if (p.type in noticeTypes) p.type.name else "LIMIT_SNAPSHOT", at = p.txnAt ?: raw.receivedAt,
                accountKey = acctKey, merchant = p.counterpartyRaw?.let { Merchants.resolve(it, body)?.name ?: Merchants.clean(it) },
                amount = p.amount, dueDate = p.dueDate, totalDue = p.totalDue, minDue = p.minDue, availableLimit = p.availableLimit))
        }
        if (raw.ignored) return null
        val lt = Build.fromParsed(0, "raw:${raw.hash}", src, raw.sender, body, raw.receivedAt, p) ?: return null
        val id = dao.insertTxn(lt.toEntity(rawId, p.parserId))
        return id.takeIf { it > 0 }
    }

    // ------------------------------------------------------------------------------- re-parse (B8)
    suspend fun reparseAll(progress: (Int, Int) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        val raws = dao.reparseableRaw()
        raws.forEachIndexed { i, r ->
            val body = r.body
            if (body != null) {
                val p = SmsParser.parse(r.sender, body, r.receivedAt)
                val sid = Senders.normalise(r.sender)
                val updated = r.copy(parsedType = p.type.name, parserId = p.parserId, confidence = p.confidence,
                    financial = Classifier.looksFinancial(sid, body),
                    needsReview = !r.ignored && (SmsParser.needsReview(p) || (Classifier.looksFinancial(sid, body) && p.type == MsgType.UNKNOWN)))
                dao.updateRaw(updated)
                dao.deleteTxnForRaw(r.id)
                dao.deleteNoticeForRaw(r.id)
                materialise(r.id, updated, body, p)
            }
            if (i % 200 == 0) progress(i, raws.size)
        }
        prefs.parserVersion = SmsParser.VERSION
        recompute()
    }

    // ------------------------------------------------------------------------------- recompute (D1-D7, E, F)
    suspend fun recompute() = withContext(Dispatchers.Default) {
        recomputeLock.withLock {
            val txns = dao.allTxns()
            val accounts = dao.allAccounts().associateBy { it.accountKey }
            // discover accounts (C1)
            for (t in txns) {
                val k = t.accountKey ?: continue
                if (k !in accounts) dao.insertAccount(AccountEntity(k, t.institution, k.substringAfter(':', "").takeIf { it.length in 3..6 }, t.accountType, firstSeen = t.at, lastSeen = t.at))
            }
            val accts = dao.allAccounts().associateBy { it.accountKey }
            val overrides = dao.allOverrides().associateBy { it.key }
            val rules = dao.allRules().mapNotNull { RulesEngine.decode(it.encoded) }.sortedBy { if (it.name.startsWith("Payee · ")) 0 else 1 }
            val userAliases = dao.allAliases()
            // Contact names for phone-number payees (on-device only). Your own renames always win.
            val contactAliases = contacts?.let { c ->
                val known = userAliases.map { it.raw }.toSet()
                txns.mapNotNull { it.counterpartyRaw }.distinct().mapNotNull { cp ->
                    val k = cp.lowercase(); if (k in known) return@mapNotNull null
                    c.nameFor(cp)?.let { AliasEntity(k, it, true) }
                }
            }.orEmpty()
            val aliases = userAliases + contactAliases
            val people = aliases.filter { it.isPerson }.map { it.canonical }.toSet()
            val ownKeys = accts.values.filter { it.confirmedOwn != false }.map { it.accountKey }.toSet()

            fun resolveKey(k: String?): String? { var cur = k; var hops = 0; while (cur != null && hops < 5) { val m = accts[cur]?.mergedInto ?: break; cur = m; hops++ }; return cur }

            val ledgerTxns = txns.map { it.toLedger(resolveKey(it.accountKey), accts[resolveKey(it.accountKey)]?.type) }
            // F6: train the learner on your own category corrections
            val byKey = txns.associateBy { it.key }
            val examples = overrides.values.mapNotNull { o ->
                val c = o.category ?: return@mapNotNull null
                val t = byKey[o.key] ?: return@mapNotNull null
                val m = o.merchant ?: t.merchant ?: t.person ?: t.counterpartyRaw?.let { Merchants.clean(it) } ?: return@mapNotNull null
                Learner.Example(m, runCatching { Channel.valueOf(t.channel) }.getOrDefault(Channel.OTHER), t.amount, c)
            }
            val ctx = LedgerContext(
                own = prefs.ownIdentity(ownKeys),
                overrides = overrides.mapValues { (_, o) -> o.toCore() },
                rules = rules,
                aliases = aliases.associate { it.raw to it.canonical },
                people = people,
                learner = Learner.train(examples),
                extraInvestmentPatterns = prefs.extraInvestment.toList(),
                p2pSpendThreshold = prefs.p2pThresholdPaise,
            )
            val derived = Ledger.process(ledgerTxns, ctx).associateBy { it.id }
            val events = dao.allEvents()
            val changed = mutableListOf<TxnEntity>()
            for (t in txns) {
                val d = derived[t.id] ?: continue
                val eventTags = events.filter { t.at >= it.fromAt && t.at < it.toAt }.map { it.name }
                val tags = (d.tags + eventTags).distinct().joinToString(",")
                val live = d.status == TxnStatus.SUCCESS && d.linkType != LinkType.DUPLICATE_OF && d.linkType != LinkType.SUMMARY_SUPERSEDED && d.flow != FlowType.EXCLUDED
                var flow = d.flow; var category = d.category; var catSrc = d.categorySource; var counts = d.countsAsSpend; var isLive = live
                // Axio-style account settings and cash handling (your per-transaction edits still win)
                val acct = accts[resolveKey(t.accountKey)]
                val userFlow = overrides[t.key]?.flow != null
                if (acct != null && !userFlow) {
                    if (acct.hidden) { isLive = false; counts = false }
                    if (acct.notExpense && t.direction == "DEBIT" && counts) { counts = false; catSrc = "account-setting" }
                    if (acct.notIncome && t.direction == "CREDIT" && flow == FlowType.INCOME) { flow = FlowType.TRANSFER; category = Categories.TRANSFER; catSrc = "account-setting" }
                    if (acct.defaultCategory != null && t.direction == "DEBIT" && category == Categories.UNCATEGORISED) { category = acct.defaultCategory; catSrc = "account-default" }
                }
                if (!userFlow && prefs.atmAsSpend) {
                    if (category == Categories.CASH && t.direction == "DEBIT" && isLive) { flow = FlowType.EXPENSE; counts = true }
                    else if (resolveKey(t.accountKey) == "cash" && t.direction == "DEBIT") counts = false   // already counted at the ATM
                }
                val n = t.copy(accountKey = t.accountKey, flow = flow.name, status = d.status.name, merchant = d.merchant, person = d.person,
                    category = category, categorySource = catSrc, linkType = d.linkType?.name, linkedTo = d.linkedTo,
                    tags = tags, countsAsSpend = counts, live = isLive)
                if (n != t) changed += n
            }
            // one transaction = one invalidation, so screens refresh once instead of once per chunk
            if (changed.isNotEmpty()) db.withTransaction { changed.chunked(500).forEach { dao.updateTxns(it) } }
            // keep account lastSeen fresh
            val lastSeen = txns.groupBy { resolveKey(it.accountKey) }.mapValues { e -> e.value.maxOf { it.at } }
            for ((k, ts) in lastSeen) { val a = accts[k ?: continue] ?: continue; if (ts > a.lastSeen) dao.upsertAccount(a.copy(lastSeen = ts)) }
        }
    }

    /** Optional contact lookup, injected by the app when you allow it. */
    @Volatile var contacts: com.deep.expense.data.ContactNames? = null

    // ------------------------------------------------------------------ reminders / locations
    suspend fun saveReminder(r: ReminderEntity): Long = dao.upsertReminder(r)
    suspend fun deleteReminder(id: Long) = dao.deleteReminder(id)
    suspend fun markReminder(id: Long, period: String, paid: Boolean) {
        val r = dao.reminder(id) ?: return
        fun set(s: String, add: Boolean) = (s.split(',').filter { it.isNotBlank() && it != period } + if (add) listOf(period) else emptyList()).joinToString(",")
        dao.upsertReminder(r.copy(manualPaid = set(r.manualPaid, paid), manualUnpaid = set(r.manualUnpaid, !paid)))
    }
    suspend fun tagLocation(txnIds: List<Long>, lat: Double, lon: Double, acc: Float, at: Long) {
        for (id in txnIds) dao.txn(id)?.let { dao.insertLocation(LocationEntity(it.key, lat, lon, acc, at)) }
    }

    // ------------------------------------------------------------------ your own categories
    fun saveCategory(c: com.deep.expense.core.ledger.Category) {
        val list = Categories.custom.filter { it.id != c.id } + c.copy(custom = true)
        Categories.custom = list; prefs.customCategories = Categories.encodeCustom(list)
        com.deep.expense.ui.CategoryVersion.bump()
    }
    fun deleteCategory(id: String) {
        val list = Categories.custom.filter { it.id != id }
        Categories.custom = list; prefs.customCategories = Categories.encodeCustom(list)
        com.deep.expense.ui.CategoryVersion.bump()
        scheduleRecompute(100)
    }

    suspend fun purgeBefore(start: Long) = withContext(Dispatchers.IO) {
        db.withTransaction { dao.purgeTxnBefore(start); dao.purgeNoticeBefore(start); dao.purgeRawBefore(start) }
        scheduleRecompute(100)
    }

    /**
     * Axio-style payee memory: one rule per payee (and direction) holding your latest category and/or type.
     * Re-tagging the same payee replaces the rule instead of stacking new ones.
     */
    suspend fun rememberForPayee(payee: String, direction: String, category: String?, flow: FlowType?) {
        val name = "Payee · $payee · ${if (direction == "DEBIT") "out" else "in"}"
        val existing = dao.allRules().mapNotNull { r -> RulesEngine.decode(r.encoded)?.takeIf { it.name == name } }.firstOrNull()
        val oldCat = existing?.actions?.firstOrNull { it.type == com.deep.expense.core.ledger.ActionType.SET_CATEGORY }?.value
        val oldFlow = existing?.actions?.firstOrNull { it.type == com.deep.expense.core.ledger.ActionType.SET_FLOW }?.value
        val cat = category ?: oldCat
        val fl = flow?.name ?: oldFlow
        val actions = listOfNotNull(
            fl?.let { com.deep.expense.core.ledger.RuleAction(com.deep.expense.core.ledger.ActionType.SET_FLOW, it) },
            cat?.let { com.deep.expense.core.ledger.RuleAction(com.deep.expense.core.ledger.ActionType.SET_CATEGORY, it) },
        )
        val rule = com.deep.expense.core.ledger.Rule(existing?.id ?: 0, name, listOf(
            com.deep.expense.core.ledger.Condition(com.deep.expense.core.ledger.RuleField.MERCHANT, com.deep.expense.core.ledger.RuleOp.EQUALS, payee),
            com.deep.expense.core.ledger.Condition(com.deep.expense.core.ledger.RuleField.DIRECTION, com.deep.expense.core.ledger.RuleOp.EQUALS, direction)), true, actions)
        addRule(rule)
    }

    // ------------------------------------------------------------------------------- user actions
    /**
     * Optimistic edit: the row you changed is updated immediately (so the screen reflects it at once),
     * then the whole ledger is recomputed in the background for links, rules and totals.
     */
    private suspend fun editOverride(key: String, f: (OverrideEntity) -> OverrideEntity) {
        val cur = dao.override(key) ?: OverrideEntity(key)
        val o = f(cur).copy(updatedAt = System.currentTimeMillis())
        dao.upsertOverride(o)
        dao.txnByKey(key)?.let { t ->
            var flow = o.flow ?: t.flow
            if (o.excluded == true) flow = FlowType.EXCLUDED.name
            else if (o.excluded == false && t.flow == FlowType.EXCLUDED.name && o.flow == null) flow = if (t.direction == "DEBIT") FlowType.EXPENSE.name else FlowType.INCOME.name
            val structural = t.status == "SUCCESS" && t.linkType != LinkType.DUPLICATE_OF.name && t.linkType != LinkType.SUMMARY_SUPERSEDED.name
            val counts = structural && flow in setOf(FlowType.EXPENSE.name, FlowType.FEE.name, FlowType.EMI.name)
            dao.updateTxns(listOf(t.copy(flow = flow, category = o.category ?: t.category, categorySource = if (o.category != null) "user" else t.categorySource,
                merchant = o.merchant ?: t.merchant, person = if (o.merchant != null) null else t.person,
                countsAsSpend = counts, live = structural && flow != FlowType.EXCLUDED.name)))
        }
        scheduleRecompute()
    }

    /** Person review: one decision becomes a rule over past and future payments to/from that name. */
    suspend fun classifyPerson(name: String, decision: String, category: String? = null) {
        val c = com.deep.expense.core.ledger.Condition(com.deep.expense.core.ledger.RuleField.MERCHANT, com.deep.expense.core.ledger.RuleOp.EQUALS, name)
        val debit = com.deep.expense.core.ledger.Condition(com.deep.expense.core.ledger.RuleField.DIRECTION, com.deep.expense.core.ledger.RuleOp.EQUALS, "DEBIT")
        fun act(t: com.deep.expense.core.ledger.ActionType, v: String) = com.deep.expense.core.ledger.RuleAction(t, v)
        val A = com.deep.expense.core.ledger.ActionType.SET_FLOW; val C = com.deep.expense.core.ledger.ActionType.SET_CATEGORY
        val rule = when (decision) {
            "me" -> { prefs.ownNames = prefs.ownNames + name; com.deep.expense.core.ledger.Rule(0, "$name = me", listOf(c), true, listOf(act(A, "TRANSFER"), act(C, Categories.TRANSFER))) }
            "transfer" -> com.deep.expense.core.ledger.Rule(0, "$name = transfer", listOf(c), true, listOf(act(A, "TRANSFER"), act(C, Categories.TRANSFER)))
            else -> com.deep.expense.core.ledger.Rule(0, "$name → ${Categories.name(category)}", listOf(c, debit), true, listOf(act(A, "EXPENSE"), act(C, category ?: "other.p2p")))
        }
        addRule(rule)
        scheduleRecompute(100)
    }

    suspend fun setCategory(t: TxnEntity, category: String, applyToSimilar: Boolean) {
        if (applyToSimilar) (t.merchant ?: t.person)?.let { addRule(RulesEngine.similarRule(0, it, category)) }
        editOverride(t.key) { it.copy(category = category) }
    }

    /** Inserts or updates a rule, keeping the id inside the encoding in sync with the row id. */
    suspend fun addRule(rule: com.deep.expense.core.ledger.Rule, recomputeAfter: Boolean = false): Long {
        val order = dao.allRules().size
        val id = if (rule.id > 0) rule.id else dao.upsertRule(RuleEntity(encoded = "", sortOrder = order))
        dao.upsertRule(RuleEntity(id = id, encoded = RulesEngine.encode(rule.copy(id = id)), sortOrder = order))
        if (recomputeAfter) scheduleRecompute(100)
        return id
    }

    suspend fun deleteRule(id: Long) { dao.deleteRule(id); scheduleRecompute(100) }

    suspend fun setFlow(t: TxnEntity, flow: FlowType?) = editOverride(t.key) { it.copy(flow = flow?.name) }
    suspend fun setExcluded(key: String, excluded: Boolean) = editOverride(key) { it.copy(excluded = excluded) }
    suspend fun setTags(t: TxnEntity, tags: List<String>) = editOverride(t.key) { it.copy(tags = tags.joinToString(",")) }
    suspend fun setNote(t: TxnEntity, note: String?) { val cur = dao.override(t.key) ?: OverrideEntity(t.key); dao.upsertOverride(cur.copy(note = note)) }
    suspend fun setReceipt(t: TxnEntity, path: String?) { val cur = dao.override(t.key) ?: OverrideEntity(t.key); dao.upsertOverride(cur.copy(receiptPath = path)) }
    suspend fun setMerchantOverride(t: TxnEntity, merchant: String?) = editOverride(t.key) { it.copy(merchant = merchant) }

    /** E6: rename/merge — every counterparty that resolved to [from] now shows as [to]. */
    suspend fun renameMerchant(from: String, to: String, isPerson: Boolean = false) {
        val txns = dao.allTxns().filter { (it.merchant ?: it.person) == from }
        val raws = txns.mapNotNull { it.counterpartyRaw?.lowercase() }.toSet() + from.lowercase()
        for (r in raws) dao.upsertAlias(AliasEntity(r, to, isPerson))
        scheduleRecompute(100)
    }

    suspend fun markPerson(name: String, isPerson: Boolean) = renameMerchant(name, name, isPerson)

    suspend fun ignoreRaw(rawId: Long) {
        dao.raw(rawId)?.let { dao.updateRaw(it.copy(ignored = true, needsReview = false)) }
        dao.deleteTxnForRaw(rawId); scheduleRecompute(100)
    }

    suspend fun confirmRaw(rawId: Long) { dao.raw(rawId)?.let { dao.updateRaw(it.copy(needsReview = false)) } }

    /** A8: manual and cash entries. */
    suspend fun addManual(amount: Long, direction: Direction, category: String, accountKey: String, merchant: String?, note: String?, at: Long): Long {
        val key = "manual:" + UUID.randomUUID()
        val acct = dao.account(accountKey)
        val type = acct?.type ?: if (accountKey == "cash") AccountType.CASH.name else AccountType.SAVINGS.name
        if (accountKey == "cash" && acct == null) dao.insertAccount(AccountEntity("cash", null, null, AccountType.CASH.name, "Cash", true, firstSeen = at, lastSeen = at))
        val id = dao.insertTxn(TxnEntity(rawId = null, key = key, source = Source.MANUAL.name, sender = "manual", institution = acct?.institution,
            accountKey = accountKey, accountType = type, direction = direction.name, amount = amount, at = at,
            channel = if (accountKey == "cash") Channel.CASH.name else Channel.OTHER.name, counterpartyRaw = merchant, refNo = null,
            msgType = if (direction == Direction.DEBIT) MsgType.DEBIT.name else MsgType.CREDIT.name, balanceAfter = null,
            body = listOfNotNull(merchant, note).joinToString(" · "), confidence = 1f, parserId = "manual"))
        dao.upsertOverride(OverrideEntity(key, category = category, note = note))
        scheduleRecompute(100)
        return id
    }

    suspend fun deleteManual(t: TxnEntity) { if (t.source == Source.MANUAL.name) { dao.deleteTxn(t.id); scheduleRecompute(100) } }

    suspend fun updateAccount(a: AccountEntity) { dao.upsertAccount(a); scheduleRecompute(100) }

    // ------------------------------------------------------------------------------- read models
    fun accountLabel(key: String?, accounts: Map<String, AccountEntity>): String {
        if (key == null) return "Unknown account"
        val a = accounts[key]
        a?.displayName?.let { return it }
        if (key == "cash") return "Cash"
        if (key == "upilite") return "UPI Lite"
        val inst = a?.institution ?: key.substringBefore(':')
        val last = key.substringAfter(':', "")
        val kind = when (a?.type) { AccountType.CREDIT_CARD.name -> "Card"; AccountType.WALLET.name -> "Wallet"; else -> "A/c" }
        return "$inst $kind ••$last"
    }

    fun factsFlow(): Flow<List<Fact>> = factsState

    // Shared, always-warm streams: every screen reads the same in-memory lists, so tabs open instantly.
    private val shareScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    val txnsState: kotlinx.coroutines.flow.StateFlow<List<TxnEntity>> by lazy {
        dao.txnsFlow().flowOn(Dispatchers.IO).stateIn(shareScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())
    }
    val accountsState: kotlinx.coroutines.flow.StateFlow<List<AccountEntity>> by lazy {
        dao.accountsFlow().flowOn(Dispatchers.IO).stateIn(shareScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())
    }
    val factsState: kotlinx.coroutines.flow.StateFlow<List<Fact>> by lazy {
        combine(txnsState, accountsState) { txns, accts ->
            val am = accts.associateBy { it.accountKey }
            txns.map { it.toFact(accountLabel(it.accountKey, am)) }
        }.flowOn(Dispatchers.Default).stateIn(shareScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())
    }

    /**
     * One-tap tagging (Axio style): Spend + category, Not a spend (transfer / self / card bill / investment / refund / cash / ignore),
     * or Income + type. With [remember], every past and future payment to/from the same payee gets the same tag.
     */
    /** Same tag on many transactions; one recompute at the end. */
    suspend fun applyTagMany(list: List<TxnEntity>, flow: FlowType, category: String) {
        for (t in list) editOverride(t.key) { it.copy(flow = if (flow == FlowType.EXCLUDED) null else flow.name, category = category, excluded = flow == FlowType.EXCLUDED) }
        scheduleRecompute(60)
    }

    suspend fun applyTag(t: TxnEntity, flow: FlowType, category: String, remember: Boolean) {
        editOverride(t.key) { it.copy(flow = if (flow == FlowType.EXCLUDED) null else flow.name, category = category, excluded = flow == FlowType.EXCLUDED) }
        val who = t.merchant ?: t.person
        if (remember && who != null) rememberForPayee(who, t.direction, category, flow)
        scheduleRecompute(60)
    }

    suspend fun facts(): List<Fact> = withContext(Dispatchers.IO) {
        val am = dao.allAccounts().associateBy { it.accountKey }
        dao.allTxns().map { it.toFact(accountLabel(it.accountKey, am)) }
    }
}

// ------------------------------------------------------------------------------- mapping
fun LedgerTxn.toEntity(rawId: Long?, parserId: String) = TxnEntity(
    rawId = rawId, key = key, source = source.name, sender = sender, institution = institution, accountKey = accountKey,
    accountType = accountType.name, direction = direction.name, amount = amount, at = at, dateOnly = dateOnly, channel = channel.name,
    counterpartyRaw = counterpartyRaw, refNo = refNo, msgType = msgType.name, balanceAfter = balanceAfter, body = body,
    confidence = confidence, parserId = parserId, importBatch = importBatch,
)

fun TxnEntity.toLedger(resolvedAccount: String?, accountTypeOverride: String?) = LedgerTxn(
    id = id, key = key, source = runCatching { Source.valueOf(source) }.getOrDefault(Source.SMS), sender = sender, institution = institution,
    accountKey = resolvedAccount, accountType = runCatching { AccountType.valueOf(accountTypeOverride ?: accountType) }.getOrDefault(AccountType.UNKNOWN),
    direction = Direction.valueOf(direction), amount = amount, at = at, dateOnly = dateOnly,
    channel = runCatching { Channel.valueOf(channel) }.getOrDefault(Channel.OTHER), counterpartyRaw = counterpartyRaw, refNo = refNo,
    msgType = runCatching { MsgType.valueOf(msgType) }.getOrDefault(MsgType.UNKNOWN), balanceAfter = balanceAfter, body = body,
    confidence = confidence, importBatch = importBatch,
)

fun TxnEntity.toFact(accountName: String) = Fact(
    id = id, at = at, amount = amount, direction = Direction.valueOf(direction),
    flow = runCatching { FlowType.valueOf(flow) }.getOrDefault(FlowType.EXPENSE), category = category, merchant = merchant, person = person,
    account = accountName, channel = runCatching { Channel.valueOf(channel) }.getOrDefault(Channel.OTHER), countsAsSpend = countsAsSpend,
    isLive = live, tags = tags.split(',').filter { it.isNotBlank() },
)

fun OverrideEntity.toCore() = TxnOverride(key, category, flow?.let { runCatching { FlowType.valueOf(it) }.getOrNull() }, merchant, excluded,
    tags.split(',').filter { it.isNotBlank() }, note)
