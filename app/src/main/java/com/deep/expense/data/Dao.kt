package com.deep.expense.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // ---- raw vault
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertRaw(r: RawMessageEntity): Long
    @Update suspend fun updateRaw(r: RawMessageEntity)
    @Query("SELECT * FROM raw_message WHERE id = :id") suspend fun raw(id: Long): RawMessageEntity?
    @Query("SELECT * FROM raw_message WHERE source IN ('SMS','NOTIFICATION','SHARE') ORDER BY receivedAt") suspend fun reparseableRaw(): List<RawMessageEntity>
    @Query("SELECT * FROM raw_message") suspend fun allRaw(): List<RawMessageEntity>
    @Query("SELECT sender, body, receivedAt FROM raw_message WHERE body IS NOT NULL AND source = 'SMS'") suspend fun censusInput(): List<CensusInput>
    @Query("SELECT * FROM raw_message WHERE needsReview = 1 AND ignored = 0 ORDER BY receivedAt DESC") fun reviewFlow(): Flow<List<RawMessageEntity>>
    @Query("SELECT COUNT(*) FROM raw_message WHERE needsReview = 1 AND ignored = 0") fun reviewCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM raw_message") fun rawCount(): Flow<Int>
    @Query("DELETE FROM raw_message WHERE importBatch = :batch") suspend fun deleteRawBatch(batch: Long)

    // ---- txns
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTxn(t: TxnEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTxn(t: TxnEntity): Long
    @Update suspend fun updateTxns(t: List<TxnEntity>)
    @Query("SELECT * FROM txn") suspend fun allTxns(): List<TxnEntity>
    @Query("SELECT * FROM txn ORDER BY at DESC") fun txnsFlow(): Flow<List<TxnEntity>>
    @Query("SELECT * FROM txn WHERE id = :id") fun txnFlow(id: Long): Flow<TxnEntity?>
    @Query("SELECT * FROM txn WHERE id = :id") suspend fun txn(id: Long): TxnEntity?
    @Query("SELECT * FROM txn WHERE rawId = :rawId") suspend fun txnByRaw(rawId: Long): TxnEntity?
    @Query("SELECT * FROM txn WHERE key = :key") suspend fun txnByKey(key: String): TxnEntity?
    @Query("DELETE FROM txn WHERE importBatch = :batch") suspend fun deleteTxnBatch(batch: Long)
    @Query("DELETE FROM txn WHERE id = :id") suspend fun deleteTxn(id: Long)
    @Query("DELETE FROM txn WHERE rawId = :rawId") suspend fun deleteTxnForRaw(rawId: Long)
    @Query("SELECT * FROM txn WHERE source IN ('IMPORT','MANUAL')") suspend fun importedAndManualTxns(): List<TxnEntity>

    // ---- overrides
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertOverride(o: OverrideEntity)
    @Query("SELECT * FROM txn_override WHERE key = :key") suspend fun override(key: String): OverrideEntity?
    @Query("SELECT * FROM txn_override WHERE key = :key") fun overrideFlow(key: String): Flow<OverrideEntity?>
    @Query("SELECT * FROM txn_override") suspend fun allOverrides(): List<OverrideEntity>

    // ---- accounts
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAccount(a: AccountEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAccount(a: AccountEntity)
    @Query("SELECT * FROM account ORDER BY lastSeen DESC") fun accountsFlow(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM account") suspend fun allAccounts(): List<AccountEntity>
    @Query("SELECT * FROM account WHERE accountKey = :key") suspend fun account(key: String): AccountEntity?

    // ---- aliases, rules, budgets, events
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAlias(a: AliasEntity)
    @Query("DELETE FROM alias WHERE raw = :raw") suspend fun deleteAlias(raw: String)
    @Query("SELECT * FROM alias") suspend fun allAliases(): List<AliasEntity>
    @Query("SELECT * FROM alias") fun aliasesFlow(): Flow<List<AliasEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRule(r: RuleEntity): Long
    @Query("DELETE FROM rule WHERE id = :id") suspend fun deleteRule(id: Long)
    @Query("SELECT * FROM rule ORDER BY sortOrder, id") suspend fun allRules(): List<RuleEntity>
    @Query("SELECT * FROM rule ORDER BY sortOrder, id") fun rulesFlow(): Flow<List<RuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertBudget(b: BudgetEntity)
    @Query("DELETE FROM budget WHERE category = :c") suspend fun deleteBudget(c: String)
    @Query("SELECT * FROM budget") fun budgetsFlow(): Flow<List<BudgetEntity>>
    @Query("SELECT * FROM budget") suspend fun allBudgets(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertEvent(e: EventEntity): Long
    @Query("DELETE FROM event WHERE id = :id") suspend fun deleteEvent(id: Long)
    @Query("SELECT * FROM event ORDER BY fromAt DESC") fun eventsFlow(): Flow<List<EventEntity>>
    @Query("SELECT * FROM event") suspend fun allEvents(): List<EventEntity>

    // ---- imports
    @Insert suspend fun insertBatch(b: ImportBatchEntity): Long
    @Update suspend fun updateBatch(b: ImportBatchEntity)
    @Query("SELECT * FROM import_batch ORDER BY createdAt DESC") fun batchesFlow(): Flow<List<ImportBatchEntity>>
    @Query("SELECT * FROM import_batch") suspend fun allBatches(): List<ImportBatchEntity>
    @Query("SELECT * FROM import_batch WHERE id = :id") suspend fun batch(id: Long): ImportBatchEntity?

    // ---- notices
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertNotice(n: NoticeEntity)
    @Query("DELETE FROM notice WHERE rawId = :rawId") suspend fun deleteNoticeForRaw(rawId: Long)
    @Query("SELECT * FROM notice ORDER BY at DESC") fun noticesFlow(): Flow<List<NoticeEntity>>
    @Query("SELECT * FROM notice") suspend fun allNotices(): List<NoticeEntity>

    // ---- reminders (Bills tab)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReminder(r: ReminderEntity): Long
    @Query("DELETE FROM reminder WHERE id = :id") suspend fun deleteReminder(id: Long)
    @Query("SELECT * FROM reminder ORDER BY name") fun remindersFlow(): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminder") suspend fun allReminders(): List<ReminderEntity>
    @Query("SELECT * FROM reminder WHERE id = :id") suspend fun reminder(id: Long): ReminderEntity?

    // ---- spend locations (map)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLocation(l: LocationEntity)
    @Query("SELECT * FROM txn_location") fun locationsFlow(): Flow<List<LocationEntity>>

    // ---- missed transactions: money-looking SMS that produced no transaction
    @Query("SELECT * FROM raw_message WHERE source = 'SMS' AND body IS NOT NULL AND ignored = 0 AND financial = 1 AND parsedType IN ('UNKNOWN','DEBIT','CREDIT','REFUND') AND id NOT IN (SELECT rawId FROM txn WHERE rawId IS NOT NULL) ORDER BY receivedAt DESC LIMIT 300")
    fun missedFlow(): Flow<List<RawMessageEntity>>
    @Query("SELECT * FROM raw_message WHERE source = 'SMS' AND body IS NOT NULL AND (body LIKE '%' || :q || '%' OR sender LIKE '%' || :q || '%') ORDER BY receivedAt DESC LIMIT 200")
    suspend fun searchRaw(q: String): List<RawMessageEntity>

    // ---- data window (FY start)
    @Query("DELETE FROM raw_message WHERE receivedAt < :before") suspend fun purgeRawBefore(before: Long): Int
    @Query("DELETE FROM txn WHERE at < :before") suspend fun purgeTxnBefore(before: Long): Int
    @Query("DELETE FROM notice WHERE at < :before") suspend fun purgeNoticeBefore(before: Long): Int

    // ---- restore
    @Query("DELETE FROM raw_message") suspend fun clearRaw()
    @Query("DELETE FROM txn") suspend fun clearTxn()
    @Query("DELETE FROM txn_override") suspend fun clearOverrides()
    @Query("DELETE FROM account") suspend fun clearAccounts()
    @Query("DELETE FROM alias") suspend fun clearAliases()
    @Query("DELETE FROM rule") suspend fun clearRules()
    @Query("DELETE FROM budget") suspend fun clearBudgets()
    @Query("DELETE FROM event") suspend fun clearEvents()
    @Query("DELETE FROM import_batch") suspend fun clearBatches()
    @Query("DELETE FROM notice") suspend fun clearNotices()
    @Query("DELETE FROM reminder") suspend fun clearReminders()
    @Query("DELETE FROM txn_location") suspend fun clearLocations()

    @Transaction
    suspend fun clearAll() {
        clearRaw(); clearTxn(); clearOverrides(); clearAccounts(); clearAliases(); clearRules(); clearBudgets(); clearEvents(); clearBatches(); clearNotices(); clearReminders(); clearLocations()
    }
}

data class CensusInput(val sender: String, val body: String, val receivedAt: Long)
