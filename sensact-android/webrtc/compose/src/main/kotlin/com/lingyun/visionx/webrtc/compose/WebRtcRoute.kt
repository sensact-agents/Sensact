package com.lingyun.visionx.webrtc.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lingyun.visionx.webrtc.core.model.RoomTokenRole
import com.lingyun.visionx.webrtc.core.model.StreamMode
import com.lingyun.visionx.webrtc.core.model.WebRtcRoom
import org.koin.androidx.compose.koinViewModel
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable
fun WebRtcRoute(
    onNavigateBack: () -> Unit,
    viewModel: WebRtcViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardManager = LocalClipboardManager.current

    LaunchedEffect(uiState.transientMessage) {
        uiState.transientMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearTransientMessage()
        }
    }

    when (uiState.screen) {
        WebRtcScreen.HUB -> {
            WebRtcHubScreen(
                uiState = uiState,
                snackbarHostState = snackbarHostState,
                onNavigateBack = onNavigateBack,
                onRefreshRooms = viewModel::refreshRooms,
                onSendVideoChanged = viewModel::setSendVideo,
                onSendInferenceChanged = viewModel::setSendInference,
                onHostRoomPrivateChanged = viewModel::setHostRoomPrivate,
                onStartHost = viewModel::startHostRoom,
                onOpenViewerRoom = viewModel::openViewerRoom,
                onTokenRoomIdChanged = viewModel::setTokenRoomIdInput,
                onTokenExpireChanged = viewModel::setTokenExpireMinutes,
                onTokenRoleChanged = viewModel::setTokenRole,
                onGenerateToken = viewModel::generateRoomToken,
                onCopyToken = { token ->
                    clipboardManager.setText(AnnotatedString(token))
                    viewModel.clearTransientMessage()
                },
                onJoinRoomIdChanged = viewModel::setJoinRoomIdInput,
                onJoinTokenChanged = viewModel::setJoinTokenInput,
                onJoinWithToken = viewModel::joinWithToken
            )
        }

        WebRtcScreen.HOST_STUDIO -> {
            HostStudioScreen(
                uiState = uiState,
                snackbarHostState = snackbarHostState,
                onBack = viewModel::leaveCurrentRoom,
                onEnterFullscreen = viewModel::enterFullscreen,
                onToggleOrientation = viewModel::toggleOrientation,
                onGenerateToken = viewModel::generateRoomToken,
                onSendSampleInference = viewModel::sendSampleInferenceResult,
                onAttachLocalRenderer = viewModel::attachLocalRenderer,
                onDetachLocalRenderer = viewModel::detachLocalRenderer
            )
        }

        WebRtcScreen.HOST_FULLSCREEN -> {
            HostFullscreenScreen(
                uiState = uiState,
                onExitFullscreen = viewModel::exitFullscreen,
                onAttachLocalRenderer = viewModel::attachLocalRenderer,
                onDetachLocalRenderer = viewModel::detachLocalRenderer
            )
        }

        WebRtcScreen.VIEWER_ROOM -> {
            ViewerRoomScreen(
                uiState = uiState,
                snackbarHostState = snackbarHostState,
                onBack = viewModel::leaveCurrentRoom,
                onEnterFullscreen = viewModel::enterFullscreen,
                onToggleOrientation = viewModel::toggleOrientation,
                onAttachRemoteRenderer = viewModel::attachRemoteRenderer,
                onDetachRemoteRenderer = viewModel::detachRemoteRenderer
            )
        }

        WebRtcScreen.VIEWER_FULLSCREEN -> {
            ViewerFullscreenScreen(
                uiState = uiState,
                onToggleMute = viewModel::toggleMute,
                onExitFullscreen = viewModel::exitFullscreen,
                onAttachRemoteRenderer = viewModel::attachRemoteRenderer,
                onDetachRemoteRenderer = viewModel::detachRemoteRenderer
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebRtcHubScreen(
    uiState: WebRtcUiState,
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    onRefreshRooms: () -> Unit,
    onSendVideoChanged: (Boolean) -> Unit,
    onSendInferenceChanged: (Boolean) -> Unit,
    onHostRoomPrivateChanged: (Boolean) -> Unit,
    onStartHost: () -> Unit,
    onOpenViewerRoom: (WebRtcRoom) -> Unit,
    onTokenRoomIdChanged: (String) -> Unit,
    onTokenExpireChanged: (Int) -> Unit,
    onTokenRoleChanged: (RoomTokenRole) -> Unit,
    onGenerateToken: () -> Unit,
    onCopyToken: (String) -> Unit,
    onJoinRoomIdChanged: (String) -> Unit,
    onJoinTokenChanged: (String) -> Unit,
    onJoinWithToken: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Live Hub") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshRooms) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Host Stream Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = uiState.sendVideo, onCheckedChange = onSendVideoChanged)
                            Text("Send Video")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = uiState.sendInference, onCheckedChange = onSendInferenceChanged)
                            Text("Send Inference Result")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = uiState.hostRoomPrivate, onCheckedChange = onHostRoomPrivateChanged)
                            Text(if (uiState.hostRoomPrivate) "Private Room" else "Public Room")
                        }
                        Button(onClick = onStartHost, modifier = Modifier.fillMaxWidth()) {
                            Text("Start as Host")
                        }
                    }
                }
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Create Room Token", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Generate a short-lived access token for private viewers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = uiState.tokenRoomIdInput,
                            onValueChange = onTokenRoomIdChanged,
                            label = { Text("Room ID") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Expire In")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15, 30, 60).forEach { minute ->
                                    FilterChip(
                                        selected = uiState.tokenExpireMinutes == minute,
                                        onClick = { onTokenExpireChanged(minute) },
                                        label = { Text("${minute}m") }
                                    )
                                }
                            }
                        }
                        Text("Role")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uiState.selectedTokenRole == RoomTokenRole.VIEWER,
                                onClick = { onTokenRoleChanged(RoomTokenRole.VIEWER) },
                                label = { Text("Viewer") }
                            )
                            FilterChip(
                                selected = uiState.selectedTokenRole == RoomTokenRole.OPERATOR,
                                onClick = { onTokenRoleChanged(RoomTokenRole.OPERATOR) },
                                label = { Text("Operator") }
                            )
                        }
                        Button(onClick = onGenerateToken, modifier = Modifier.fillMaxWidth()) {
                            Text("Generate Token")
                        }

                        uiState.generatedToken?.let { token ->
                            OutlinedTextField(
                                value = token.token,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Token") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onCopyToken(token.token) }) {
                                    Text("Copy")
                                }
                                AssistChip(
                                    onClick = { onJoinRoomIdChanged(token.roomId) },
                                    label = { Text("Use Room") }
                                )
                            }
                        }
                    }
                }
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Join Private Room", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = uiState.joinRoomIdInput,
                            onValueChange = onJoinRoomIdChanged,
                            label = { Text("Room ID") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = uiState.joinTokenInput,
                            onValueChange = onJoinTokenChanged,
                            label = { Text("Room Token") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(onClick = onJoinWithToken, modifier = Modifier.fillMaxWidth()) {
                            Text("Join with Token")
                        }
                    }
                }
            }

            item {
                Text("Available Rooms", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }

            if (uiState.rooms.isEmpty()) {
                item {
                    Text(
                        "No active rooms",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uiState.rooms, key = { it.id }) { room ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(room.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${if (room.isPrivate) "Private" else "Public"} · ${room.streamMode.toDisplayText()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onOpenViewerRoom(room) }) {
                                    Text("Join Room")
                                }
                                AssistChip(onClick = { onTokenRoomIdChanged(room.id) }, label = { Text("Use for Token") })
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
                if (uiState.isLoading) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostStudioScreen(
    uiState: WebRtcUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onToggleOrientation: () -> Unit,
    onGenerateToken: () -> Unit,
    onSendSampleInference: () -> Unit,
    onAttachLocalRenderer: (SurfaceViewRenderer) -> Unit,
    onDetachLocalRenderer: (SurfaceViewRenderer) -> Unit
) {
    val room = uiState.activeRoom
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Host Studio") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onToggleOrientation) {
                        Icon(Icons.Default.Cached, contentDescription = "Toggle orientation")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uiState.runtimeState.sendVideo) {
                WebRtcVideoSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    mirror = true,
                    onAttachRenderer = onAttachLocalRenderer,
                    onDetachRenderer = onDetachLocalRenderer
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(Color(0xFF111827)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Host Stream Preview Disabled", color = Color.White)
                }
            }
            room?.let {
                Text("Room: ${it.id}")
                Text("Mode: ${it.streamMode.toDisplayText()}")
            }
            Text("Peers connected: ${uiState.runtimeState.connectedPeers}")
            Text(
                "SDP local=${uiState.runtimeState.localSdpPublished}, remote=${uiState.runtimeState.remoteSdpApplied}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onGenerateToken, modifier = Modifier.weight(1f)) {
                    Text("Generate Token")
                }
                Button(onClick = onEnterFullscreen, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Fullscreen, contentDescription = null)
                    Spacer(modifier = Modifier.weight(1f, fill = false))
                    Text("Fullscreen")
                }
            }
            Button(onClick = onSendSampleInference, modifier = Modifier.fillMaxWidth()) {
                Text("Send Sample Inference")
            }
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text("End Room")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerRoomScreen(
    uiState: WebRtcUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onToggleOrientation: () -> Unit,
    onAttachRemoteRenderer: (SurfaceViewRenderer) -> Unit,
    onDetachRemoteRenderer: (SurfaceViewRenderer) -> Unit
) {
    val room = uiState.activeRoom
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Viewer Room") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onToggleOrientation) {
                        Icon(Icons.Default.Cached, contentDescription = "Toggle orientation")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uiState.runtimeState.receiveVideo) {
                WebRtcVideoSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    mirror = false,
                    onAttachRenderer = onAttachRemoteRenderer,
                    onDetachRenderer = onDetachRemoteRenderer
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .background(Color(0xFF111827)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Remote Video Not Enabled", color = Color.White)
                }
            }
            room?.let {
                Text("Room: ${it.id}")
                Text("Mode: ${it.streamMode.toDisplayText()}")
            }
            Text("Peers connected: ${uiState.runtimeState.connectedPeers}")
            uiState.runtimeState.lastIncomingInference?.let { payload ->
                Text(
                    "Inference: $payload",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = onEnterFullscreen, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Fullscreen, contentDescription = null)
                Text(" View Fullscreen")
            }
        }
    }
}

@Composable
private fun HostFullscreenScreen(
    uiState: WebRtcUiState,
    onExitFullscreen: () -> Unit,
    onAttachLocalRenderer: (SurfaceViewRenderer) -> Unit,
    onDetachLocalRenderer: (SurfaceViewRenderer) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.runtimeState.sendVideo) {
            WebRtcVideoSurface(
                modifier = Modifier.fillMaxSize(),
                mirror = true,
                onAttachRenderer = onAttachLocalRenderer,
                onDetachRenderer = onDetachLocalRenderer
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B1020)),
                contentAlignment = Alignment.Center
            ) {
                Text("Host Preview Disabled", color = Color.White)
            }
        }

        Text(
            text = uiState.activeRoom?.name ?: "HostRoom",
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        )

        IconButton(
            onClick = onExitFullscreen,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FullscreenExit,
                contentDescription = "Exit fullscreen",
                tint = Color.White
            )
        }
    }
}

@Composable
private fun ViewerFullscreenScreen(
    uiState: WebRtcUiState,
    onToggleMute: () -> Unit,
    onExitFullscreen: () -> Unit,
    onAttachRemoteRenderer: (SurfaceViewRenderer) -> Unit,
    onDetachRemoteRenderer: (SurfaceViewRenderer) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.runtimeState.receiveVideo) {
            WebRtcVideoSurface(
                modifier = Modifier.fillMaxSize(),
                mirror = false,
                onAttachRenderer = onAttachRemoteRenderer,
                onDetachRenderer = onDetachRemoteRenderer
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B1020)),
                contentAlignment = Alignment.Center
            ) {
                Text("Inference-Only Stream", color = Color.White)
            }
        }

        if (uiState.overlayVisibleInFullscreen) {
            Text(
                text = uiState.activeRoom?.name ?: "ViewRoom",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
            )
        }

        IconButton(
            onClick = onToggleMute,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
        ) {
            Icon(
                imageVector = if (uiState.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = "Toggle sound",
                tint = Color.White
            )
        }

        IconButton(
            onClick = onExitFullscreen,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FullscreenExit,
                contentDescription = "Exit fullscreen",
                tint = Color.White
            )
        }
    }
}

@Composable
private fun WebRtcVideoSurface(
    modifier: Modifier,
    mirror: Boolean,
    onAttachRenderer: (SurfaceViewRenderer) -> Unit,
    onDetachRenderer: (SurfaceViewRenderer) -> Unit
) {
    val context = LocalContext.current
    val holder = remember(context, mirror) {
        WebRtcRendererHolder(
            context = context,
            mirror = mirror
        )
    }

    DisposableEffect(holder) {
        onAttachRenderer(holder.renderer)
        onDispose {
            onDetachRenderer(holder.renderer)
            holder.release()
        }
    }

    AndroidView(
        factory = { holder.renderer },
        modifier = modifier,
        update = {}
    )
}

private class WebRtcRendererHolder(
    context: android.content.Context,
    mirror: Boolean
) {
    private val eglBase: EglBase = EglBase.create()
    val renderer: SurfaceViewRenderer = SurfaceViewRenderer(context).apply {
        init(eglBase.eglBaseContext, null)
        setEnableHardwareScaler(true)
        setMirror(mirror)
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
    }

    fun release() {
        runCatching {
            renderer.clearImage()
        }
        runCatching {
            renderer.release()
        }
        runCatching {
            eglBase.release()
        }
    }
}

private fun StreamMode.toDisplayText(): String = when (this) {
    StreamMode.VIDEO_ONLY -> "VIDEO_ONLY"
    StreamMode.VIDEO_AND_INFERENCE -> "VIDEO+RESULT"
    StreamMode.INFERENCE_ONLY -> "RESULT_ONLY"
}
