package com.lingyun.sensact.runtime.data

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val runtimeDataModule = module {
    single { DeviceInstallationStore(androidContext()) }
    single { createSensactSupabaseClient(get()) }

    single<AuthRepository> { SupabaseAuthRepository(get()) }
    single<DeviceRepository> { SupabaseDeviceRepository(get()) }
    single<CapabilityRepository> { SupabaseCapabilityRepository(get()) }
    single<JobRepository> { SupabaseJobRepository(get()) }
    single<ArtifactRepository> { SupabaseArtifactRepository(get(), get()) }
}
