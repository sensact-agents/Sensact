package com.lingyun.sensact.runtime.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SensactCapabilityCatalogTest {

    @Test
    fun `catalog exposes the three v1 capabilities with fixed keys`() {
        val keys = SensactCapabilityCatalog.descriptors.map { it.capabilityKey }

        assertEquals(
            listOf(
                "vision.camera_capture",
                "contacts.find_contact",
                "device.screen_capture",
            ),
            keys,
        )
    }

    @Test
    fun `screen capture is non streaming and returns image artifacts`() {
        val descriptor = SensactCapabilityCatalog.descriptorFor("device.screen_capture")

        requireNotNull(descriptor)
        assertFalse(descriptor.supportsStream)
        assertEquals(listOf("image"), descriptor.artifactTypes)
    }
}
