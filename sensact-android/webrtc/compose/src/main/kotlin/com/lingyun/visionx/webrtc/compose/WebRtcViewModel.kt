package com.lingyun.visionx.webrtc.compose

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lingyun.visionx.webrtc.core.data.WebRtcSignalingRepository
import com.lingyun.visionx.webrtc.core.model.RoomTokenRole
import com.lingyun.visionx.webrtc.core.model.StreamMode
import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import com.lingyun.visionx.webrtc.core.runtime.WebRtcRuntimeController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.SurfaceViewRenderer

class WebRtcViewModel(
    private val signalingRepository: WebRtcSignalingRepository,
    private val runtimeController: WebRtcRuntimeController
) : ViewModel() {

    private val _uiState = MutableStateFlow(WebRtcUiState())
    val uiState: StateFlow<WebRtcUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            runtimeController.state.collectLatest { runtimeState ->
                _uiState.update {
                    it.copy(
                        runtimeState = runtimeState,
                        transientMessage = runtimeState.lastError ?: it.transientMessage
                    )
                }
            }
        }
        refreshRooms()
    }

    fun refreshRooms() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                signalingRepository.listRooms()
            }.onSuccess { rooms ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        rooms = rooms,
                        activeRoom = rooms.firstOrNull { room -> room.id == it.activeRoom?.id } ?: it.activeRoom
                    )
                }
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        transientMessage = throwable.message ?: "Failed to load rooms"
                    )
                }
            }
        }
    }

    fun setSendVideo(enabled: Boolean) {
        _uiState.update { it.copy(sendVideo = enabled) }
    }

    fun setSendInference(enabled: Boolean) {
        _uiState.update { it.copy(sendInference = enabled) }
    }

    fun setHostRoomPrivate(isPrivate: Boolean) {
        _uiState.update { it.copy(hostRoomPrivate = isPrivate) }
    }

    fun setTokenRoomIdInput(value: String) {
        _uiState.update { it.copy(tokenRoomIdInput = value.trim()) }
    }

    fun setTokenExpireMinutes(minutes: Int) {
        val normalized = minutes.coerceIn(1, 1440)
        _uiState.update { it.copy(tokenExpireMinutes = normalized) }
    }

    fun setTokenRole(role: RoomTokenRole) {
        _uiState.update { it.copy(selectedTokenRole = role) }
    }

    fun setJoinRoomIdInput(value: String) {
        _uiState.update { it.copy(joinRoomIdInput = value.trim()) }
    }

    fun setJoinTokenInput(value: String) {
        _uiState.update { it.copy(joinTokenInput = value.trim()) }
    }

    fun startHostRoom() {
        val state = _uiState.value
        val streamMode = resolveStreamMode(
            sendVideo = state.sendVideo,
            sendInference = state.sendInference
        )
        if (streamMode == null) {
            _uiState.update { it.copy(transientMessage = "至少选择一种发送内容（画面或推理结果）") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val room = signalingRepository.createRoom(
                    name = "VisionX-${System.currentTimeMillis() % 10_000}",
                    streamMode = streamMode,
                    isPrivate = state.hostRoomPrivate
                )
                runtimeController.startHost(
                    room = room,
                    sendVideo = state.sendVideo,
                    sendInference = state.sendInference
                )
                room
            }.onSuccess { room ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        activeRoom = room,
                        sessionRole = WebRtcSessionRole.HOST,
                        screen = WebRtcScreen.HOST_STUDIO,
                        tokenRoomIdInput = room.id,
                        joinRoomIdInput = room.id,
                        generatedToken = null,
                        rooms = listOf(room) + it.rooms.filterNot { existing -> existing.id == room.id }
                    )
                }
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        transientMessage = throwable.message ?: "创建房间失败"
                    )
                }
            }
        }
    }

    fun openViewerRoom(room: WebRtcRoom) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                runtimeController.startViewer(room)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        activeRoom = room,
                        sessionRole = WebRtcSessionRole.VIEWER,
                        screen = WebRtcScreen.VIEWER_ROOM,
                        tokenRoomIdInput = room.id,
                        joinRoomIdInput = room.id
                    )
                }
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        transientMessage = throwable.message ?: "加入房间失败"
                    )
                }
            }
        }
    }

    fun joinWithToken() {
        val roomId = _uiState.value.joinRoomIdInput
        val token = _uiState.value.joinTokenInput
        if (roomId.isBlank() || token.isBlank()) {
            _uiState.update { it.copy(transientMessage = "请输入 room id 和 token") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val room = signalingRepository.getRoomByToken(roomId, token)
                    ?: error("Token 无效、房间不存在或已关闭")
                runtimeController.startViewer(room)
                room
            }.onSuccess { room ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        activeRoom = room,
                        sessionRole = WebRtcSessionRole.VIEWER,
                        screen = WebRtcScreen.VIEWER_ROOM
                    )
                }
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        transientMessage = throwable.message ?: "加入房间失败"
                    )
                }
            }
        }
    }

    fun generateRoomToken() {
        val roomId = _uiState.value.tokenRoomIdInput.ifBlank { _uiState.value.activeRoom?.id.orEmpty() }
        if (roomId.isBlank()) {
            _uiState.update { it.copy(transientMessage = "请先填写 room id") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                signalingRepository.createRoomToken(
                    roomId = roomId,
                    role = _uiState.value.selectedTokenRole,
                    expiresInMinutes = _uiState.value.tokenExpireMinutes
                )
            }.onSuccess { token ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        generatedToken = token,
                        transientMessage = "Room token 已生成"
                    )
                }
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        transientMessage = throwable.message ?: "生成 token 失败"
                    )
                }
            }
        }
    }

    fun enterFullscreen() {
        _uiState.update { state ->
            state.copy(screen = fullscreenScreenFor(state.sessionRole))
        }
    }

    fun exitFullscreen() {
        _uiState.update { state ->
            state.copy(screen = screenAfterExitFullscreen(state.sessionRole))
        }
    }

    fun toggleMute() {
        val targetMuted = !_uiState.value.isMuted
        _uiState.update { it.copy(isMuted = targetMuted) }

        viewModelScope.launch {
            runCatching {
                runtimeController.setPlaybackMuted(targetMuted)
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isMuted = !targetMuted,
                        transientMessage = throwable.message ?: "切换静音失败"
                    )
                }
            }
        }
    }

    fun toggleOrientation() {
        _uiState.update { it.copy(isLandscape = !it.isLandscape) }
    }

    fun toggleFullscreenOverlay() {
        _uiState.update { it.copy(overlayVisibleInFullscreen = !it.overlayVisibleInFullscreen) }
    }

    fun leaveCurrentRoom() {
        val room = _uiState.value.activeRoom
        val role = _uiState.value.sessionRole

        viewModelScope.launch {
            if (role == WebRtcSessionRole.HOST && room != null) {
                runCatching {
                    signalingRepository.closeRoom(room.id)
                }
            }
            runCatching {
                runtimeController.stop()
            }
            _uiState.update {
                it.copy(
                    screen = WebRtcScreen.HUB,
                    activeRoom = null,
                    sessionRole = null,
                    generatedToken = null,
                    joinTokenInput = "",
                    transientMessage = "已离开房间"
                )
            }
            refreshRooms()
        }
    }

    fun sendSampleInferenceResult() {
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                runtimeController.sendInferenceResult(
                    payload = "{\"event\":\"inference\",\"timestamp\":$now,\"message\":\"sample-result\"}"
                )
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(transientMessage = throwable.message ?: "发送 inference 结果失败")
                }
            }
        }
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        runtimeController.attachLocalRenderer(renderer)
    }

    fun detachLocalRenderer(renderer: SurfaceViewRenderer) {
        runtimeController.detachLocalRenderer(renderer)
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        runtimeController.attachRemoteRenderer(renderer)
    }

    fun detachRemoteRenderer(renderer: SurfaceViewRenderer) {
        runtimeController.detachRemoteRenderer(renderer)
    }

    fun backToHub() {
        _uiState.update {
            it.copy(
                screen = WebRtcScreen.HUB,
                activeRoom = null,
                sessionRole = null
            )
        }
    }

    fun clearTransientMessage() {
        _uiState.update { it.copy(transientMessage = null) }
    }

    override fun onCleared() {
        viewModelScope.launch {
            runCatching {
                runtimeController.stop()
            }
        }
        super.onCleared()
    }

    companion object {
        fun resolveStreamMode(sendVideo: Boolean, sendInference: Boolean): StreamMode? {
            return when {
                sendVideo && sendInference -> StreamMode.VIDEO_AND_INFERENCE
                sendVideo -> StreamMode.VIDEO_ONLY
                sendInference -> StreamMode.INFERENCE_ONLY
                else -> null
            }
        }

        fun fullscreenScreenFor(sessionRole: WebRtcSessionRole?): WebRtcScreen {
            return when (sessionRole) {
                WebRtcSessionRole.HOST -> WebRtcScreen.HOST_FULLSCREEN
                WebRtcSessionRole.VIEWER, null -> WebRtcScreen.VIEWER_FULLSCREEN
            }
        }

        fun screenAfterExitFullscreen(sessionRole: WebRtcSessionRole?): WebRtcScreen {
            return when (sessionRole) {
                WebRtcSessionRole.HOST -> WebRtcScreen.HOST_STUDIO
                WebRtcSessionRole.VIEWER, null -> WebRtcScreen.VIEWER_ROOM
            }
        }
    }
}
