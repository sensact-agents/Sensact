package com.lingyun.visionx.webrtc.compose

import com.lingyun.visionx.webrtc.core.model.RoomToken
import com.lingyun.visionx.webrtc.core.model.RoomTokenRole
import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import com.lingyun.visionx.webrtc.core.runtime.WebRtcRuntimeState

enum class WebRtcScreen {
    HUB,
    HOST_STUDIO,
    HOST_FULLSCREEN,
    VIEWER_ROOM,
    VIEWER_FULLSCREEN
}

enum class WebRtcSessionRole {
    HOST,
    VIEWER
}

data class WebRtcUiState(
    val screen: WebRtcScreen = WebRtcScreen.HUB,
    val isLoading: Boolean = false,
    val rooms: List<WebRtcRoom> = emptyList(),
    val activeRoom: WebRtcRoom? = null,
    val sessionRole: WebRtcSessionRole? = null,

    val sendVideo: Boolean = true,
    val sendInference: Boolean = true,
    val hostRoomPrivate: Boolean = true,

    val tokenRoomIdInput: String = "",
    val tokenExpireMinutes: Int = 15,
    val selectedTokenRole: RoomTokenRole = RoomTokenRole.VIEWER,
    val generatedToken: RoomToken? = null,

    val joinRoomIdInput: String = "",
    val joinTokenInput: String = "",

    val isMuted: Boolean = false,
    val isLandscape: Boolean = true,
    val overlayVisibleInFullscreen: Boolean = true,

    val runtimeState: WebRtcRuntimeState = WebRtcRuntimeState(),

    val transientMessage: String? = null
)
