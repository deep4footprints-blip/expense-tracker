package com.deep.expense.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.deep.expense.security.Crypto
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [RawMessageEntity::class, TxnEntity::class, OverrideEntity::class, AccountEntity::class, AliasEntity::class,
        RuleEntity::class, BudgetEntity::class, EventEntity::class, ImportBatchEntity::class, NoticeEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        /** K2: SQLCipher, with a random 256-bit passphrase wrapped by an Android Keystore key. */
        fun open(context: Context): AppDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = Crypto.databasePassphrase(context)
            return Room.databaseBuilder(context, AppDatabase::class.java, "ledger.db")
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
        }
    }
}
