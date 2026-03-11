package com.lingyun.visionx.webrtc.core.token

import java.security.SecureRandom

object RoomTokenGenerator {

    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()

    fun generate(
        prefix: String = DEFAULT_PREFIX,
        firstSegmentLength: Int = DEFAULT_FIRST_SEGMENT_LENGTH,
        secondSegmentLength: Int = DEFAULT_SECOND_SEGMENT_LENGTH
    ): String {
        require(prefix.isNotBlank()) { "prefix must not be blank" }
        require(firstSegmentLength > 0) { "firstSegmentLength must be > 0" }
        require(secondSegmentLength > 0) { "secondSegmentLength must be > 0" }

        val first = randomSegment(firstSegmentLength)
        val second = randomSegment(secondSegmentLength)
        return "${prefix.lowercase()}_${first}-${second}"
    }

    private fun randomSegment(length: Int): String {
        val chars = CharArray(length)
        for (index in 0 until length) {
            chars[index] = ALPHABET[random.nextInt(ALPHABET.length)]
        }
        return String(chars)
    }

    private const val DEFAULT_PREFIX = "vxr"
    private const val DEFAULT_FIRST_SEGMENT_LENGTH = 8
    private const val DEFAULT_SECOND_SEGMENT_LENGTH = 8
}
