package com.lingyun.sensact.runtime.data

data class SensactRuntimeConfig(
    val supabaseUrl: String,
    val supabaseAnonKey: String,
    val googleWebClientId: String,
    val heartbeatIntervalMs: Long = 60_000L,
    val imageBucket: String = "sensact-images",
    val appVersion: String = "0.1.0",
    val runtimeVersion: String = "android-v1",
)
