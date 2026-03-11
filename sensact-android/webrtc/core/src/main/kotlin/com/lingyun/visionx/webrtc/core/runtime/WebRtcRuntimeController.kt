package com.lingyun.visionx.webrtc.core.runtime

import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.SurfaceViewRenderer

interface WebRtcRuntimeController {
    val state: StateFlow<WebRtcRuntimeState>

    suspend fun startHost(
        room: WebRtcRoom,
        sendVideo: Boolean,
        sendInference: Boolean
    )

    suspend fun startViewer(room: WebRtcRoom)

    suspend fun sendInferenceResult(payload: String)

    suspend fun setPlaybackMuted(muted: Boolean)

    fun attachLocalRenderer(renderer: SurfaceViewRenderer)

    fun detachLocalRenderer(renderer: SurfaceViewRenderer)

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer)

    fun detachRemoteRenderer(renderer: SurfaceViewRenderer)

    suspend fun stop()
}
