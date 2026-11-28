package com.deep.expense.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.deep.expense.security.Crypto
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [RawMessageEntity::class, TxnEntity::class, OverrideEntity::class, AccountEntity::class, AliasEntity::class,
        RuleEntity::class, BudgetEntity::class, EventEntity::class, ImportBatchEntity::class, NoticeEntity::class,
        ReminderEntity::class, LocationEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        val M1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE account ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE account ADD COLUMN notExpense INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE account ADD COLUMN notIncome INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE account ADD COLUMN color INTEGER")
                db.execSQL("ALTER TABLE account ADD COLUMN billingDay INTEGER")
                db.execSQL("ALTER TABLE account ADD COLUMN defaultCategory TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS reminder (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL, amount INTEGER, dueDay INTEGER NOT NULL, everyMonths INTEGER NOT NULL, startMonth TEXT NOT NULL, matchText TEXT, category TEXT, color INTEGER, hidden INTEGER NOT NULL, manualPaid TEXT NOT NULL, manualUnpaid TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS txn_location (txnKey TEXT PRIMARY KEY NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, accuracy REAL NOT NULL, at INTEGER NOT NULL)")
            }
        }
        /** K2: SQLCipher, with a random 256-bit passphrase wrapped by an Android Keystore key. */
        fun open(context: Context): AppDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = Crypto.databasePassphrase(context)
            return Room.databaseBuilder(context, AppDatabase::class.java, "ledger.db")
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .addMigrations(M1_2)
                .build()
        }
    }
}
