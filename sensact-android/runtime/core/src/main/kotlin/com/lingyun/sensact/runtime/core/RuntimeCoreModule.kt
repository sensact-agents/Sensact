package com.lingyun.sensact.runtime.core

import com.lingyun.sensact.runtime.diagnostics.RuntimeDiagnostics
import org.koin.dsl.module

val runtimeCoreModule = module {
    single { RuntimeDiagnostics() }

    single<SessionManager> { DefaultSessionManager(get()) }
    single<DeviceRegistrar> {
        DefaultDeviceRegistrar(
            config = get(),
            installationStore = get(),
            deviceRepository = get(),
            capabilityRepository = get(),
            capabilityRegistry = get(),
            permissionMonitor = get(),
            sessionManager = get(),
            jobRepository = get(),
            diagnostics = get(),
        )
    }
    single<ArtifactPipeline> { DefaultArtifactPipeline(get()) }
    single<JobExecutor> {
        DefaultJobExecutor(
            capabilityRegistry = get(),
            jobRepository = get(),
            artifactPipeline = get(),
            diagnostics = get(),
        )
    }
    single<JobSubscriptionManager> { DefaultJobSubscriptionManager(get(), get()) }
    single<RuntimeCoordinator> {
        DefaultRuntimeCoordinator(
            config = get(),
            sessionManager = get(),
            deviceRegistrar = get(),
            jobSubscriptionManager = get(),
            diagnostics = get(),
        )
    }
}
