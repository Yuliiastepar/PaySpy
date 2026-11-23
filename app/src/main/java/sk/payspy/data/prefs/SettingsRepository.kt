package sk.payspy.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import sk.payspy.domain.Currency

class SettingsRepository(private val dataStore: DataStore<Preferences>) {
    val baseCurrency: Flow<Currency> = dataStore.data.map { prefs ->
        prefs[KEY_BASE]?.let { name -> Currency.entries.firstOrNull { it.name == name } } ?: Currency.EUR
    }

    suspend fun setBaseCurrency(c: Currency) {
        dataStore.edit { it[KEY_BASE] = c.name }
    }

    private companion object {
        val KEY_BASE = stringPreferencesKey("base_currency")
    }
}
