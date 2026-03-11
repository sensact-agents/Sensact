package com.lingyun.visionx.webrtc.compose

import com.lingyun.visionx.webrtc.core.model.StreamMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebRtcViewModelTest {

    @Test
    fun `resolveStreamMode maps all valid combinations`() {
        assertEquals(StreamMode.VIDEO_ONLY, WebRtcViewModel.resolveStreamMode(sendVideo = true, sendInference = false))
        assertEquals(StreamMode.INFERENCE_ONLY, WebRtcViewModel.resolveStreamMode(sendVideo = false, sendInference = true))
        assertEquals(StreamMode.VIDEO_AND_INFERENCE, WebRtcViewModel.resolveStreamMode(sendVideo = true, sendInference = true))
    }

    @Test
    fun `resolveStreamMode returns null when both are disabled`() {
        assertNull(WebRtcViewModel.resolveStreamMode(sendVideo = false, sendInference = false))
    }

    @Test
    fun `fullscreen targets follow session role`() {
        assertEquals(
            WebRtcScreen.HOST_FULLSCREEN,
            WebRtcViewModel.fullscreenScreenFor(WebRtcSessionRole.HOST)
        )
        assertEquals(
            WebRtcScreen.VIEWER_FULLSCREEN,
            WebRtcViewModel.fullscreenScreenFor(WebRtcSessionRole.VIEWER)
        )
    }

    @Test
    fun `exit fullscreen targets follow session role`() {
        assertEquals(
            WebRtcScreen.HOST_STUDIO,
            WebRtcViewModel.screenAfterExitFullscreen(WebRtcSessionRole.HOST)
        )
        assertEquals(
            WebRtcScreen.VIEWER_ROOM,
            WebRtcViewModel.screenAfterExitFullscreen(WebRtcSessionRole.VIEWER)
        )
    }
}
