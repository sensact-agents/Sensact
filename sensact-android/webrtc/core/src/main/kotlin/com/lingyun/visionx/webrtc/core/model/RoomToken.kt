package com.lingyun.visionx.webrtc.core.model

data class RoomToken(
    val token: String,
    val roomId: String,
    val role: RoomTokenRole,
    val expiresAtIso: String
)
