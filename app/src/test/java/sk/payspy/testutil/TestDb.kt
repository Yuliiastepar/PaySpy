package sk.payspy.testutil

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.SeedCallback
import sk.payspy.data.db.entity.CardEntity
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType

/** In-memory database with the seed callback (tests only allow main-thread queries). */
object TestDb {
    fun create(): PaySpyDatabase {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(ctx, PaySpyDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SeedCallback())
            .build()
    }

    suspend fun categoryId(db: PaySpyDatabase, name: String): Long =
        db.categoryDao().getAll().first { it.name == name }.id

    suspend fun addCard(db: PaySpyDatabase, name: String, currency: Currency, initial: Long = 0): Long =
        db.cardDao().insert(CardEntity(name = name, bank = name, currency = currency, initialBalanceMinor = initial))

    fun notification(
        merchantKey: String = "tesco", amount: Long = 1240, currency: Currency = Currency.EUR,
        receivedAt: Long, title: String? = "Tesco", text: String? = "12,40 €",
    ) = TransactionEntity(
        type = TxType.EXPENSE, source = TxSource.NOTIFICATION, occurredAt = receivedAt,
        receivedAt = receivedAt, createdAt = receivedAt, merchant = title, merchantKey = merchantKey,
        amountMinor = amount, currency = currency, rawTitle = title, rawText = text,
    )
}
