package sk.payspy.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.domain.Currency

@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun `S5-02 base currency defaults to EUR and survives a round trip through a reopened store`() = runBlocking {
        val file = File(ctx.cacheDir, "settings-${UUID.randomUUID()}.preferences_pb")
        fun open(scope: CoroutineScope) = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })

        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = open(scope1)
        assertEquals(Currency.EUR, repo.baseCurrency.first())
        repo.setBaseCurrency(Currency.UAH)
        assertEquals(Currency.UAH, repo.baseCurrency.first())
        repo.setBaseCurrency(Currency.EUR)
        assertEquals(Currency.EUR, repo.baseCurrency.first())
        repo.setBaseCurrency(Currency.UAH)
        scope1.coroutineContext[Job]!!.cancelAndJoin()

        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        assertEquals(Currency.UAH, open(scope2).baseCurrency.first())
        scope2.cancel()
    }
}
