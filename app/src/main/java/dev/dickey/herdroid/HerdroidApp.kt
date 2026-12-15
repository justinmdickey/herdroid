package dev.dickey.herdroid

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class HerdroidApp : Application() {
    val container: AppContainer by lazy { AppContainer(this, CoroutineScope(SupervisorJob() + Dispatchers.Default)) }

    override fun onCreate() {
        super.onCreate()
        container.start()
    }
}
