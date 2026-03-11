package com.lingyun.sensact.runtime.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecordOrNull
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.storage.storage
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import io.ktor.http.ContentType

interface JobRepository {
    fun observeQueuedJobs(deviceId: String): Flow<RuntimeDeviceJob>
    suspend fun getJob(jobId: String, userId: String): RuntimeDeviceJob?
    suspend fun updateJobStatus(
        jobId: String,
        userId: String,
        status: String,
        startedAt: String? = null,
        completedAt: String? = null,
    )

    suspend fun upsertAttempt(
        jobId: String,
        deviceId: String,
        userId: String,
        attemptNo: Int,
        status: String,
        errorCode: String? = null,
        errorMessage: String? = null,
    )

    suspend fun insertJobEvent(
        jobId: String,
        deviceId: String,
        eventType: String,
        payload: JsonObject,
    )

    suspend fun insertJobResult(
        jobId: String,
        deviceId: String,
        userId: String,
        result: JobWriteResult,
    )

    suspend fun listRecentJobs(deviceId: String, userId: String): List<RuntimeDeviceJob>
}

interface ArtifactRepository {
    suspend fun uploadImageArtifact(
        userId: String,
        deviceId: String,
        jobId: String,
        file: File,
        mimeType: String,
        metadata: JsonObject,
    ): UploadedArtifact
}

class SupabaseJobRepository(
    private val supabaseClient: SupabaseClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : JobRepository {

    override fun observeQueuedJobs(deviceId: String): Flow<RuntimeDeviceJob> = callbackFlow {
        val channel = supabaseClient.realtime.channel("device-jobs-$deviceId")
        val jobFlow = channel.postgresChangeFlow<PostgresAction>("public") {
            table = "device_jobs"
            filter("device_id", FilterOperator.EQ, deviceId)
        }.mapNotNull { action ->
            when (action) {
                is PostgresAction.Insert -> action.decodeRecordOrNull<DeviceJobRow>()?.toDomain()
                is PostgresAction.Update -> action.decodeRecordOrNull<DeviceJobRow>()?.toDomain()
                else -> null
            }
        }

        val collectionJob = launch(Dispatchers.IO) {
            channel.subscribe(blockUntilSubscribed = true)
            jobFlow.collect { trySend(it) }
        }

        awaitClose {
            collectionJob.cancel()
            launch(Dispatchers.IO) {
                runCatching { channel.unsubscribe() }
                runCatching { supabaseClient.realtime.removeChannel(channel) }
            }
        }
    }

    override suspend fun getJob(jobId: String, userId: String): RuntimeDeviceJob? = withContext(ioDispatcher) {
        supabaseClient.from("device_jobs")
            .select(columns = Columns.list("id, user_id, device_id, capability_key, status, input_payload, created_at")) {
                filter {
                    eq("id", jobId)
                    eq("user_id", userId)
                }
                limit(1L)
            }
            .decodeSingleOrNull<DeviceJobRow>()
            ?.toDomain()
    }

    override suspend fun updateJobStatus(jobId: String, userId: String, status: String, startedAt: String?, completedAt: String?) {
        withContext(ioDispatcher) {
            supabaseClient.from("device_jobs").update(
                DeviceJobUpdateRow(
                    status = status,
                    startedAt = startedAt,
                    completedAt = completedAt,
                ),
            ) {
                filter {
                    eq("id", jobId)
                    eq("user_id", userId)
                }
            }
        }
    }

    override suspend fun upsertAttempt(
        jobId: String,
        deviceId: String,
        userId: String,
        attemptNo: Int,
        status: String,
        errorCode: String?,
        errorMessage: String?,
    ) {
        withContext(ioDispatcher) {
            val existing = supabaseClient.from("job_attempts")
                .select(columns = Columns.list("id")) {
                    filter {
                        eq("job_id", jobId)
                        eq("attempt_no", attemptNo)
                    }
                    limit(1L)
                }
                .decodeSingleOrNull<IdOnlyRow>()

            if (existing == null) {
                supabaseClient.from("job_attempts").insert(
                    JobAttemptInsertRow(
                        jobId = jobId,
                        deviceId = deviceId,
                        attemptNo = attemptNo,
                        status = status,
                        errorCode = errorCode,
                        errorMessage = errorMessage,
                    ),
                )
            } else {
                supabaseClient.from("job_attempts").update(
                    JobAttemptUpdateRow(
                        status = status,
                        finishedAt = Instant.now().toString(),
                        errorCode = errorCode,
                        errorMessage = errorMessage,
                    ),
                ) {
                    filter {
                        eq("id", existing.id)
                    }
                }
            }
        }
    }

    override suspend fun insertJobEvent(jobId: String, deviceId: String, eventType: String, payload: JsonObject) {
        withContext(ioDispatcher) {
            supabaseClient.from("job_events").insert(
                JobEventInsertRow(
                    jobId = jobId,
                    deviceId = deviceId,
                    eventType = eventType,
                    payload = payload,
                ),
            )
        }
    }

    override suspend fun insertJobResult(jobId: String, deviceId: String, userId: String, result: JobWriteResult) {
        withContext(ioDispatcher) {
            supabaseClient.from("job_results").insert(
                JobResultInsertRow(
                    jobId = jobId,
                    deviceId = deviceId,
                    userId = userId,
                    resultType = result.resultType,
                    structuredPayload = result.structuredPayload,
                    summaryText = result.summaryText,
                ),
            )
        }
    }

    override suspend fun listRecentJobs(deviceId: String, userId: String): List<RuntimeDeviceJob> = withContext(ioDispatcher) {
        supabaseClient.from("device_jobs")
            .select(columns = Columns.list("id, user_id, device_id, capability_key, status, input_payload, created_at")) {
                filter {
                    eq("device_id", deviceId)
                    eq("user_id", userId)
                }
                order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                limit(20L)
            }
            .decodeList<DeviceJobRow>()
            .map { it.toDomain() }
    }

    private fun DeviceJobRow.toDomain(): RuntimeDeviceJob = RuntimeDeviceJob(
        id = id,
        userId = userId,
        deviceId = deviceId,
        capabilityKey = capabilityKey,
        status = status,
        inputPayload = inputPayload,
        createdAt = createdAt,
    )
}

class SupabaseArtifactRepository(
    private val supabaseClient: SupabaseClient,
    private val config: SensactRuntimeConfig,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ArtifactRepository {

    override suspend fun uploadImageArtifact(
        userId: String,
        deviceId: String,
        jobId: String,
        file: File,
        mimeType: String,
        metadata: JsonObject,
    ): UploadedArtifact = withContext(ioDispatcher) {
        val path = ArtifactPathBuilder.imagePath(
            userId = userId,
            deviceId = deviceId,
            jobId = jobId,
            extension = file.extension.ifBlank { "jpg" },
        )

        supabaseClient.storage.from(config.imageBucket).upload(path, file.readBytes()) {
            upsert = true
            contentType = ContentType.parse(mimeType)
        }

        val inserted = supabaseClient.from("artifacts")
            .insert(
                ArtifactInsertRow(
                    userId = userId,
                    deviceId = deviceId,
                    jobId = jobId,
                    artifactType = "image",
                    storageBucket = config.imageBucket,
                    storagePath = path,
                    mimeType = mimeType,
                    byteSize = file.length(),
                    metadata = metadata,
                ),
            ) {
                select()
            }
            .decodeSingle<ArtifactRow>()

        UploadedArtifact(
            artifactId = inserted.id,
            artifactType = inserted.artifactType,
            mimeType = inserted.mimeType,
            storageBucket = inserted.storageBucket,
            storagePath = inserted.storagePath,
            metadata = inserted.metadata ?: kotlinx.serialization.json.buildJsonObject {},
            byteSize = inserted.byteSize,
        )
    }
}

@Serializable
private data class DeviceJobUpdateRow(
    val status: String,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
)

@Serializable
private data class JobAttemptInsertRow(
    @SerialName("job_id") val jobId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("attempt_no") val attemptNo: Int,
    @SerialName("started_at") val startedAt: String = Instant.now().toString(),
    val status: String,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("error_message") val errorMessage: String? = null,
)

@Serializable
private data class JobAttemptUpdateRow(
    val status: String,
    @SerialName("finished_at") val finishedAt: String,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("error_message") val errorMessage: String? = null,
)

@Serializable
private data class JobEventInsertRow(
    @SerialName("job_id") val jobId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("event_type") val eventType: String,
    val payload: JsonObject,
)

@Serializable
private data class JobResultInsertRow(
    @SerialName("job_id") val jobId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("result_type") val resultType: String,
    @SerialName("structured_payload") val structuredPayload: JsonObject? = null,
    @SerialName("summary_text") val summaryText: String,
)

@Serializable
private data class ArtifactInsertRow(
    @SerialName("user_id") val userId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("job_id") val jobId: String,
    @SerialName("artifact_type") val artifactType: String,
    @SerialName("storage_bucket") val storageBucket: String,
    @SerialName("storage_path") val storagePath: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("byte_size") val byteSize: Long?,
    val metadata: JsonObject,
)

@Serializable
private data class ArtifactRow(
    val id: String,
    @SerialName("artifact_type") val artifactType: String,
    @SerialName("storage_bucket") val storageBucket: String,
    @SerialName("storage_path") val storagePath: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("byte_size") val byteSize: Long? = null,
    val metadata: JsonObject? = null,
)
