package com.boxkey.vault

import android.app.Application
import com.boxkey.vault.di.AppContainer
import kotlinx.coroutines.launch

class BoxKeyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch { container.vaultManager.initialize() }
    }
}
