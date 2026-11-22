package sk.payspy.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import sk.payspy.data.db.dao.CardDao
import sk.payspy.data.db.dao.CategoryDao
import sk.payspy.data.db.dao.ExchangeRateDao
import sk.payspy.data.db.dao.MerchantRuleDao
import sk.payspy.data.db.dao.TransactionDao
import sk.payspy.data.db.entity.CardEntity
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.data.db.entity.ExchangeRateEntity
import sk.payspy.data.db.entity.MerchantRuleEntity
import sk.payspy.data.db.entity.TransactionEntity

/** fallbackToDestructiveMigration is forbidden (4.8): any schema change needs a Migration. */
@Database(
    entities = [
        CardEntity::class, CategoryEntity::class, MerchantRuleEntity::class,
        TransactionEntity::class, ExchangeRateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PaySpyDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun transactionDao(): TransactionDao
    abstract fun exchangeRateDao(): ExchangeRateDao

    companion object {
        const val NAME = "payspy.db"

        fun create(context: Context): PaySpyDatabase =
            Room.databaseBuilder(context.applicationContext, PaySpyDatabase::class.java, NAME)
                .addCallback(SeedCallback())
                .build()
    }
}
