package com.lingyun.app.sensact

import android.app.Application
import com.lingyun.app.sensact.runtime.appModule
import com.lingyun.sensact.runtime.capability.runtimeCapabilityModule
import com.lingyun.sensact.runtime.core.runtimeCoreModule
import com.lingyun.sensact.runtime.data.runtimeDataModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class SensactApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@SensactApplication)
            modules(
                appModule,
                runtimeDataModule,
                runtimeCapabilityModule,
                runtimeCoreModule,
            )
        }
    }
}
