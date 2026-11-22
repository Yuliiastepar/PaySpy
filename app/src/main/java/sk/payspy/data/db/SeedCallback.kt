package sk.payspy.data.db

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/** Inserts the default categories (4.3) when the database file is first created. */
class SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        EXPENSE_SEED.forEachIndexed { i, name -> insert(db, name, "EXPENSE", i == 0) }
        INCOME_SEED.forEachIndexed { i, name -> insert(db, name, "INCOME", i == 0) }
    }

    private fun insert(db: SupportSQLiteDatabase, name: String, kind: String, isDefault: Boolean) {
        db.execSQL(
            "INSERT INTO category (name, kind, is_default) VALUES (?, ?, ?)",
            arrayOf<Any>(name, kind, if (isDefault) 1 else 0),
        )
    }

    companion object {
        val EXPENSE_SEED = listOf(
            "Nezaradené", "Potraviny", "Doprava", "Bývanie a účty",
            "Reštaurácie a kaviarne", "Zábava", "Zdravie", "Oblečenie",
        )
        val INCOME_SEED = listOf("Iný príjem", "Štipendium", "Brigáda")
    }
}
