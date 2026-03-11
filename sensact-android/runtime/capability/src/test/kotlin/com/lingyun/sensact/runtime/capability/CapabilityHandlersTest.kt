package com.lingyun.sensact.runtime.capability

import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityHandlersTest {

    private val permissionMonitor = MutablePermissionMonitor()

    @Test
    fun `camera handler is blocked when camera permission is denied`() = runTest {
        permissionMonitor.update(cameraGranted = false, contactsGranted = true, screenCaptureAuthorized = false)
        val handler = CameraCaptureHandler(
            permissionMonitor = permissionMonitor,
            fileFactory = FakeRuntimeFileFactory(),
            cameraCaptureController = FakeCameraCaptureController(),
        )

        val availability = handler.checkAvailability()

        assertEquals(
            AvailabilityResult.Blocked(RuntimeBlockedReasons.CAMERA_PERMISSION_DENIED),
            availability,
        )
    }

    @Test
    fun `find contact requires a non blank query`() = runTest {
        permissionMonitor.update(cameraGranted = true, contactsGranted = true, screenCaptureAuthorized = false)
        val handler = FindContactHandler(
            permissionMonitor = permissionMonitor,
            contactLookupController = FakeContactLookupController(),
        )

        val validation = handler.validateInput(buildJsonObject {
            put("query", "")
        })

        assertTrue(!validation.isValid)
        assertEquals("query is required", validation.message)
    }

    @Test
    fun `screen capture returns a single image artifact when authorized`() = runTest {
        permissionMonitor.update(cameraGranted = true, contactsGranted = true, screenCaptureAuthorized = true)
        val handler = ScreenCaptureHandler(
            permissionMonitor = permissionMonitor,
            fileFactory = FakeRuntimeFileFactory(extension = "png"),
            screenCaptureController = FakeScreenCaptureController(),
        )

        val result = handler.execute(
            input = buildJsonObject {},
            context = CapabilityContext(deviceId = "device-1", userId = "user-1", jobId = "job-1"),
        )

        assertEquals("artifact", result.resultType)
        assertEquals(1, result.artifacts.size)
        assertEquals("image/png", result.artifacts.single().mimeType)
        assertEquals("image", result.artifacts.single().type)
        assertEquals(
            1080,
            result.structuredResult?.get("width")?.let { it.jsonPrimitive.int },
        )
    }
}

private class FakeRuntimeFileFactory(
    private val extension: String = "jpg",
) : RuntimeFileFactory {
    override fun createTempImageFile(prefix: String, extension: String): File =
        File.createTempFile(prefix, ".$extension")
}

private class FakeCameraCaptureController : CameraCaptureController {
    override suspend fun capture(outputFile: File): CapturedImageMetadata {
        outputFile.writeText("camera")
        return CapturedImageMetadata(width = 1920, height = 1080)
    }
}

private class FakeContactLookupController : ContactLookupController {
    override suspend fun findContacts(query: String, limit: Int): List<ContactMatch> = listOf(
        ContactMatch(
            displayName = "Alice Johnson",
            phoneNumbers = listOf("+1 555 0100"),
        ),
    )
}

private class FakeScreenCaptureController : ScreenCaptureController {
    override suspend fun capture(outputFile: File): CapturedImageMetadata {
        outputFile.writeText("screen")
        return CapturedImageMetadata(width = 1080, height = 2400)
    }
}
