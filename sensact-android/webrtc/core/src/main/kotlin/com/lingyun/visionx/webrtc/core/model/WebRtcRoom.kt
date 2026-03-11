package com.lingyun.visionx.webrtc.core.model

data class WebRtcRoom(
    val id: String,
    val name: String,
    val hostUserId: String,
    val streamMode: StreamMode,
    val isPrivate: Boolean,
    val isClosed: Boolean,
    val createdAtIso: String,
    val closedAtIso: String? = null
)
