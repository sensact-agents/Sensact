package com.lingyun.visionx.webrtc.core.runtime

import com.lingyun.visionx.webrtc.core.model.StreamMode
import org.junit.Assert.assertEquals
import org.junit.Test

class WebRtcSessionPolicyTest {

    @Test
    fun `viewer expectations are derived from room stream mode`() {
        assertEquals(
            ViewerExpectations(receiveVideo = true, receiveInference = false),
            WebRtcSessionPolicy.viewerExpectations(StreamMode.VIDEO_ONLY)
        )
        assertEquals(
            ViewerExpectations(receiveVideo = true, receiveInference = true),
            WebRtcSessionPolicy.viewerExpectations(StreamMode.VIDEO_AND_INFERENCE)
        )
        assertEquals(
            ViewerExpectations(receiveVideo = false, receiveInference = true),
            WebRtcSessionPolicy.viewerExpectations(StreamMode.INFERENCE_ONLY)
        )
    }
}
