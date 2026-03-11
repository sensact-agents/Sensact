package com.lingyun.app.sensact.runtime

import com.lingyun.app.sensact.BuildConfig
import com.lingyun.app.sensact.MainViewModel
import com.lingyun.sensact.runtime.capability.InMemoryRuntimeActivityProvider
import com.lingyun.sensact.runtime.capability.RuntimeActivityProvider
import com.lingyun.sensact.runtime.data.SensactRuntimeConfig
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

val appModule = module {
    single {
        SensactRuntimeConfig(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseAnonKey = BuildConfig.SUPABASE_ANON_KEY,
            googleWebClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID,
            heartbeatIntervalMs = BuildConfig.HEARTBEAT_INTERVAL_MS,
            imageBucket = BuildConfig.IMAGE_ARTIFACT_BUCKET,
            appVersion = BuildConfig.VERSION_NAME,
            runtimeVersion = "android-v1",
        )
    }

    single { InMemoryRuntimeActivityProvider() } bind RuntimeActivityProvider::class

    viewModel {
        MainViewModel(
            config = get(),
            sessionManager = get(),
            runtimeCoordinator = get(),
            permissionMonitor = get(),
            screenCaptureAuthorizationStore = get(),
            diagnostics = get(),
        )
    }
}
