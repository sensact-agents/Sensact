package com.lingyun.sensact.runtime.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

interface DeviceRepository {
    suspend fun registerOrUpdate(installation: DeviceInstallation, userId: String): RuntimeDeviceState
    suspend fun updatePermissions(deviceId: String, userId: String, permissions: List<DevicePermissionStatus>)
    suspend fun insertSnapshot(deviceId: String, userId: String, snapshot: DeviceSnapshotPayload)
    suspend fun insertPresence(deviceId: String, userId: String, presenceType: String, payload: Map<String, String> = emptyMap())
}

interface CapabilityRepository {
    suspend fun syncCapabilities(
        deviceId: String,
        userId: String,
        registrations: List<CapabilityRegistrationPayload>,
        availability: List<CapabilityAvailabilityPayload>,
    )
}

class SupabaseDeviceRepository(
    private val supabaseClient: SupabaseClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DeviceRepository {

    override suspend fun registerOrUpdate(installation: DeviceInstallation, userId: String): RuntimeDeviceState = withContext(ioDispatcher) {
        val now = Instant.now().toString()
        val existing = supabaseClient.from("devices")
            .select(columns = Columns.list("id, last_seen_at")) {
                filter {
                    eq("id", installation.deviceId)
                    eq("user_id", userId)
                }
                limit(1L)
            }
            .decodeSingleOrNull<DeviceStateRow>()

        if (existing == null) {
            supabaseClient.from("devices").insert(
                DeviceInsertRow(
                    id = installation.deviceId,
                    userId = userId,
                    platform = "android",
                    platformVersion = installation.platformVersion,
                    appVersion = installation.appVersion,
                    deviceName = installation.deviceName,
                    deviceModel = installation.deviceModel,
                    runtimeVersion = installation.runtimeVersion,
                    status = "active",
                    lastSeenAt = now,
                    metadata = buildJsonObject {
                        put("source", "android_runtime")
                    },
                ),
            )
        } else {
            supabaseClient.from("devices").update(
                DeviceUpdateRow(
                    platformVersion = installation.platformVersion,
                    appVersion = installation.appVersion,
                    deviceName = installation.deviceName,
                    deviceModel = installation.deviceModel,
                    runtimeVersion = installation.runtimeVersion,
                    status = "active",
                    lastSeenAt = now,
                ),
            ) {
                filter {
                    eq("id", installation.deviceId)
                    eq("user_id", userId)
                }
            }
        }

        RuntimeDeviceState(
            deviceId = installation.deviceId,
            userId = userId,
            lastSeenAtIso = now,
        )
    }

    override suspend fun updatePermissions(deviceId: String, userId: String, permissions: List<DevicePermissionStatus>) {
        withContext(ioDispatcher) {
            permissions.forEach { permission ->
                val existing = supabaseClient.from("device_permissions")
                    .select(columns = Columns.list("id")) {
                        filter {
                            eq("device_id", deviceId)
                            eq("user_id", userId)
                            eq("permission_name", permission.permissionName)
                        }
                        limit(1L)
                    }
                    .decodeSingleOrNull<IdOnlyRow>()

                if (existing == null) {
                    supabaseClient.from("device_permissions").insert(
                        DevicePermissionInsertRow(
                            deviceId = deviceId,
                            userId = userId,
                            permissionName = permission.permissionName,
                            status = permission.status,
                            reason = permission.reason,
                        ),
                    )
                } else {
                    supabaseClient.from("device_permissions").update(
                        DevicePermissionUpdateRow(
                            status = permission.status,
                            reason = permission.reason,
                        ),
                    ) {
                        filter {
                            eq("id", existing.id)
                            eq("user_id", userId)
                        }
                    }
                }
            }
        }
    }

    override suspend fun insertSnapshot(deviceId: String, userId: String, snapshot: DeviceSnapshotPayload) {
        withContext(ioDispatcher) {
            supabaseClient.from("device_snapshots").insert(
                DeviceSnapshotInsertRow(
                    deviceId = deviceId,
                    userId = userId,
                    online = snapshot.online,
                    batteryLevel = snapshot.batteryLevel,
                    networkType = snapshot.networkType,
                    permissionSummary = snapshot.permissionSummary,
                    blockedCapabilities = snapshot.blockedCapabilities,
                    currentRuntimeState = snapshot.currentRuntimeState,
                ),
            )
        }
    }

    override suspend fun insertPresence(deviceId: String, userId: String, presenceType: String, payload: Map<String, String>) {
        withContext(ioDispatcher) {
            supabaseClient.from("device_presence").insert(
                DevicePresenceInsertRow(
                    deviceId = deviceId,
                    userId = userId,
                    presenceType = presenceType,
                    payload = payload,
                ),
            )
        }
    }
}

class SupabaseCapabilityRepository(
    private val supabaseClient: SupabaseClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CapabilityRepository {

    override suspend fun syncCapabilities(
        deviceId: String,
        userId: String,
        registrations: List<CapabilityRegistrationPayload>,
        availability: List<CapabilityAvailabilityPayload>,
    ) {
        withContext(ioDispatcher) {
            val existing = supabaseClient.from("capabilities")
                .select(columns = Columns.list("id, capability_key")) {
                    filter {
                        eq("device_id", deviceId)
                        eq("user_id", userId)
                    }
                }
                .decodeList<CapabilityIdRow>()
                .associateBy { it.capabilityKey }

            registrations.forEach { registration ->
                val existingRow = existing[registration.capabilityKey]
                val capabilityId = if (existingRow == null) {
                    val inserted = supabaseClient.from("capabilities")
                        .insert(
                            CapabilityInsertRow(
                                deviceId = deviceId,
                                userId = userId,
                                capabilityKey = registration.capabilityKey,
                                category = registration.category,
                                name = registration.name,
                                version = registration.version,
                                riskLevel = registration.riskLevel,
                                inputSchema = registration.inputSchema,
                                outputSchema = registration.outputSchema,
                                artifactTypes = registration.artifactTypes,
                                supportsStream = registration.supportsStream,
                            ),
                        ) {
                            select()
                        }
                        .decodeSingle<CapabilityIdRow>()
                    inserted.id
                } else {
                    supabaseClient.from("capabilities").update(
                        CapabilityUpdateRow(
                            category = registration.category,
                            name = registration.name,
                            version = registration.version,
                            riskLevel = registration.riskLevel,
                            inputSchema = registration.inputSchema,
                            outputSchema = registration.outputSchema,
                            artifactTypes = registration.artifactTypes,
                            supportsStream = registration.supportsStream,
                        ),
                    ) {
                        filter {
                            eq("id", existingRow.id)
                            eq("user_id", userId)
                        }
                    }
                    existingRow.id
                }

                val availabilityPayload = availability.firstOrNull { it.capabilityKey == registration.capabilityKey }
                    ?: return@forEach

                val existingAvailability = supabaseClient.from("capability_availability")
                    .select(columns = Columns.list("id")) {
                        filter {
                            eq("capability_id", capabilityId)
                            eq("user_id", userId)
                        }
                        limit(1L)
                    }
                    .decodeSingleOrNull<IdOnlyRow>()

                if (existingAvailability == null) {
                    supabaseClient.from("capability_availability").insert(
                        CapabilityAvailabilityInsertRow(
                            capabilityId = capabilityId,
                            deviceId = deviceId,
                            userId = userId,
                            availability = availabilityPayload.availability,
                            unavailableReason = availabilityPayload.unavailableReason,
                        ),
                    )
                } else {
                    supabaseClient.from("capability_availability").update(
                        CapabilityAvailabilityUpdateRow(
                            availability = availabilityPayload.availability,
                            unavailableReason = availabilityPayload.unavailableReason,
                        ),
                    ) {
                        filter {
                            eq("id", existingAvailability.id)
                            eq("user_id", userId)
                        }
                    }
                }
            }
        }
    }
}

@Serializable
internal data class IdOnlyRow(val id: String)

@Serializable
private data class DeviceStateRow(
    val id: String,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
)

@Serializable
private data class DeviceInsertRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val platform: String,
    @SerialName("platform_version") val platformVersion: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("device_name") val deviceName: String,
    @SerialName("device_model") val deviceModel: String,
    @SerialName("runtime_version") val runtimeVersion: String,
    val status: String,
    @SerialName("last_seen_at") val lastSeenAt: String,
    val metadata: kotlinx.serialization.json.JsonObject,
)

@Serializable
private data class DeviceUpdateRow(
    @SerialName("platform_version") val platformVersion: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("device_name") val deviceName: String,
    @SerialName("device_model") val deviceModel: String,
    @SerialName("runtime_version") val runtimeVersion: String,
    val status: String,
    @SerialName("last_seen_at") val lastSeenAt: String,
)

@Serializable
private data class DevicePermissionInsertRow(
    @SerialName("device_id") val deviceId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("permission_name") val permissionName: String,
    val status: String,
    val reason: String?,
)

@Serializable
private data class DevicePermissionUpdateRow(
    val status: String,
    val reason: String?,
)

@Serializable
private data class DeviceSnapshotInsertRow(
    @SerialName("device_id") val deviceId: String,
    @SerialName("user_id") val userId: String,
    val online: Boolean,
    @SerialName("battery_level") val batteryLevel: Int?,
    @SerialName("network_type") val networkType: String?,
    @SerialName("permission_summary") val permissionSummary: Map<String, String>,
    @SerialName("blocked_capabilities") val blockedCapabilities: List<String>,
    @SerialName("current_runtime_state") val currentRuntimeState: String,
)

@Serializable
private data class DevicePresenceInsertRow(
    @SerialName("device_id") val deviceId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("presence_type") val presenceType: String,
    val payload: Map<String, String>,
)

@Serializable
private data class CapabilityIdRow(
    val id: String,
    @SerialName("capability_key") val capabilityKey: String,
)

@Serializable
private data class CapabilityInsertRow(
    @SerialName("device_id") val deviceId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("capability_key") val capabilityKey: String,
    val category: String,
    val name: String,
    val version: String,
    @SerialName("risk_level") val riskLevel: String,
    @SerialName("input_schema") val inputSchema: kotlinx.serialization.json.JsonObject,
    @SerialName("output_schema") val outputSchema: kotlinx.serialization.json.JsonObject,
    @SerialName("artifact_types") val artifactTypes: List<String>,
    @SerialName("supports_stream") val supportsStream: Boolean,
)

@Serializable
private data class CapabilityUpdateRow(
    val category: String,
    val name: String,
    val version: String,
    @SerialName("risk_level") val riskLevel: String,
    @SerialName("input_schema") val inputSchema: kotlinx.serialization.json.JsonObject,
    @SerialName("output_schema") val outputSchema: kotlinx.serialization.json.JsonObject,
    @SerialName("artifact_types") val artifactTypes: List<String>,
    @SerialName("supports_stream") val supportsStream: Boolean,
)

@Serializable
private data class CapabilityAvailabilityInsertRow(
    @SerialName("capability_id") val capabilityId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("user_id") val userId: String,
    val availability: String,
    @SerialName("unavailable_reason") val unavailableReason: String?,
)

@Serializable
private data class CapabilityAvailabilityUpdateRow(
    val availability: String,
    @SerialName("unavailable_reason") val unavailableReason: String?,
)
