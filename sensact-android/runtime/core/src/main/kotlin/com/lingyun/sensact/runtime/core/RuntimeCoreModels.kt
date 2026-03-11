package com.lingyun.sensact.runtime.core

import com.lingyun.sensact.runtime.data.RuntimeDeviceState
import com.lingyun.sensact.runtime.data.RuntimeSessionState
import kotlinx.coroutines.flow.StateFlow

enum class RuntimePhase {
    IDLE,
    STARTING,
    ACTIVE,
    ERROR,
}

data class RuntimeCoordinatorState(
    val phase: RuntimePhase = RuntimePhase.IDLE,
    val sessionState: RuntimeSessionState = RuntimeSessionState.Initializing,
    val deviceState: RuntimeDeviceState? = null,
    val lastError: String? = null,
)

interface SessionManager {
    val sessionState: StateFlow<RuntimeSessionState>
    suspend fun initialize()
    suspend fun signInWithGoogleIdToken(idToken: String)
    suspend fun signOut()
    fun currentUserIdOrNull(): String?
}

interface DeviceRegistrar {
    val currentDeviceState: StateFlow<RuntimeDeviceState?>
    suspend fun ensureRegistered(runtimeState: String = "idle"): RuntimeDeviceState
    suspend fun syncRuntimeState(runtimeState: String)
    suspend fun markPresence(presenceType: String, payload: Map<String, String> = emptyMap())
    suspend fun refreshDiagnostics()
}

data class ArtifactPipelineResult(
    val jobWriteResult: com.lingyun.sensact.runtime.data.JobWriteResult,
    val uploadedArtifacts: List<com.lingyun.sensact.runtime.data.UploadedArtifact>,
)

interface ArtifactPipeline {
    suspend fun uploadAndBuildResult(
        job: com.lingyun.sensact.runtime.data.RuntimeDeviceJob,
        executionResult: com.lingyun.sensact.runtime.capability.CapabilityExecutionResult,
    ): ArtifactPipelineResult
}

interface JobExecutor {
    suspend fun execute(job: com.lingyun.sensact.runtime.data.RuntimeDeviceJob)
}

interface JobSubscriptionManager {
    fun start(deviceId: String, userId: String)
    fun stop()
}

interface RuntimeCoordinator {
    val state: StateFlow<RuntimeCoordinatorState>
    fun start()
    fun stop()
    suspend fun refresh()
    suspend fun onScreenCaptureAuthorizationChanged()
}
