package com.lingyun.visionx.webrtc.core.token

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomTokenGeneratorTest {

    @Test
    fun `generate creates vxr token with expected segment lengths`() {
        val token = RoomTokenGenerator.generate(prefix = "vxr", firstSegmentLength = 6, secondSegmentLength = 4)

        val segments = token.split('_')
        assertEquals(2, segments.size)
        assertEquals("vxr", segments.first())

        val randomParts = segments.last().split('-')
        assertEquals(2, randomParts.size)
        assertEquals(6, randomParts[0].length)
        assertEquals(4, randomParts[1].length)

        assertTrue(token.all { it.isLowerCase() || it.isDigit() || it == '_' || it == '-' })
    }
}
