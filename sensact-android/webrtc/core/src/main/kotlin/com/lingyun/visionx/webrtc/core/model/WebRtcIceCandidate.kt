package com.lingyun.visionx.webrtc.core.model

data class WebRtcIceCandidate(
    val candidate: String,
    val sdpMid: String?,
    val sdpMLineIndex: Int
)
