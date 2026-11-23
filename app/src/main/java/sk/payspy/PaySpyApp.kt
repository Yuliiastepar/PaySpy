package sk.payspy

import android.app.Application
import androidx.work.Configuration

/**
 * Implements [Configuration.Provider]: the androidx.startup WorkManagerInitializer is removed in the manifest,
 * so WorkManager initialises on demand from this configuration.
 */
open class PaySpyApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        container.rateRepository.schedulePeriodic()
    }

    /** Overridden by the test Application to inject a fake rate source (no real network in tests). */
    protected open fun createContainer(): AppContainer = AppContainer(this)
}
