package com.lingyun.sensact.runtime.capability

import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class CapabilityDescriptor(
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

sealed interface AvailabilityResult {
    data object Available : AvailabilityResult
    data class Blocked(val reason: String) : AvailabilityResult
    data class Unavailable(val reason: String) : AvailabilityResult
}

data class ValidationResult(
    val isValid: Boolean,
    val message: String? = null,
)

data class CapabilityContext(
    val deviceId: String,
    val userId: String,
    val jobId: String? = null,
)

data class LocalArtifact(
    val type: String,
    val mimeType: String,
    val file: File,
    val metadata: Map<String, String> = emptyMap(),
)

data class CapabilityExecutionResult(
    val resultType: String,
    val structuredResult: JsonObject? = null,
    val summary: String,
    val artifacts: List<LocalArtifact> = emptyList(),
)

interface CapabilityHandler {
    val descriptor: CapabilityDescriptor
    suspend fun checkAvailability(): AvailabilityResult
    suspend fun validateInput(input: JsonObject): ValidationResult
    suspend fun execute(input: JsonObject, context: CapabilityContext): CapabilityExecutionResult
}

object SensactCapabilityCatalog {
    val descriptors: List<CapabilityDescriptor> = listOf(
        CapabilityDescriptor(
            capabilityKey = "vision.camera_capture",
            category = "vision",
            name = "camera_capture",
            version = "v1",
            riskLevel = "moderate",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("description", "Capture a single still image from the device camera.")
            },
            outputSchema = buildJsonObject {
                put("type", "object")
                put("description", "Returns an uploaded image artifact.")
            },
            artifactTypes = listOf("image"),
            supportsStream = false,
        ),
        CapabilityDescriptor(
            capabilityKey = "contacts.find_contact",
            category = "contacts",
            name = "find_contact",
            version = "v1",
            riskLevel = "moderate",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("description", "Lookup contacts by free-form name query.")
            },
            outputSchema = buildJsonObject {
                put("type", "object")
                put("description", "Returns contact matches as structured data.")
            },
            artifactTypes = emptyList(),
            supportsStream = false,
        ),
        CapabilityDescriptor(
            capabilityKey = "device.screen_capture",
            category = "device",
            name = "screen_capture",
            version = "v1",
            riskLevel = "high",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("description", "Capture a single screenshot of the current device display.")
            },
            outputSchema = buildJsonObject {
                put("type", "object")
                put("description", "Returns an uploaded screenshot artifact.")
            },
            artifactTypes = listOf("image"),
            supportsStream = false,
        ),
    )

    fun descriptorFor(capabilityKey: String): CapabilityDescriptor? =
        descriptors.firstOrNull { it.capabilityKey == capabilityKey }
}
