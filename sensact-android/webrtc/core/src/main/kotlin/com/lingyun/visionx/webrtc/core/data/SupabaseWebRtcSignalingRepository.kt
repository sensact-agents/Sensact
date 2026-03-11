package com.lingyun.visionx.webrtc.core.data

import com.lingyun.visionx.webrtc.core.model.RoomToken
import com.lingyun.visionx.webrtc.core.model.RoomTokenRole
import com.lingyun.visionx.webrtc.core.model.StreamMode
import com.lingyun.visionx.webrtc.core.model.WebRtcIceCandidate
import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import com.lingyun.visionx.webrtc.core.model.WebRtcSessionDescription
import com.lingyun.visionx.webrtc.core.model.WebRtcSignal
import com.lingyun.visionx.webrtc.core.token.RoomTokenGenerator
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class SupabaseWebRtcSignalingRepository(
    private val supabaseClient: SupabaseClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : WebRtcSignalingRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun listRooms(): List<WebRtcRoom> = withContext(ioDispatcher) {
        val userId = currentUserIdOrThrow()
        supabaseClient.from(schema = SCHEMA, table = TABLE_ROOMS)
            .select(columns = Columns.list(ROOM_COLUMNS)) {
                filter {
                    eq(COL_IS_CLOSED, false)
                    or {
                        eq(COL_IS_PRIVATE, false)
                        eq(COL_HOST_USER_ID, userId)
                    }
                }
                order(COL_CREATED_AT, Order.DESCENDING)
                limit(MAX_ROOM_LIST.toLong())
            }
            .decodeList<RoomRow>()
            .map { it.toDomain() }
    }

    override suspend fun getRoom(roomId: String): WebRtcRoom? = withContext(ioDispatcher) {
        supabaseClient.from(schema = SCHEMA, table = TABLE_ROOMS)
            .select(columns = Columns.list(ROOM_COLUMNS)) {
                filter {
                    eq(COL_ID, roomId)
                    eq(COL_IS_CLOSED, false)
                }
                limit(1L)
            }
            .decodeSingleOrNull<RoomRow>()
            ?.toDomain()
    }

    override suspend fun getRoomByToken(roomId: String, token: String): WebRtcRoom? = withContext(ioDispatcher) {
        val rpcResult = supabaseClient.postgrest.rpc(
            function = RPC_RESOLVE_ROOM_BY_TOKEN,
            parameters = buildJsonObject {
                put("p_room_id", roomId)
                put("p_token", token)
            }
        )
        val element = runCatching { json.parseToJsonElement(rpcResult.data) }.getOrNull() ?: return@withContext null
        val firstRoom = element.jsonArray.firstOrNull() ?: return@withContext null
        runCatching {
            json.decodeFromJsonElement(RoomRow.serializer(), firstRoom)
        }.getOrNull()?.toDomain()
    }

    override suspend fun createRoom(name: String, streamMode: StreamMode, isPrivate: Boolean): WebRtcRoom = withContext(ioDispatcher) {
        val hostUserId = currentUserIdOrThrow()
        val now = Instant.now().toString()
        val roomId = UUID.randomUUID().toString()

        val payload = RoomInsertRow(
            id = roomId,
            hostUserId = hostUserId,
            name = name,
            streamMode = streamMode.name,
            isPrivate = isPrivate,
            isClosed = false,
            createdAt = now
        )

        supabaseClient.from(schema = SCHEMA, table = TABLE_ROOMS).insert(payload)

        WebRtcRoom(
            id = roomId,
            name = name,
            hostUserId = hostUserId,
            streamMode = streamMode,
            isPrivate = isPrivate,
            isClosed = false,
            createdAtIso = now
        )
    }

    override suspend fun closeRoom(roomId: String) {
        withContext(ioDispatcher) {
            val hostUserId = currentUserIdOrThrow()
            val payload = RoomCloseUpdateRow(
                isClosed = true,
                closedAt = Instant.now().toString()
            )
            supabaseClient.from(schema = SCHEMA, table = TABLE_ROOMS)
                .update(payload) {
                    filter {
                        eq(COL_ID, roomId)
                        eq(COL_HOST_USER_ID, hostUserId)
                    }
                }
        }
    }

    override suspend fun createRoomToken(roomId: String, role: RoomTokenRole, expiresInMinutes: Int): RoomToken = withContext(ioDispatcher) {
        require(expiresInMinutes in 1..MAX_TOKEN_EXPIRE_MINUTES) {
            "expiresInMinutes must be in 1..$MAX_TOKEN_EXPIRE_MINUTES"
        }
        val hostUserId = currentUserIdOrThrow()
        val token = RoomTokenGenerator.generate()
        val expiresAt = Instant.now().plus(expiresInMinutes.toLong(), ChronoUnit.MINUTES).toString()

        val payload = RoomTokenInsertRow(
            id = UUID.randomUUID().toString(),
            roomId = roomId,
            createdBy = hostUserId,
            role = role.name,
            token = token,
            expiresAt = expiresAt,
            revoked = false
        )

        supabaseClient.from(schema = SCHEMA, table = TABLE_ROOM_TOKENS).insert(payload)

        RoomToken(
            token = token,
            roomId = roomId,
            role = role,
            expiresAtIso = expiresAt
        )
    }

    override suspend fun validateRoomToken(roomId: String, token: String): Boolean = withContext(ioDispatcher) {
        val rpcResult = supabaseClient.postgrest.rpc(
            function = RPC_VALIDATE_ROOM_TOKEN,
            parameters = buildJsonObject {
                put("p_room_id", roomId)
                put("p_token", token)
            }
        )
        val element = runCatching { json.parseToJsonElement(rpcResult.data) }.getOrNull() ?: return@withContext false
        element.jsonPrimitive.contentOrNull?.toBooleanStrictOrNull() == true
    }

    override suspend fun publishSessionDescription(roomId: String, targetUserId: String?, description: WebRtcSessionDescription) {
        withContext(ioDispatcher) {
            val senderUserId = currentUserIdOrThrow()
            val kind = when (description.type.lowercase()) {
                "offer" -> SIGNAL_KIND_SDP_OFFER
                "answer" -> SIGNAL_KIND_SDP_ANSWER
                else -> SIGNAL_KIND_SDP_OFFER
            }
            val payload = buildJsonObject {
                put("type", description.type)
                put("sdp", description.sdp)
            }
            insertSignal(
                roomId = roomId,
                senderUserId = senderUserId,
                targetUserId = targetUserId,
                kind = kind,
                payload = payload
            )
        }
    }

    override suspend fun publishIceCandidate(roomId: String, targetUserId: String?, candidate: WebRtcIceCandidate) {
        withContext(ioDispatcher) {
            val senderUserId = currentUserIdOrThrow()
            val payload = buildJsonObject {
                put("candidate", candidate.candidate)
                candidate.sdpMid?.let { put("sdp_mid", it) }
                put("sdp_mline_index", candidate.sdpMLineIndex)
            }
            insertSignal(
                roomId = roomId,
                senderUserId = senderUserId,
                targetUserId = targetUserId,
                kind = SIGNAL_KIND_ICE_CANDIDATE,
                payload = payload
            )
        }
    }

    override fun observeIncomingSignals(roomId: String, startingAfterId: Long): Flow<WebRtcSignal> = flow {
        val selfUserId = currentUserIdOrThrow()
        var cursor = startingAfterId

        while (currentCoroutineContext().isActive) {
            val rows = supabaseClient.from(schema = SCHEMA, table = TABLE_SIGNALS)
                .select(columns = Columns.list(SIGNAL_COLUMNS)) {
                    filter {
                        eq(COL_ROOM_ID, roomId)
                        gt(COL_SIGNAL_ID, cursor)
                        neq(COL_SENDER_USER_ID, selfUserId)
                    }
                    order(COL_SIGNAL_ID, Order.ASCENDING)
                    limit(MAX_SIGNAL_BATCH.toLong())
                }
                .decodeList<SignalRow>()

            rows.forEach { row ->
                if (row.targetUserId == null || row.targetUserId == selfUserId) {
                    row.toDomainOrNull()?.let { signal ->
                        cursor = maxOf(cursor, signal.id)
                        emit(signal)
                    }
                } else {
                    cursor = maxOf(cursor, row.id)
                }
            }

            delay(SIGNAL_POLL_INTERVAL_MS)
        }
    }.flowOn(ioDispatcher)

    private suspend fun insertSignal(
        roomId: String,
        senderUserId: String,
        targetUserId: String?,
        kind: String,
        payload: JsonObject
    ) {
        val row = SignalInsertRow(
            roomId = roomId,
            senderUserId = senderUserId,
            targetUserId = targetUserId,
            kind = kind,
            payload = payload,
            createdAt = Instant.now().toString()
        )
        supabaseClient.from(schema = SCHEMA, table = TABLE_SIGNALS).insert(row)
    }

    private suspend fun currentUserIdOrThrow(): String {
        return supabaseClient.auth.currentUserOrNull()?.id
            ?: error("Authenticated Supabase user is required for WebRTC signaling")
    }

    @Serializable
    private data class RoomRow(
        @SerialName(COL_ID)
        val id: String,
        @SerialName(COL_NAME)
        val name: String,
        @SerialName(COL_HOST_USER_ID)
        val hostUserId: String,
        @SerialName(COL_STREAM_MODE)
        val streamMode: String,
        @SerialName(COL_IS_PRIVATE)
        val isPrivate: Boolean,
        @SerialName(COL_IS_CLOSED)
        val isClosed: Boolean,
        @SerialName(COL_CREATED_AT)
        val createdAt: String,
        @SerialName(COL_CLOSED_AT)
        val closedAt: String? = null
    ) {
        fun toDomain(): WebRtcRoom {
            val mode = runCatching { StreamMode.valueOf(streamMode) }.getOrDefault(StreamMode.VIDEO_AND_INFERENCE)
            return WebRtcRoom(
                id = id,
                name = name,
                hostUserId = hostUserId,
                streamMode = mode,
                isPrivate = isPrivate,
                isClosed = isClosed,
                createdAtIso = createdAt,
                closedAtIso = closedAt
            )
        }
    }

    @Serializable
    private data class RoomInsertRow(
        @SerialName(COL_ID)
        val id: String,
        @SerialName(COL_HOST_USER_ID)
        val hostUserId: String,
        @SerialName(COL_NAME)
        val name: String,
        @SerialName(COL_STREAM_MODE)
        val streamMode: String,
        @SerialName(COL_IS_PRIVATE)
        val isPrivate: Boolean,
        @SerialName(COL_IS_CLOSED)
        val isClosed: Boolean,
        @SerialName(COL_CREATED_AT)
        val createdAt: String
    )

    @Serializable
    private data class RoomCloseUpdateRow(
        @SerialName(COL_IS_CLOSED)
        val isClosed: Boolean,
        @SerialName(COL_CLOSED_AT)
        val closedAt: String
    )

    @Serializable
    private data class RoomTokenInsertRow(
        @SerialName(COL_ID)
        val id: String,
        @SerialName(COL_ROOM_ID)
        val roomId: String,
        @SerialName(COL_CREATED_BY)
        val createdBy: String,
        @SerialName(COL_ROLE)
        val role: String,
        @SerialName(COL_TOKEN)
        val token: String,
        @SerialName(COL_EXPIRES_AT)
        val expiresAt: String,
        @SerialName(COL_REVOKED)
        val revoked: Boolean
    )

    @Serializable
    private data class SignalInsertRow(
        @SerialName(COL_ROOM_ID)
        val roomId: String,
        @SerialName(COL_SENDER_USER_ID)
        val senderUserId: String,
        @SerialName(COL_TARGET_USER_ID)
        val targetUserId: String? = null,
        @SerialName(COL_KIND)
        val kind: String,
        @SerialName(COL_PAYLOAD)
        val payload: JsonObject,
        @SerialName(COL_CREATED_AT)
        val createdAt: String
    )

    @Serializable
    private data class SignalRow(
        @SerialName(COL_SIGNAL_ID)
        val id: Long,
        @SerialName(COL_ROOM_ID)
        val roomId: String,
        @SerialName(COL_SENDER_USER_ID)
        val senderUserId: String,
        @SerialName(COL_TARGET_USER_ID)
        val targetUserId: String? = null,
        @SerialName(COL_KIND)
        val kind: String,
        @SerialName(COL_PAYLOAD)
        val payload: JsonObject,
        @SerialName(COL_CREATED_AT)
        val createdAt: String
    ) {
        fun toDomainOrNull(): WebRtcSignal? {
            return when (kind) {
                SIGNAL_KIND_SDP_OFFER,
                SIGNAL_KIND_SDP_ANSWER -> {
                    val type = payload["type"]?.jsonPrimitive?.contentOrNull ?: return null
                    val sdp = payload["sdp"]?.jsonPrimitive?.contentOrNull ?: return null
                    WebRtcSignal.SessionDescription(
                        id = id,
                        roomId = roomId,
                        senderUserId = senderUserId,
                        targetUserId = targetUserId,
                        createdAtIso = createdAt,
                        description = WebRtcSessionDescription(type = type, sdp = sdp)
                    )
                }

                SIGNAL_KIND_ICE_CANDIDATE -> {
                    val candidate = payload["candidate"]?.jsonPrimitive?.contentOrNull ?: return null
                    val sdpMid = payload["sdp_mid"]?.jsonPrimitive?.contentOrNull
                    val sdpMLineIndex = payload["sdp_mline_index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return null
                    WebRtcSignal.IceCandidate(
                        id = id,
                        roomId = roomId,
                        senderUserId = senderUserId,
                        targetUserId = targetUserId,
                        createdAtIso = createdAt,
                        candidate = WebRtcIceCandidate(
                            candidate = candidate,
                            sdpMid = sdpMid,
                            sdpMLineIndex = sdpMLineIndex
                        )
                    )
                }

                else -> null
            }
        }
    }

    private companion object {
        const val SCHEMA = "public"

        const val TABLE_ROOMS = "webrtc_rooms"
        const val TABLE_ROOM_TOKENS = "webrtc_room_tokens"
        const val TABLE_SIGNALS = "webrtc_signals"

        const val COL_SIGNAL_ID = "id"
        const val COL_ID = "id"
        const val COL_NAME = "name"
        const val COL_HOST_USER_ID = "host_user_id"
        const val COL_STREAM_MODE = "stream_mode"
        const val COL_IS_PRIVATE = "is_private"
        const val COL_IS_CLOSED = "is_closed"
        const val COL_CREATED_AT = "created_at"
        const val COL_CLOSED_AT = "closed_at"

        const val COL_ROOM_ID = "room_id"
        const val COL_CREATED_BY = "created_by"
        const val COL_ROLE = "role"
        const val COL_TOKEN = "token"
        const val COL_EXPIRES_AT = "expires_at"
        const val COL_REVOKED = "revoked"

        const val COL_SENDER_USER_ID = "sender_user_id"
        const val COL_TARGET_USER_ID = "target_user_id"
        const val COL_KIND = "kind"
        const val COL_PAYLOAD = "payload"

        const val SIGNAL_KIND_SDP_OFFER = "SDP_OFFER"
        const val SIGNAL_KIND_SDP_ANSWER = "SDP_ANSWER"
        const val SIGNAL_KIND_ICE_CANDIDATE = "ICE_CANDIDATE"

        const val MAX_ROOM_LIST = 100
        const val MAX_SIGNAL_BATCH = 100
        const val SIGNAL_POLL_INTERVAL_MS = 1_000L
        const val MAX_TOKEN_EXPIRE_MINUTES = 24 * 60
        const val RPC_VALIDATE_ROOM_TOKEN = "validate_webrtc_room_token"
        const val RPC_RESOLVE_ROOM_BY_TOKEN = "resolve_webrtc_room_by_token"

        val ROOM_COLUMNS = listOf(
            COL_ID,
            COL_NAME,
            COL_HOST_USER_ID,
            COL_STREAM_MODE,
            COL_IS_PRIVATE,
            COL_IS_CLOSED,
            COL_CREATED_AT,
            COL_CLOSED_AT
        )

        val SIGNAL_COLUMNS = listOf(
            COL_SIGNAL_ID,
            COL_ROOM_ID,
            COL_SENDER_USER_ID,
            COL_TARGET_USER_ID,
            COL_KIND,
            COL_PAYLOAD,
            COL_CREATED_AT
        )

    }
}
