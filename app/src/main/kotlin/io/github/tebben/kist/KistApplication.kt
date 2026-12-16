package io.github.tebben.kist

import android.app.Application
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.KistRepositoryProvider

/** Application entry holding the single app-scoped [KistContainer]. */
class KistApplication : Application(), KistRepositoryProvider {

    lateinit var container: KistContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = KistContainer(this)
    }

    override fun provideRepository(): KistRepository = container.repository
}
