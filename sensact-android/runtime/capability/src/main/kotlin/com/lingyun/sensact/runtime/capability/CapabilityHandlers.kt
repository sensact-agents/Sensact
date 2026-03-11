package com.lingyun.sensact.runtime.capability

import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class CapturedImageMetadata(
    val width: Int? = null,
    val height: Int? = null,
)

data class ContactMatch(
    val displayName: String,
    val phoneNumbers: List<String>,
)

interface RuntimeFileFactory {
    fun createTempImageFile(prefix: String, extension: String): File
}

interface CameraCaptureController {
    suspend fun capture(outputFile: File): CapturedImageMetadata
}

interface ContactLookupController {
    suspend fun findContacts(query: String, limit: Int): List<ContactMatch>
}

interface ScreenCaptureController {
    suspend fun capture(outputFile: File): CapturedImageMetadata
}

class CameraCaptureHandler(
    private val permissionMonitor: PermissionMonitor,
    private val fileFactory: RuntimeFileFactory,
    private val cameraCaptureController: CameraCaptureController,
) : CapabilityHandler {

    override val descriptor: CapabilityDescriptor =
        requireNotNull(SensactCapabilityCatalog.descriptorFor("vision.camera_capture"))

    override suspend fun checkAvailability(): AvailabilityResult =
        permissionMonitor.blockedReasonFor(descriptor.capabilityKey)
            ?.let(AvailabilityResult::Blocked)
            ?: AvailabilityResult.Available

    override suspend fun validateInput(input: JsonObject): ValidationResult = ValidationResult(true)

    override suspend fun execute(input: JsonObject, context: CapabilityContext): CapabilityExecutionResult {
        val output = fileFactory.createTempImageFile(prefix = "camera_capture_", extension = "jpg")
        val metadata = cameraCaptureController.capture(output)
        return CapabilityExecutionResult(
            resultType = "artifact",
            structuredResult = buildJsonObject {
                metadata.width?.let { put("width", it) }
                metadata.height?.let { put("height", it) }
            },
            summary = "Captured one photo.",
            artifacts = listOf(
                LocalArtifact(
                    type = "image",
                    mimeType = "image/jpeg",
                    file = output,
                    metadata = buildMap {
                        metadata.width?.let { put("width", it.toString()) }
                        metadata.height?.let { put("height", it.toString()) }
                    },
                ),
            ),
        )
    }
}

class FindContactHandler(
    private val permissionMonitor: PermissionMonitor,
    private val contactLookupController: ContactLookupController,
) : CapabilityHandler {

    override val descriptor: CapabilityDescriptor =
        requireNotNull(SensactCapabilityCatalog.descriptorFor("contacts.find_contact"))

    override suspend fun checkAvailability(): AvailabilityResult =
        permissionMonitor.blockedReasonFor(descriptor.capabilityKey)
            ?.let(AvailabilityResult::Blocked)
            ?: AvailabilityResult.Available

    override suspend fun validateInput(input: JsonObject): ValidationResult {
        val query = input["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return if (query.isBlank()) {
            ValidationResult(false, "query is required")
        } else {
            ValidationResult(true)
        }
    }

    override suspend fun execute(input: JsonObject, context: CapabilityContext): CapabilityExecutionResult {
        val query = input["query"]!!.jsonPrimitive.content.trim()
        val limit = input["limit"]?.jsonPrimitive?.intOrNull ?: 5
        val matches = contactLookupController.findContacts(query = query, limit = limit)
        return CapabilityExecutionResult(
            resultType = "structured",
            structuredResult = buildJsonObject {
                put("query", query)
                put("matches", JsonArray(matches.map { match ->
                    buildJsonObject {
                        put("name", match.displayName)
                        put("phone_numbers", buildJsonArray {
                            match.phoneNumbers.forEach { add(JsonPrimitive(it)) }
                        })
                    }
                }))
            },
            summary = "Found ${matches.size} contact matches.",
        )
    }
}

class ScreenCaptureHandler(
    private val permissionMonitor: PermissionMonitor,
    private val fileFactory: RuntimeFileFactory,
    private val screenCaptureController: ScreenCaptureController,
) : CapabilityHandler {

    override val descriptor: CapabilityDescriptor =
        requireNotNull(SensactCapabilityCatalog.descriptorFor("device.screen_capture"))

    override suspend fun checkAvailability(): AvailabilityResult =
        permissionMonitor.blockedReasonFor(descriptor.capabilityKey)
            ?.let(AvailabilityResult::Blocked)
            ?: AvailabilityResult.Available

    override suspend fun validateInput(input: JsonObject): ValidationResult = ValidationResult(true)

    override suspend fun execute(input: JsonObject, context: CapabilityContext): CapabilityExecutionResult {
        val output = fileFactory.createTempImageFile(prefix = "screen_capture_", extension = "png")
        val metadata = screenCaptureController.capture(output)
        return CapabilityExecutionResult(
            resultType = "artifact",
            structuredResult = buildJsonObject {
                metadata.width?.let { put("width", it) }
                metadata.height?.let { put("height", it) }
            },
            summary = "Captured one screenshot.",
            artifacts = listOf(
                LocalArtifact(
                    type = "image",
                    mimeType = "image/png",
                    file = output,
                    metadata = buildMap {
                        metadata.width?.let { put("width", it.toString()) }
                        metadata.height?.let { put("height", it.toString()) }
                    },
                ),
            ),
        )
    }
}
