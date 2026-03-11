package com.lingyun.visionx.webrtc.core.runtime

data class WebRtcRuntimeState(
    val role: Role? = null,
    val roomId: String? = null,
    val sendVideo: Boolean = false,
    val sendInference: Boolean = false,
    val receiveVideo: Boolean = false,
    val receiveInference: Boolean = false,
    val localSdpPublished: Boolean = false,
    val remoteSdpApplied: Boolean = false,
    val connectedPeers: Int = 0,
    val lastIncomingInference: String? = null,
    val lastError: String? = null
) {
    enum class Role {
        HOST,
        VIEWER
    }
}
