package com.lingyun.visionx.webrtc.core.model

sealed interface WebRtcSignal {
    val id: Long
    val roomId: String
    val senderUserId: String
    val targetUserId: String?
    val createdAtIso: String

    data class SessionDescription(
        override val id: Long,
        override val roomId: String,
        override val senderUserId: String,
        override val targetUserId: String?,
        override val createdAtIso: String,
        val description: WebRtcSessionDescription
    ) : WebRtcSignal

    data class IceCandidate(
        override val id: Long,
        override val roomId: String,
        override val senderUserId: String,
        override val targetUserId: String?,
        override val createdAtIso: String,
        val candidate: WebRtcIceCandidate
    ) : WebRtcSignal
}
