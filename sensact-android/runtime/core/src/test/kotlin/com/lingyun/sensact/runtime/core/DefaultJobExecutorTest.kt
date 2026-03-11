package com.lingyun.sensact.runtime.core

import com.lingyun.sensact.runtime.capability.AvailabilityResult
import com.lingyun.sensact.runtime.capability.CapabilityContext
import com.lingyun.sensact.runtime.capability.CapabilityDescriptor
import com.lingyun.sensact.runtime.capability.CapabilityExecutionResult
import com.lingyun.sensact.runtime.capability.CapabilityHandler
import com.lingyun.sensact.runtime.capability.CapabilityRegistry
import com.lingyun.sensact.runtime.capability.LocalArtifact
import com.lingyun.sensact.runtime.capability.ValidationResult
import com.lingyun.sensact.runtime.data.JobRepository
import com.lingyun.sensact.runtime.data.JobWriteResult
import com.lingyun.sensact.runtime.data.RuntimeDeviceJob
import com.lingyun.sensact.runtime.data.UploadedArtifact
import com.lingyun.sensact.runtime.diagnostics.RuntimeDiagnostics
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultJobExecutorTest {

    @Test
    fun `blocked capability writes normalized permission_denied result`() = runTest {
        val jobRepository = FakeJobRepository()
        val artifactPipeline = FakeArtifactPipeline()
        val diagnostics = RuntimeDiagnostics()
        val executor = DefaultJobExecutor(
            capabilityRegistry = FakeCapabilityRegistry(
                FakeCapabilityHandler(
                    capabilityKey = "vision.camera_capture",
                    availability = AvailabilityResult.Blocked("camera_permission_denied"),
                ),
            ),
            jobRepository = jobRepository,
            artifactPipeline = artifactPipeline,
            diagnostics = diagnostics,
        )

        executor.execute(
            RuntimeDeviceJob(
                id = "job-1",
                userId = "user-1",
                deviceId = "device-1",
                capabilityKey = "vision.camera_capture",
                status = "queued",
                inputPayload = buildJsonObject {},
                createdAt = null,
            ),
        )

        assertEquals(listOf("running", "failed"), jobRepository.statuses)
        assertEquals(1, jobRepository.results.size)
        assertEquals("error", jobRepository.results.single().resultType)
        assertEquals("permission_denied", jobRepository.results.single().structuredPayload?.get("error_code")?.jsonPrimitive?.toString()?.trim('"'))
        assertTrue(artifactPipeline.calls.isEmpty())
    }

    @Test
    fun `successful artifact execution completes job through artifact pipeline`() = runTest {
        val tempFile = File.createTempFile("camera-test", ".jpg").apply { writeText("image") }
        val jobRepository = FakeJobRepository()
        val artifactPipeline = FakeArtifactPipeline(
            pipelineResult = ArtifactPipelineResult(
                jobWriteResult = JobWriteResult(
                    resultType = "artifact",
                    structuredPayload = buildJsonObject { put("artifact_count", 1) },
                    summaryText = "Uploaded 1 artifact.",
                ),
                uploadedArtifacts = listOf(
                    UploadedArtifact(
                        artifactId = "artifact-1",
                        artifactType = "image",
                        mimeType = "image/jpeg",
                        storageBucket = "sensact-images",
                        storagePath = "user/device/job/capture.jpg",
                        metadata = buildJsonObject {},
                        byteSize = tempFile.length(),
                    ),
                ),
            ),
        )
        val executor = DefaultJobExecutor(
            capabilityRegistry = FakeCapabilityRegistry(
                FakeCapabilityHandler(
                    capabilityKey = "vision.camera_capture",
                    executionResult = CapabilityExecutionResult(
                        resultType = "artifact",
                        structuredResult = buildJsonObject { put("width", 1280) },
                        summary = "Captured one photo.",
                        artifacts = listOf(
                            LocalArtifact(
                                type = "image",
                                mimeType = "image/jpeg",
                                file = tempFile,
                            ),
                        ),
                    ),
                ),
            ),
            jobRepository = jobRepository,
            artifactPipeline = artifactPipeline,
            diagnostics = RuntimeDiagnostics(),
        )

        executor.execute(
            RuntimeDeviceJob(
                id = "job-2",
                userId = "user-1",
                deviceId = "device-1",
                capabilityKey = "vision.camera_capture",
                status = "queued",
                inputPayload = buildJsonObject {},
                createdAt = null,
            ),
        )

        assertEquals(listOf("running", "completed"), jobRepository.statuses)
        assertEquals(1, artifactPipeline.calls.size)
        assertEquals("artifact", jobRepository.results.single().resultType)
        assertEquals("Uploaded 1 artifact.", jobRepository.results.single().summaryText)
    }
}

private class FakeCapabilityRegistry(
    private val handler: CapabilityHandler,
) : CapabilityRegistry {
    override fun handlerFor(capabilityKey: String): CapabilityHandler? =
        handler.takeIf { it.descriptor.capabilityKey == capabilityKey }

    override fun handlers(): List<CapabilityHandler> = listOf(handler)
}

private class FakeCapabilityHandler(
    capabilityKey: String,
    private val availability: AvailabilityResult = AvailabilityResult.Available,
    private val validation: ValidationResult = ValidationResult(true),
    private val executionResult: CapabilityExecutionResult = CapabilityExecutionResult(
        resultType = "structured",
        summary = "ok",
    ),
) : CapabilityHandler {
    override val descriptor: CapabilityDescriptor = CapabilityDescriptor(
        capabilityKey = capabilityKey,
        category = "test",
        name = capabilityKey,
        version = "v1",
        riskLevel = "low",
        inputSchema = buildJsonObject {},
        outputSchema = buildJsonObject {},
        artifactTypes = emptyList(),
        supportsStream = false,
    )

    override suspend fun checkAvailability(): AvailabilityResult = availability

    override suspend fun validateInput(input: JsonObject): ValidationResult = validation

    override suspend fun execute(input: JsonObject, context: CapabilityContext): CapabilityExecutionResult = executionResult
}

private class FakeJobRepository : JobRepository {
    val statuses = mutableListOf<String>()
    val results = mutableListOf<JobWriteResult>()

    override fun observeQueuedJobs(deviceId: String): Flow<RuntimeDeviceJob> = emptyFlow()

    override suspend fun getJob(jobId: String, userId: String): RuntimeDeviceJob? = null

    override suspend fun updateJobStatus(jobId: String, userId: String, status: String, startedAt: String?, completedAt: String?) {
        statuses += status
    }

    override suspend fun upsertAttempt(
        jobId: String,
        deviceId: String,
        userId: String,
        attemptNo: Int,
        status: String,
        errorCode: String?,
        errorMessage: String?,
    ) = Unit

    override suspend fun insertJobEvent(jobId: String, deviceId: String, eventType: String, payload: JsonObject) = Unit

    override suspend fun insertJobResult(jobId: String, deviceId: String, userId: String, result: JobWriteResult) {
        results += result
    }

    override suspend fun listRecentJobs(deviceId: String, userId: String): List<RuntimeDeviceJob> = emptyList()
}

private class FakeArtifactPipeline(
    val calls: MutableList<CapabilityExecutionResult> = mutableListOf(),
    private val pipelineResult: ArtifactPipelineResult = ArtifactPipelineResult(
        jobWriteResult = JobWriteResult(
            resultType = "structured",
            structuredPayload = buildJsonObject {},
            summaryText = "ok",
        ),
        uploadedArtifacts = emptyList(),
    ),
) : ArtifactPipeline {
    override suspend fun uploadAndBuildResult(
        job: RuntimeDeviceJob,
        executionResult: CapabilityExecutionResult,
    ): ArtifactPipelineResult {
        calls += executionResult
        return pipelineResult
    }
}
