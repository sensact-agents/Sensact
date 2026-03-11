package com.lingyun.visionx.webrtc.core.data

import com.lingyun.visionx.webrtc.core.model.RoomToken
import com.lingyun.visionx.webrtc.core.model.RoomTokenRole
import com.lingyun.visionx.webrtc.core.model.StreamMode
import com.lingyun.visionx.webrtc.core.model.WebRtcIceCandidate
import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import com.lingyun.visionx.webrtc.core.model.WebRtcSessionDescription
import com.lingyun.visionx.webrtc.core.model.WebRtcSignal
import kotlinx.coroutines.flow.Flow

interface WebRtcSignalingRepository {
    suspend fun listRooms(): List<WebRtcRoom>
    suspend fun getRoom(roomId: String): WebRtcRoom?
    suspend fun getRoomByToken(roomId: String, token: String): WebRtcRoom?
    suspend fun createRoom(name: String, streamMode: StreamMode, isPrivate: Boolean): WebRtcRoom
    suspend fun closeRoom(roomId: String)

    suspend fun createRoomToken(roomId: String, role: RoomTokenRole, expiresInMinutes: Int = 15): RoomToken
    suspend fun validateRoomToken(roomId: String, token: String): Boolean

    suspend fun publishSessionDescription(
        roomId: String,
        targetUserId: String?,
        description: WebRtcSessionDescription
    )

    suspend fun publishIceCandidate(
        roomId: String,
        targetUserId: String?,
        candidate: WebRtcIceCandidate
    )

    fun observeIncomingSignals(roomId: String, startingAfterId: Long = 0L): Flow<WebRtcSignal>
}
