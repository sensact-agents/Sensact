package com.lingyun.visionx.webrtc.core.runtime

import android.content.Context
import com.lingyun.visionx.webrtc.core.data.WebRtcSignalingRepository
import com.lingyun.visionx.webrtc.core.model.WebRtcIceCandidate
import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import com.lingyun.visionx.webrtc.core.model.WebRtcSessionDescription
import com.lingyun.visionx.webrtc.core.model.WebRtcSignal
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.Camera2Enumerator
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.AudioTrack as RtcAudioTrack

class AndroidWebRtcRuntimeController(
    private val context: Context,
    private val signalingRepository: WebRtcSignalingRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val iceServers: List<String> = DEFAULT_ICE_SERVERS
) : WebRtcRuntimeController {

    override val state: StateFlow<WebRtcRuntimeState>
        get() = _state.asStateFlow()

    private val _state = MutableStateFlow(WebRtcRuntimeState())
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val peers = ConcurrentHashMap<String, PeerNode>()

    private var activeRoom: WebRtcRoom? = null
    private var observeSignalsJob: Job? = null

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var eglBase: EglBase? = null

    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: RtcAudioTrack? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null

    private var hostSendVideo: Boolean = false
    private var hostSendInference: Boolean = false
    private var playbackMuted: Boolean = false
    private var viewerExpectations: ViewerExpectations = ViewerExpectations(
        receiveVideo = false,
        receiveInference = false
    )

    override suspend fun startHost(room: WebRtcRoom, sendVideo: Boolean, sendInference: Boolean) {
        withContext(ioDispatcher) {
            resetSession()
            ensureFactoryReady()

            activeRoom = room
            hostSendVideo = sendVideo
            hostSendInference = sendInference
            viewerExpectations = ViewerExpectations(
                receiveVideo = false,
                receiveInference = false
            )

            if (sendVideo) {
                ensureLocalVideoTrack()
            }

            _state.value = WebRtcRuntimeState(
                role = WebRtcRuntimeState.Role.HOST,
                roomId = room.id,
                sendVideo = sendVideo,
                sendInference = sendInference,
                receiveVideo = false,
                receiveInference = false,
                localSdpPublished = false,
                remoteSdpApplied = false,
                connectedPeers = 0,
                lastIncomingInference = null,
                lastError = null
            )

            startSignalObservation(room.id)
        }
    }

    override suspend fun startViewer(room: WebRtcRoom) {
        withContext(ioDispatcher) {
            resetSession()
            ensureFactoryReady()

            activeRoom = room
            hostSendVideo = false
            hostSendInference = false
            viewerExpectations = WebRtcSessionPolicy.viewerExpectations(room.streamMode)

            _state.value = WebRtcRuntimeState(
                role = WebRtcRuntimeState.Role.VIEWER,
                roomId = room.id,
                sendVideo = false,
                sendInference = false,
                receiveVideo = viewerExpectations.receiveVideo,
                receiveInference = viewerExpectations.receiveInference,
                localSdpPublished = false,
                remoteSdpApplied = false,
                connectedPeers = 0,
                lastIncomingInference = null,
                lastError = null
            )

            val hostUserId = room.hostUserId
            val node = createPeerNode(
                remoteUserId = hostUserId,
                roomId = room.id,
                addLocalVideoTrack = false,
                createInferenceDataChannel = viewerExpectations.receiveInference
            )
            peers[hostUserId] = node

            val offer = node.peerConnection.createOfferAwait(
                constraints = offerConstraints(receiveVideo = viewerExpectations.receiveVideo)
            )
            node.peerConnection.setLocalDescriptionAwait(offer)

            signalingRepository.publishSessionDescription(
                roomId = room.id,
                targetUserId = hostUserId,
                description = offer.toDomain()
            )

            _state.update {
                it.copy(localSdpPublished = true, lastError = null)
            }

            startSignalObservation(room.id)
        }
    }

    override suspend fun sendInferenceResult(payload: String) {
        withContext(ioDispatcher) {
            val role = _state.value.role
            if (role != WebRtcRuntimeState.Role.HOST) {
                reportError("Only host can send inference result")
                return@withContext
            }
            if (!hostSendInference) {
                reportError("Inference channel is disabled for this host session")
                return@withContext
            }

            var sentCount = 0
            peers.forEach { (_, node) ->
                val channel = node.dataChannel
                if (channel != null && channel.state() == DataChannel.State.OPEN) {
                    val bytes = payload.toByteArray(Charsets.UTF_8)
                    channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
                    sentCount += 1
                }
            }

            if (sentCount == 0) {
                reportError("No open inference data channel")
            }
        }
    }

    override suspend fun setPlaybackMuted(muted: Boolean) {
        withContext(ioDispatcher) {
            playbackMuted = muted
            remoteAudioTrack?.setEnabled(!muted)
        }
    }

    override fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        scope.launch {
            withContext(ioDispatcher) {
                if (localRenderer === renderer) return@withContext
                localRenderer?.let { previous ->
                    runCatching {
                        localVideoTrack?.removeSink(previous)
                    }
                }
                localRenderer = renderer
                runCatching {
                    localVideoTrack?.addSink(renderer)
                }
            }
        }
    }

    override fun detachLocalRenderer(renderer: SurfaceViewRenderer) {
        scope.launch {
            withContext(ioDispatcher) {
                if (localRenderer !== renderer) return@withContext
                runCatching {
                    localVideoTrack?.removeSink(renderer)
                }
                localRenderer = null
            }
        }
    }

    override fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        scope.launch {
            withContext(ioDispatcher) {
                if (remoteRenderer === renderer) return@withContext
                remoteRenderer?.let { previous ->
                    runCatching {
                        remoteVideoTrack?.removeSink(previous)
                    }
                }
                remoteRenderer = renderer
                runCatching {
                    remoteVideoTrack?.addSink(renderer)
                }
            }
        }
    }

    override fun detachRemoteRenderer(renderer: SurfaceViewRenderer) {
        scope.launch {
            withContext(ioDispatcher) {
                if (remoteRenderer !== renderer) return@withContext
                runCatching {
                    remoteVideoTrack?.removeSink(renderer)
                }
                remoteRenderer = null
            }
        }
    }

    override suspend fun stop() {
        withContext(ioDispatcher) {
            resetSession()
            _state.value = WebRtcRuntimeState()
        }
    }

    private suspend fun resetSession() {
        observeSignalsJob?.cancelAndJoin()
        observeSignalsJob = null

        peers.forEach { (_, node) ->
            runCatching {
                node.dataChannel?.close()
            }
            runCatching {
                node.peerConnection.close()
            }
            runCatching {
                node.peerConnection.dispose()
            }
        }
        peers.clear()

        stopLocalVideo()
        clearRemoteVideoTrack()
        clearRemoteAudioTrack()

        activeRoom = null
        hostSendVideo = false
        hostSendInference = false
        playbackMuted = false
        viewerExpectations = ViewerExpectations(receiveVideo = false, receiveInference = false)
    }

    private fun startSignalObservation(roomId: String) {
        observeSignalsJob?.cancel()
        observeSignalsJob = scope.launch {
            signalingRepository.observeIncomingSignals(roomId = roomId)
                .collectLatest { signal ->
                    runCatching {
                        handleIncomingSignal(signal)
                    }.onFailure { throwable ->
                        reportError(throwable.message ?: "Signal handling failed")
                    }
                }
        }
    }

    private suspend fun handleIncomingSignal(signal: WebRtcSignal) {
        val room = activeRoom ?: return
        when (signal) {
            is WebRtcSignal.SessionDescription -> handleRemoteSdp(signal, room)
            is WebRtcSignal.IceCandidate -> handleRemoteIce(signal, room)
        }
    }

    private suspend fun handleRemoteSdp(
        signal: WebRtcSignal.SessionDescription,
        room: WebRtcRoom
    ) {
        val role = _state.value.role ?: return

        if (role == WebRtcRuntimeState.Role.HOST) {
            if (!signal.description.type.equals(OFFER_TYPE, ignoreCase = true)) {
                return
            }

            val remoteUserId = signal.senderUserId
            val node = peers[remoteUserId] ?: createPeerNode(
                remoteUserId = remoteUserId,
                roomId = room.id,
                addLocalVideoTrack = hostSendVideo,
                createInferenceDataChannel = false
            ).also { peers[remoteUserId] = it }

            node.peerConnection.setRemoteDescriptionAwait(signal.description.toNative())
            _state.update { it.copy(remoteSdpApplied = true, lastError = null) }

            val answer = node.peerConnection.createAnswerAwait(answerConstraints())
            node.peerConnection.setLocalDescriptionAwait(answer)

            signalingRepository.publishSessionDescription(
                roomId = room.id,
                targetUserId = remoteUserId,
                description = answer.toDomain()
            )
            _state.update { it.copy(localSdpPublished = true, lastError = null) }
            return
        }

        if (signal.description.type.equals(ANSWER_TYPE, ignoreCase = true)) {
            val hostPeer = peers[room.hostUserId] ?: return
            hostPeer.peerConnection.setRemoteDescriptionAwait(signal.description.toNative())
            _state.update { it.copy(remoteSdpApplied = true, lastError = null) }
        }
    }

    private suspend fun handleRemoteIce(
        signal: WebRtcSignal.IceCandidate,
        room: WebRtcRoom
    ) {
        val role = _state.value.role ?: return
        val remoteUserId = if (role == WebRtcRuntimeState.Role.HOST) {
            signal.senderUserId
        } else {
            room.hostUserId
        }

        val node = peers[remoteUserId] ?: if (role == WebRtcRuntimeState.Role.HOST) {
            createPeerNode(
                remoteUserId = remoteUserId,
                roomId = room.id,
                addLocalVideoTrack = hostSendVideo,
                createInferenceDataChannel = false
            ).also { created -> peers[remoteUserId] = created }
        } else {
            return
        }

        node.peerConnection.addIceCandidate(signal.candidate.toNative())
    }

    private fun createPeerNode(
        remoteUserId: String,
        roomId: String,
        addLocalVideoTrack: Boolean,
        createInferenceDataChannel: Boolean
    ): PeerNode {
        val peerConnection = createPeerConnection(
            roomId = roomId,
            remoteUserId = remoteUserId
        )

        if (addLocalVideoTrack) {
            localVideoTrack?.let { track ->
                peerConnection.addTrack(track, listOf(LOCAL_MEDIA_STREAM_ID))
            }
        }

        val node = PeerNode(peerConnection = peerConnection)

        if (createInferenceDataChannel) {
            val channel = peerConnection.createDataChannel(INFERENCE_CHANNEL_LABEL, DataChannel.Init())
            node.dataChannel = channel
            bindDataChannel(remoteUserId = remoteUserId, channel = channel)
        }

        return node
    }

    private fun createPeerConnection(roomId: String, remoteUserId: String): PeerConnection {
        val factory = peerConnectionFactory
            ?: error("PeerConnectionFactory not initialized")

        val rtcConfig = PeerConnection.RTCConfiguration(
            iceServers.map { server ->
                PeerConnection.IceServer.builder(server).createIceServer()
            }
        ).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) = Unit

            override fun onStandardizedIceConnectionChange(newState: PeerConnection.IceConnectionState?) = Unit

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                updateConnectedPeersCount()
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

            override fun onIceCandidate(candidate: IceCandidate?) {
                val safeCandidate = candidate ?: return
                scope.launch {
                    val active = activeRoom ?: return@launch
                    signalingRepository.publishIceCandidate(
                        roomId = active.id,
                        targetUserId = remoteUserId,
                        candidate = safeCandidate.toDomain()
                    )
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

            override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent?) = Unit

            override fun onAddStream(stream: MediaStream?) = Unit

            override fun onRemoveStream(stream: MediaStream?) = Unit

            override fun onDataChannel(dataChannel: DataChannel?) {
                val channel = dataChannel ?: return
                val node = peers[remoteUserId]
                if (node != null) {
                    node.dataChannel = channel
                }
                bindDataChannel(remoteUserId = remoteUserId, channel = channel)
            }

            override fun onRenegotiationNeeded() = Unit

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) = Unit

            override fun onTrack(transceiver: RtpTransceiver?) {
                val remoteAudio = transceiver?.receiver?.track() as? RtcAudioTrack
                if (remoteAudio != null) {
                    scope.launch {
                        withContext(ioDispatcher) {
                            bindRemoteAudioTrack(remoteAudio)
                        }
                    }
                }

                val remoteTrack = transceiver?.receiver?.track() as? VideoTrack
                if (remoteTrack != null) {
                    scope.launch {
                        withContext(ioDispatcher) {
                            bindRemoteVideoTrack(remoteTrack)
                        }
                    }
                }
                updateConnectedPeersCount()
            }
        }

        return factory.createPeerConnection(rtcConfig, observer)
            ?: error("Failed to create peer connection")
    }

    private fun bindDataChannel(remoteUserId: String, channel: DataChannel) {
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                updateConnectedPeersCount()
            }

            override fun onMessage(buffer: DataChannel.Buffer?) {
                if (buffer == null || buffer.binary) return
                val message = buffer.data.readUtf8()
                _state.update {
                    it.copy(
                        lastIncomingInference = message,
                        lastError = null
                    )
                }
            }
        })
    }

    private fun updateConnectedPeersCount() {
        val connectedCount = peers.values.count { node ->
            node.peerConnection.connectionState() == PeerConnection.PeerConnectionState.CONNECTED
        }
        _state.update { it.copy(connectedPeers = connectedCount) }
    }

    private fun ensureFactoryReady() {
        if (!isFactoryInitialized) {
            synchronized(factoryInitLock) {
                if (!isFactoryInitialized) {
                    val options = PeerConnectionFactory.InitializationOptions
                        .builder(context)
                        .createInitializationOptions()
                    PeerConnectionFactory.initialize(options)
                    isFactoryInitialized = true
                }
            }
        }

        if (eglBase == null) {
            eglBase = EglBase.create()
        }

        if (peerConnectionFactory == null) {
            val eglContext = eglBase?.eglBaseContext
                ?: error("Missing EGL context")
            peerConnectionFactory = PeerConnectionFactory
                .builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglContext))
                .createPeerConnectionFactory()
        }
    }

    private fun ensureLocalVideoTrack() {
        if (localVideoTrack != null) return

        val factory = peerConnectionFactory ?: error("Factory not initialized")
        val eglContext = eglBase?.eglBaseContext ?: error("EGL base not initialized")

        val capturer = createCameraCapturer()
            ?: error("No available camera capturer for WebRTC")

        val textureHelper = SurfaceTextureHelper.create(
            WEBRTC_CAPTURE_THREAD_NAME,
            eglContext
        )
        val source = factory.createVideoSource(false)
        capturer.initialize(textureHelper, context, source.capturerObserver)
        capturer.startCapture(DEFAULT_CAPTURE_WIDTH, DEFAULT_CAPTURE_HEIGHT, DEFAULT_CAPTURE_FPS)

        val track = factory.createVideoTrack(LOCAL_VIDEO_TRACK_ID, source)
        track.setEnabled(true)

        videoCapturer = capturer
        surfaceTextureHelper = textureHelper
        videoSource = source
        localVideoTrack = track

        localRenderer?.let { renderer ->
            runCatching {
                track.addSink(renderer)
            }
        }
    }

    private fun createCameraCapturer(): VideoCapturer? {
        val enumerator = Camera2Enumerator(context)
        val deviceNames = enumerator.deviceNames

        val prioritizedNames = buildList {
            addAll(deviceNames.filter { enumerator.isFrontFacing(it) })
            addAll(deviceNames.filter { enumerator.isBackFacing(it) })
        }

        prioritizedNames.forEach { deviceName ->
            val capturer = enumerator.createCapturer(deviceName, null)
            if (capturer != null) {
                return capturer
            }
        }

        return null
    }

    private fun stopLocalVideo() {
        localRenderer?.let { renderer ->
            runCatching {
                localVideoTrack?.removeSink(renderer)
            }
        }
        runCatching {
            videoCapturer?.stopCapture()
        }
        runCatching {
            videoCapturer?.dispose()
        }
        runCatching {
            localVideoTrack?.setEnabled(false)
            localVideoTrack?.dispose()
        }
        runCatching {
            videoSource?.dispose()
        }
        runCatching {
            surfaceTextureHelper?.dispose()
        }

        videoCapturer = null
        localVideoTrack = null
        videoSource = null
        surfaceTextureHelper = null
    }

    private fun bindRemoteVideoTrack(track: VideoTrack) {
        if (remoteVideoTrack === track) return

        val previousTrack = remoteVideoTrack
        val renderer = remoteRenderer
        if (previousTrack != null && renderer != null) {
            runCatching {
                previousTrack.removeSink(renderer)
            }
        }

        remoteVideoTrack = track

        if (renderer != null) {
            runCatching {
                track.addSink(renderer)
            }
        }
    }

    private fun clearRemoteVideoTrack() {
        val renderer = remoteRenderer
        val track = remoteVideoTrack
        if (renderer != null && track != null) {
            runCatching {
                track.removeSink(renderer)
            }
        }
        remoteVideoTrack = null
    }

    private fun bindRemoteAudioTrack(track: RtcAudioTrack) {
        remoteAudioTrack = track
        track.setEnabled(!playbackMuted)
    }

    private fun clearRemoteAudioTrack() {
        remoteAudioTrack?.let { track ->
            runCatching {
                track.setEnabled(true)
            }
        }
        remoteAudioTrack = null
    }

    private fun offerConstraints(receiveVideo: Boolean): MediaConstraints {
        return MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
            mandatory.add(
                MediaConstraints.KeyValuePair(
                    "OfferToReceiveVideo",
                    receiveVideo.toString().lowercase()
                )
            )
        }
    }

    private fun answerConstraints(): MediaConstraints {
        return MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
        }
    }

    private fun reportError(message: String) {
        _state.update { it.copy(lastError = message) }
    }

    private data class PeerNode(
        val peerConnection: PeerConnection,
        var dataChannel: DataChannel? = null
    )

    private class SdpObserverAdapter(
        private val onCreateSuccess: (SessionDescription) -> Unit = {},
        private val onSetSuccess: () -> Unit = {},
        private val onError: (String) -> Unit = {}
    ) : SdpObserver {
        override fun onCreateSuccess(sessionDescription: SessionDescription?) {
            val description = sessionDescription
                ?: return onError("Missing SessionDescription")
            onCreateSuccess(description)
        }

        override fun onSetSuccess() {
            onSetSuccess.invoke()
        }

        override fun onCreateFailure(error: String?) {
            onError(error ?: "Unknown SDP create failure")
        }

        override fun onSetFailure(error: String?) {
            onError(error ?: "Unknown SDP set failure")
        }
    }

    private suspend fun PeerConnection.createOfferAwait(
        constraints: MediaConstraints
    ): SessionDescription {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            createOffer(
                SdpObserverAdapter(
                    onCreateSuccess = { description ->
                        continuation.resume(description) {}
                    },
                    onError = { error ->
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.failure(IllegalStateException(error)))
                        }
                    }
                ),
                constraints
            )
        }
    }

    private suspend fun PeerConnection.createAnswerAwait(
        constraints: MediaConstraints
    ): SessionDescription {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            createAnswer(
                SdpObserverAdapter(
                    onCreateSuccess = { description ->
                        continuation.resume(description) {}
                    },
                    onError = { error ->
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.failure(IllegalStateException(error)))
                        }
                    }
                ),
                constraints
            )
        }
    }

    private suspend fun PeerConnection.setLocalDescriptionAwait(description: SessionDescription) {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            setLocalDescription(
                SdpObserverAdapter(
                    onSetSuccess = {
                        continuation.resume(Unit) {}
                    },
                    onError = { error ->
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.failure(IllegalStateException(error)))
                        }
                    }
                ),
                description
            )
        }
    }

    private suspend fun PeerConnection.setRemoteDescriptionAwait(description: SessionDescription) {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            setRemoteDescription(
                SdpObserverAdapter(
                    onSetSuccess = {
                        continuation.resume(Unit) {}
                    },
                    onError = { error ->
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.failure(IllegalStateException(error)))
                        }
                    }
                ),
                description
            )
        }
    }

    private fun SessionDescription.toDomain(): WebRtcSessionDescription {
        val type = when (type) {
            SessionDescription.Type.OFFER -> OFFER_TYPE
            SessionDescription.Type.ANSWER -> ANSWER_TYPE
            SessionDescription.Type.PRANSWER -> "pranswer"
            SessionDescription.Type.ROLLBACK -> "rollback"
        }
        return WebRtcSessionDescription(type = type, sdp = description)
    }

    private fun WebRtcSessionDescription.toNative(): SessionDescription {
        val nativeType = when (type.lowercase()) {
            OFFER_TYPE -> SessionDescription.Type.OFFER
            ANSWER_TYPE -> SessionDescription.Type.ANSWER
            "pranswer" -> SessionDescription.Type.PRANSWER
            "rollback" -> SessionDescription.Type.ROLLBACK
            else -> SessionDescription.Type.OFFER
        }
        return SessionDescription(nativeType, sdp)
    }

    private fun IceCandidate.toDomain(): WebRtcIceCandidate {
        return WebRtcIceCandidate(
            candidate = sdp,
            sdpMid = sdpMid,
            sdpMLineIndex = sdpMLineIndex
        )
    }

    private fun WebRtcIceCandidate.toNative(): IceCandidate {
        return IceCandidate(sdpMid, sdpMLineIndex, candidate)
    }

    private fun ByteBuffer.readUtf8(): String {
        val copy = duplicate()
        val bytes = ByteArray(copy.remaining())
        copy.get(bytes)
        return bytes.toString(Charsets.UTF_8)
    }

    private companion object {
        val DEFAULT_ICE_SERVERS = listOf(
            "stun:stun.l.google.com:19302"
        )

        const val WEBRTC_CAPTURE_THREAD_NAME = "VisionX-WebRTC-Capture"
        const val DEFAULT_CAPTURE_WIDTH = 640
        const val DEFAULT_CAPTURE_HEIGHT = 480
        const val DEFAULT_CAPTURE_FPS = 15

        const val LOCAL_VIDEO_TRACK_ID = "visionx-local-video-track"
        const val LOCAL_MEDIA_STREAM_ID = "visionx-local-media-stream"
        const val INFERENCE_CHANNEL_LABEL = "visionx-inference"

        const val OFFER_TYPE = "offer"
        const val ANSWER_TYPE = "answer"

        private val factoryInitLock = Any()
        @Volatile
        private var isFactoryInitialized: Boolean = false
    }
}
