package com.lingyun.sensact.runtime.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

sealed interface RuntimeSessionState {
    data object Initializing : RuntimeSessionState
    data object SignedOut : RuntimeSessionState
    data class SignedIn(
        val userId: String,
        val email: String?,
        val accessToken: String,
    ) : RuntimeSessionState

    data class Error(val message: String) : RuntimeSessionState
}

data class DeviceInstallation(
    val deviceId: String,
    val deviceName: String,
    val deviceModel: String,
    val platformVersion: String,
    val appVersion: String,
    val runtimeVersion: String,
)

data class DevicePermissionStatus(
    val permissionName: String,
    val status: String,
    val reason: String? = null,
)

data class DeviceSnapshotPayload(
    val online: Boolean,
    val batteryLevel: Int?,
    val networkType: String?,
    val permissionSummary: Map<String, String>,
    val blockedCapabilities: List<String>,
    val currentRuntimeState: String,
)

data class CapabilityAvailabilityPayload(
    val capabilityKey: String,
    val availability: String,
    val unavailableReason: String?,
)

data class CapabilityRegistrationPayload(
    val capabilityKey: String,
    val category: String,
    val name: String,
    val version: String,
    val riskLevel: String,
    val inputSchema: JsonObject,
    val outputSchema: JsonObject,
    val artifactTypes: List<String>,
    val supportsStream: Boolean,
)

@Serializable
data class DeviceJobRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("capability_key") val capabilityKey: String,
    val status: String,
    @SerialName("input_payload") val inputPayload: JsonObject,
    @SerialName("created_at") val createdAt: String? = null,
)

data class RuntimeDeviceJob(
    val id: String,
    val userId: String,
    val deviceId: String,
    val capabilityKey: String,
    val status: String,
    val inputPayload: JsonObject,
    val createdAt: String?,
)

data class JobWriteResult(
    val resultType: String,
    val structuredPayload: JsonObject?,
    val summaryText: String,
)

data class UploadedArtifact(
    val artifactId: String,
    val artifactType: String,
    val mimeType: String,
    val storageBucket: String,
    val storagePath: String,
    val metadata: JsonObject,
    val byteSize: Long?,
)

data class RuntimeDeviceState(
    val deviceId: String,
    val userId: String,
    val lastSeenAtIso: String?,
)
