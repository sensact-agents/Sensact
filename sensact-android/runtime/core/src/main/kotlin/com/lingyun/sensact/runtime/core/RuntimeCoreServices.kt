package com.lingyun.sensact.runtime.core

import android.os.Build
import com.lingyun.sensact.runtime.capability.AvailabilityResult
import com.lingyun.sensact.runtime.capability.CapabilityExecutionResult
import com.lingyun.sensact.runtime.capability.CapabilityRegistry
import com.lingyun.sensact.runtime.capability.PermissionMonitor
import com.lingyun.sensact.runtime.data.AuthRepository
import com.lingyun.sensact.runtime.data.CapabilityAvailabilityPayload
import com.lingyun.sensact.runtime.data.CapabilityRegistrationPayload
import com.lingyun.sensact.runtime.data.CapabilityRepository
import com.lingyun.sensact.runtime.data.DeviceInstallation
import com.lingyun.sensact.runtime.data.DeviceInstallationStore
import com.lingyun.sensact.runtime.data.DevicePermissionStatus
import com.lingyun.sensact.runtime.data.DeviceRepository
import com.lingyun.sensact.runtime.data.DeviceSnapshotPayload
import com.lingyun.sensact.runtime.data.JobRepository
import com.lingyun.sensact.runtime.data.JobWriteResult
import com.lingyun.sensact.runtime.data.RuntimeDeviceJob
import com.lingyun.sensact.runtime.data.RuntimeDeviceState
import com.lingyun.sensact.runtime.data.RuntimeSessionState
import com.lingyun.sensact.runtime.data.SensactRuntimeConfig
import com.lingyun.sensact.runtime.diagnostics.RecentJobSummary
import com.lingyun.sensact.runtime.diagnostics.RuntimeDiagnostics
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object JobFailureCodes {
    const val PERMISSION_DENIED = "permission_denied"
    const val INVALID_INPUT = "invalid_input"
    const val EXECUTION_FAILED = "execution_failed"
    const val ARTIFACT_UPLOAD_FAILED = "artifact_upload_failed"
}

class DefaultSessionManager(
    private val authRepository: AuthRepository,
) : SessionManager {

    override val sessionState: StateFlow<RuntimeSessionState> = authRepository.sessionState

    override suspend fun initialize() {
        authRepository.initialize()
    }

    override suspend fun signInWithGoogleIdToken(idToken: String) {
        authRepository.signInWithGoogleIdToken(idToken = idToken)
    }

    override suspend fun signOut() {
        authRepository.signOut()
    }

    override fun currentUserIdOrNull(): String? = authRepository.currentUserIdOrNull()
}

class DefaultDeviceRegistrar(
    private val config: SensactRuntimeConfig,
    private val installationStore: DeviceInstallationStore,
    private val deviceRepository: DeviceRepository,
    private val capabilityRepository: CapabilityRepository,
    private val capabilityRegistry: CapabilityRegistry,
    private val permissionMonitor: PermissionMonitor,
    private val sessionManager: SessionManager,
    private val jobRepository: JobRepository,
    private val diagnostics: RuntimeDiagnostics,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DeviceRegistrar {

    private val mutableDeviceState = MutableStateFlow<RuntimeDeviceState?>(null)
    override val currentDeviceState: StateFlow<RuntimeDeviceState?> = mutableDeviceState.asStateFlow()

    override suspend fun ensureRegistered(runtimeState: String): RuntimeDeviceState {
        val userId = requireNotNull(sessionManager.currentUserIdOrNull()) {
            "Cannot register device without an authenticated user."
        }
        permissionMonitor.refresh()
        val installation = buildInstallation()
        val registered = deviceRepository.registerOrUpdate(installation, userId)
        mutableDeviceState.value = registered
        pushPermissionsAndCapabilities(registered.deviceId, userId)
        pushSnapshot(registered.deviceId, userId, runtimeState)
        markPresence("online", mapOf("runtime_state" to runtimeState))
        refreshDiagnostics()
        return registered
    }

    override suspend fun syncRuntimeState(runtimeState: String) {
        val deviceState = ensureRegistered(runtimeState)
        pushSnapshot(deviceState.deviceId, deviceState.userId, runtimeState)
        markPresence("heartbeat", mapOf("runtime_state" to runtimeState))
        refreshDiagnostics()
    }

    override suspend fun markPresence(presenceType: String, payload: Map<String, String>) {
        val deviceState = currentDeviceState.value ?: return
        deviceRepository.insertPresence(
            deviceId = deviceState.deviceId,
            userId = deviceState.userId,
            presenceType = presenceType,
            payload = payload,
        )
    }

    override suspend fun refreshDiagnostics() {
        val deviceState = currentDeviceState.value ?: return
        val permissions = permissionStatuses()
        diagnostics.updatePermissionSummary(permissions.associate { it.permissionName to it.status })
        val availability = capabilityAvailabilityPayloads()
        diagnostics.updateCapabilityAvailability(availability.associate { it.capabilityKey to it.availability })
        val recentJobs = jobRepository.listRecentJobs(deviceState.deviceId, deviceState.userId).map {
            RecentJobSummary(
                jobId = it.id,
                capabilityKey = it.capabilityKey,
                status = it.status,
                summary = null,
            )
        }
        diagnostics.replaceRecentJobs(recentJobs)
    }

    private suspend fun pushPermissionsAndCapabilities(deviceId: String, userId: String) {
        val permissions = permissionStatuses()
        deviceRepository.updatePermissions(deviceId = deviceId, userId = userId, permissions = permissions)
        capabilityRepository.syncCapabilities(
            deviceId = deviceId,
            userId = userId,
            registrations = capabilityRegistry.handlers().map { handler ->
                handler.descriptor.toRegistrationPayload()
            },
            availability = capabilityAvailabilityPayloads(),
        )
    }

    private suspend fun pushSnapshot(deviceId: String, userId: String, runtimeState: String) {
        val permissionState = permissionMonitor.currentState()
        val blockedCapabilities = capabilityRegistry.handlers()
            .mapNotNull { handler -> permissionMonitor.blockedReasonFor(handler.descriptor.capabilityKey)?.let { handler.descriptor.capabilityKey } }
        deviceRepository.insertSnapshot(
            deviceId = deviceId,
            userId = userId,
            snapshot = DeviceSnapshotPayload(
                online = true,
                batteryLevel = null,
                networkType = null,
                permissionSummary = mapOf(
                    "camera" to permissionStatus(permissionState.cameraGranted),
                    "contacts" to permissionStatus(permissionState.contactsGranted),
                    "screen_capture" to permissionStatus(permissionState.screenCaptureAuthorized),
                ),
                blockedCapabilities = blockedCapabilities,
                currentRuntimeState = runtimeState,
            ),
        )
    }

    private suspend fun buildInstallation(): DeviceInstallation {
        val deviceId = installationStore.getOrCreateDeviceId()
        val deviceName = buildString {
            append(Build.MANUFACTURER.orEmpty().ifBlank { "Android" })
            append(" ")
            append(Build.MODEL.orEmpty().ifBlank { "Device" })
        }.trim()
        return DeviceInstallation(
            deviceId = deviceId,
            deviceName = deviceName,
            deviceModel = Build.MODEL.orEmpty().ifBlank { "Unknown" },
            platformVersion = "${Build.VERSION.RELEASE ?: "unknown"} (${Build.VERSION.SDK_INT})",
            appVersion = config.appVersion,
            runtimeVersion = config.runtimeVersion,
        )
    }

    private suspend fun capabilityAvailabilityPayloads(): List<CapabilityAvailabilityPayload> =
        capabilityRegistry.handlers().map { handler ->
            when (val availability = handler.checkAvailability()) {
                AvailabilityResult.Available -> CapabilityAvailabilityPayload(
                    capabilityKey = handler.descriptor.capabilityKey,
                    availability = "available",
                    unavailableReason = null,
                )

                is AvailabilityResult.Blocked -> CapabilityAvailabilityPayload(
                    capabilityKey = handler.descriptor.capabilityKey,
                    availability = "blocked",
                    unavailableReason = availability.reason,
                )

                is AvailabilityResult.Unavailable -> CapabilityAvailabilityPayload(
                    capabilityKey = handler.descriptor.capabilityKey,
                    availability = "unavailable",
                    unavailableReason = availability.reason,
                )
            }
        }

    private fun permissionStatuses(): List<DevicePermissionStatus> {
        val state = permissionMonitor.currentState()
        return listOf(
            DevicePermissionStatus(
                permissionName = "camera",
                status = permissionStatus(state.cameraGranted),
                reason = if (state.cameraGranted) null else permissionMonitor.blockedReasonFor("vision.camera_capture"),
            ),
            DevicePermissionStatus(
                permissionName = "contacts",
                status = permissionStatus(state.contactsGranted),
                reason = if (state.contactsGranted) null else permissionMonitor.blockedReasonFor("contacts.find_contact"),
            ),
            DevicePermissionStatus(
                permissionName = "screen_capture",
                status = permissionStatus(state.screenCaptureAuthorized),
                reason = if (state.screenCaptureAuthorized) null else permissionMonitor.blockedReasonFor("device.screen_capture"),
            ),
        )
    }

    private fun permissionStatus(granted: Boolean): String = if (granted) "granted" else "denied"

    private fun com.lingyun.sensact.runtime.capability.CapabilityDescriptor.toRegistrationPayload(): CapabilityRegistrationPayload =
        CapabilityRegistrationPayload(
            capabilityKey = capabilityKey,
            category = category,
            name = name,
            version = version,
            riskLevel = riskLevel,
            inputSchema = inputSchema,
            outputSchema = outputSchema,
            artifactTypes = artifactTypes,
            supportsStream = supportsStream,
        )
}

class DefaultArtifactPipeline(
    private val artifactRepository: com.lingyun.sensact.runtime.data.ArtifactRepository,
) : ArtifactPipeline {

    override suspend fun uploadAndBuildResult(
        job: RuntimeDeviceJob,
        executionResult: CapabilityExecutionResult,
    ): ArtifactPipelineResult {
        val uploadedArtifacts = runCatching {
            executionResult.artifacts.map { artifact ->
                artifactRepository.uploadImageArtifact(
                    userId = job.userId,
                    deviceId = job.deviceId,
                    jobId = job.id,
                    file = artifact.file,
                    mimeType = artifact.mimeType,
                    metadata = buildJsonObject {
                        artifact.metadata.forEach { (key, value) -> put(key, value) }
                    },
                )
            }
        }.getOrElse { error ->
            throw ArtifactPipelineException("Failed to upload artifacts.", error)
        }

        val structuredPayload = buildJsonObject {
            executionResult.structuredResult?.forEach { (key, value) -> put(key, value) }
            put("artifacts", buildJsonArray {
                uploadedArtifacts.forEach { artifact ->
                    add(buildJsonObject {
                        put("artifact_id", artifact.artifactId)
                        put("artifact_type", artifact.artifactType)
                        put("mime_type", artifact.mimeType)
                        put("storage_bucket", artifact.storageBucket)
                        put("storage_path", artifact.storagePath)
                    })
                }
            })
        }

        return ArtifactPipelineResult(
            jobWriteResult = JobWriteResult(
                resultType = executionResult.resultType,
                structuredPayload = structuredPayload,
                summaryText = executionResult.summary,
            ),
            uploadedArtifacts = uploadedArtifacts,
        )
    }
}

class DefaultJobExecutor(
    private val capabilityRegistry: CapabilityRegistry,
    private val jobRepository: JobRepository,
    private val artifactPipeline: ArtifactPipeline,
    private val diagnostics: RuntimeDiagnostics,
) : JobExecutor {

    override suspend fun execute(job: RuntimeDeviceJob) {
        val startedAt = Instant.now().toString()
        jobRepository.updateJobStatus(job.id, job.userId, "running", startedAt = startedAt, completedAt = null)
        jobRepository.upsertAttempt(job.id, job.deviceId, job.userId, attemptNo = 1, status = "running")
        jobRepository.insertJobEvent(job.id, job.deviceId, "started", buildJsonObject {
            put("capability_key", job.capabilityKey)
        })

        val handler = capabilityRegistry.handlerFor(job.capabilityKey)
        if (handler == null) {
            writeFailure(job, JobFailureCodes.EXECUTION_FAILED, "No handler registered for ${job.capabilityKey}.")
            return
        }

        when (val availability = handler.checkAvailability()) {
            AvailabilityResult.Available -> Unit
            is AvailabilityResult.Blocked -> {
                writeFailure(job, JobFailureCodes.PERMISSION_DENIED, availability.reason)
                return
            }

            is AvailabilityResult.Unavailable -> {
                writeFailure(job, JobFailureCodes.EXECUTION_FAILED, availability.reason)
                return
            }
        }

        val validation = handler.validateInput(job.inputPayload)
        if (!validation.isValid) {
            writeFailure(job, JobFailureCodes.INVALID_INPUT, validation.message ?: "Invalid input.")
            return
        }

        runCatching {
            val executionResult = handler.execute(
                input = job.inputPayload,
                context = com.lingyun.sensact.runtime.capability.CapabilityContext(
                    deviceId = job.deviceId,
                    userId = job.userId,
                    jobId = job.id,
                ),
            )
            val pipelineResult = artifactPipeline.uploadAndBuildResult(job, executionResult)
            jobRepository.insertJobResult(job.id, job.deviceId, job.userId, pipelineResult.jobWriteResult)
            jobRepository.upsertAttempt(job.id, job.deviceId, job.userId, attemptNo = 1, status = "completed")
            jobRepository.insertJobEvent(job.id, job.deviceId, "completed", buildJsonObject {
                put("result_type", pipelineResult.jobWriteResult.resultType)
                put("artifact_count", pipelineResult.uploadedArtifacts.size)
            })
            jobRepository.updateJobStatus(job.id, job.userId, "completed", startedAt = startedAt, completedAt = Instant.now().toString())
            diagnostics.upsertRecentJob(
                RecentJobSummary(
                    jobId = job.id,
                    capabilityKey = job.capabilityKey,
                    status = "completed",
                    summary = pipelineResult.jobWriteResult.summaryText,
                ),
            )
        }.onFailure { error ->
            val code = if (error is ArtifactPipelineException) {
                JobFailureCodes.ARTIFACT_UPLOAD_FAILED
            } else {
                JobFailureCodes.EXECUTION_FAILED
            }
            writeFailure(job, code, error.message ?: "Capability execution failed.")
        }
    }

    private suspend fun writeFailure(job: RuntimeDeviceJob, code: String, message: String) {
        val result = JobWriteResult(
            resultType = "error",
            structuredPayload = buildJsonObject {
                put("error_code", code)
                put("error_message", message)
            },
            summaryText = message,
        )
        jobRepository.insertJobResult(job.id, job.deviceId, job.userId, result)
        jobRepository.upsertAttempt(
            jobId = job.id,
            deviceId = job.deviceId,
            userId = job.userId,
            attemptNo = 1,
            status = "failed",
            errorCode = code,
            errorMessage = message,
        )
        jobRepository.insertJobEvent(job.id, job.deviceId, "failed", buildJsonObject {
            put("error_code", code)
            put("error_message", message)
        })
        jobRepository.updateJobStatus(job.id, job.userId, "failed", startedAt = null, completedAt = Instant.now().toString())
        diagnostics.upsertRecentJob(
            RecentJobSummary(
                jobId = job.id,
                capabilityKey = job.capabilityKey,
                status = "failed",
                summary = message,
            ),
        )
    }
}

class ArtifactPipelineException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class DefaultJobSubscriptionManager(
    private val jobRepository: JobRepository,
    private val jobExecutor: JobExecutor,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : JobSubscriptionManager {

    private var collectionJob: Job? = null

    override fun start(deviceId: String, userId: String) {
        stop()
        collectionJob = scope.launch {
            jobRepository.observeQueuedJobs(deviceId).collectLatest { event ->
                val latest = jobRepository.getJob(event.id, userId) ?: return@collectLatest
                if (DeviceJobExecutionPolicy.shouldExecute(
                        DeviceJobRecord(
                            id = latest.id,
                            deviceId = latest.deviceId,
                            capabilityKey = latest.capabilityKey,
                            status = latest.status,
                        ),
                        currentDeviceId = deviceId,
                    )
                ) {
                    jobExecutor.execute(latest)
                }
            }
        }
    }

    override fun stop() {
        collectionJob?.cancel()
        collectionJob = null
    }
}

class DefaultRuntimeCoordinator(
    private val config: SensactRuntimeConfig,
    private val sessionManager: SessionManager,
    private val deviceRegistrar: DeviceRegistrar,
    private val jobSubscriptionManager: JobSubscriptionManager,
    private val diagnostics: RuntimeDiagnostics,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : RuntimeCoordinator {

    private val mutableState = MutableStateFlow(RuntimeCoordinatorState())
    override val state: StateFlow<RuntimeCoordinatorState> = mutableState.asStateFlow()

    private var started = false
    private var heartbeatJob: Job? = null
    private var activeUserId: String? = null

    override fun start() {
        if (started) return
        started = true
        mutableState.value = mutableState.value.copy(phase = RuntimePhase.STARTING)
        scope.launch {
            sessionManager.initialize()
        }
        scope.launch {
            sessionManager.sessionState.collectLatest { sessionState ->
                mutableState.value = mutableState.value.copy(sessionState = sessionState)
                when (sessionState) {
                    is RuntimeSessionState.SignedIn -> {
                        if (activeUserId != sessionState.userId || mutableState.value.deviceState == null) {
                            handleSignedIn(sessionState.userId)
                        }
                    }
                    is RuntimeSessionState.SignedOut -> handleSignedOut()
                    is RuntimeSessionState.Error -> {
                        mutableState.value = mutableState.value.copy(
                            phase = RuntimePhase.ERROR,
                            lastError = sessionState.message,
                        )
                    }

                    RuntimeSessionState.Initializing -> Unit
                }
            }
        }
    }

    override fun stop() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        jobSubscriptionManager.stop()
        started = false
    }

    override suspend fun refresh() {
        deviceRegistrar.syncRuntimeState("idle")
        mutableState.value = mutableState.value.copy(deviceState = deviceRegistrar.currentDeviceState.value)
    }

    override suspend fun onScreenCaptureAuthorizationChanged() {
        refresh()
    }

    private suspend fun handleSignedIn(userId: String) {
        activeUserId = userId
        val deviceState = deviceRegistrar.ensureRegistered("idle")
        mutableState.value = mutableState.value.copy(
            phase = RuntimePhase.ACTIVE,
            deviceState = deviceState,
            lastError = null,
        )
        jobSubscriptionManager.start(deviceState.deviceId, deviceState.userId)
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                delay(config.heartbeatIntervalMs)
                runCatching { deviceRegistrar.syncRuntimeState("idle") }
                    .onFailure { diagnostics.record("Heartbeat failed: ${it.message}", level = "error") }
            }
        }
    }

    private suspend fun handleSignedOut() {
        activeUserId = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        jobSubscriptionManager.stop()
        mutableState.value = RuntimeCoordinatorState(
            phase = RuntimePhase.IDLE,
            sessionState = RuntimeSessionState.SignedOut,
            deviceState = null,
            lastError = null,
        )
    }
}
