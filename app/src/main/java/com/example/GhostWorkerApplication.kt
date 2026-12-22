package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import com.example.core.worker.GhostNotifier
import com.example.data.repository.GhostRepository

class AppContainer(application: Application) {
    val repository: GhostRepository = GhostRepository.createDefault(application)
}

class GhostWorkerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        GhostNotifier.ensureChannel(this)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::container.isInitialized) {
            container.repository.llmProvider.onMemoryPressure(critical = true)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            container.repository.llmProvider.onMemoryPressure(critical = true)
        }
    }
}
