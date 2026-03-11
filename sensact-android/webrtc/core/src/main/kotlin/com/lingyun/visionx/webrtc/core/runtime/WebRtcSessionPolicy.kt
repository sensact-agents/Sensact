package com.lingyun.visionx.webrtc.core.runtime

import com.lingyun.visionx.webrtc.core.model.StreamMode

data class ViewerExpectations(
    val receiveVideo: Boolean,
    val receiveInference: Boolean
)

object WebRtcSessionPolicy {

    fun viewerExpectations(streamMode: StreamMode): ViewerExpectations {
        return when (streamMode) {
            StreamMode.VIDEO_ONLY -> ViewerExpectations(
                receiveVideo = true,
                receiveInference = false
            )

            StreamMode.VIDEO_AND_INFERENCE -> ViewerExpectations(
                receiveVideo = true,
                receiveInference = true
            )

            StreamMode.INFERENCE_ONLY -> ViewerExpectations(
                receiveVideo = false,
                receiveInference = true
            )
        }
    }
}
