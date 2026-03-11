package com.lingyun.app.sensact

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CustomCredential
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.lingyun.sensact.runtime.data.RuntimeSessionState
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@Composable
fun MainRoute(
    viewModel: MainViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.onSystemPermissionChanged()
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.onSystemPermissionChanged()
    }
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onScreenCaptureAuthorizationResult(result.resultCode, result.data)
    }

    LaunchedEffect(uiState.message) {
        uiState.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    MainScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onSignIn = {
            if (activity == null) return@MainScreen
            scope.launch {
                runCatching {
                    requestGoogleIdToken(activity, viewModel.config.googleWebClientId)
                }.onSuccess(viewModel::signInWithGoogleIdToken)
                    .onFailure { error ->
                        val message = when (error) {
                            is NoCredentialException -> {
                                "No Google account credential is available. Add a Google account on this device or re-enable Google Play Services sign-in, then try again."
                            }

                            else -> error.message ?: "Google sign-in failed."
                        }
                        snackbarHostState.showSnackbar(message)
                    }
            }
        },
        onSignOut = viewModel::signOut,
        onRefresh = viewModel::refreshRuntime,
        onRequestCameraPermission = {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        },
        onRequestContactsPermission = {
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        },
        onAuthorizeScreenCapture = {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    uiState: MainUiState,
    snackbarHostState: SnackbarHostState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onRefresh: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onAuthorizeScreenCapture: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sensact Debug Console") },
                actions = {
                    TextButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.padding(2.dp))
                        Text("Sync")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.isWorking) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            when (val session = uiState.sessionState) {
                RuntimeSessionState.Initializing -> LoadingCard()
                is RuntimeSessionState.SignedOut, is RuntimeSessionState.Error -> SignInCard(
                    onSignIn = onSignIn,
                    isWorking = uiState.isWorking,
                    message = (session as? RuntimeSessionState.Error)?.message,
                )

                is RuntimeSessionState.SignedIn -> {
                    DeviceCard(uiState)
                    PermissionCard(
                        permissionSummary = uiState.permissionSummary,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onRequestContactsPermission = onRequestContactsPermission,
                        onAuthorizeScreenCapture = onAuthorizeScreenCapture,
                    )
                    CapabilityCard(uiState.capabilityAvailability)
                    JobCard(uiState)
                    DiagnosticsCard(uiState)
                    OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                        Spacer(modifier = Modifier.padding(4.dp))
                        Text("Sign out")
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingCard() {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator()
            Text("Initializing runtime…", style = MaterialTheme.typography.titleMedium)
            Text("Checking Supabase session and preparing the Android runtime.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SignInCard(
    onSignIn: () -> Unit,
    isWorking: Boolean,
    message: String?,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.AccountCircle, contentDescription = null)
            Text("Google sign-in required", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "This debug console signs the device into Supabase, registers the Android runtime, and starts listening for device jobs.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!message.isNullOrBlank()) {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Button(onClick = onSignIn, enabled = !isWorking, modifier = Modifier.fillMaxWidth()) {
                Text("Continue with Google")
            }
        }
    }
}

@Composable
private fun DeviceCard(uiState: MainUiState) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Device", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            KeyValue("Phase", uiState.coordinatorPhase.name)
            KeyValue("User", (uiState.sessionState as? RuntimeSessionState.SignedIn)?.userId.orEmpty())
            KeyValue("Email", (uiState.sessionState as? RuntimeSessionState.SignedIn)?.email ?: "n/a")
            KeyValue("Device ID", uiState.deviceState?.deviceId ?: "not registered")
            KeyValue("Last Seen", uiState.deviceState?.lastSeenAtIso ?: "n/a")
        }
    }
}

@Composable
private fun PermissionCard(
    permissionSummary: Map<String, String>,
    onRequestCameraPermission: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onAuthorizeScreenCapture: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Permissions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            KeyValue("Camera", permissionSummary["camera"] ?: "unknown")
            KeyValue("Contacts", permissionSummary["contacts"] ?: "unknown")
            KeyValue("Screen Capture", permissionSummary["screen_capture"] ?: "unknown")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRequestCameraPermission) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(modifier = Modifier.padding(4.dp))
                    Text("Grant Camera")
                }
                OutlinedButton(onClick = onRequestContactsPermission) {
                    Icon(Icons.Default.Contacts, contentDescription = null)
                    Spacer(modifier = Modifier.padding(4.dp))
                    Text("Grant Contacts")
                }
                OutlinedButton(onClick = onAuthorizeScreenCapture) {
                    Icon(Icons.AutoMirrored.Filled.ScreenShare, contentDescription = null)
                    Spacer(modifier = Modifier.padding(4.dp))
                    Text("Authorize Screen")
                }
            }
        }
    }
}

@Composable
private fun CapabilityCard(capabilities: Map<String, String>) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Capabilities", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            listOf(
                "vision.camera_capture",
                "contacts.find_contact",
                "device.screen_capture",
            ).forEach { key ->
                KeyValue(key, capabilities[key] ?: "unknown")
            }
        }
    }
}

@Composable
private fun JobCard(uiState: MainUiState) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Recent Jobs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (uiState.recentJobs.isEmpty()) {
                Text("No jobs received yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
                uiState.recentJobs.forEach { job ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(job.capabilityKey, fontWeight = FontWeight.SemiBold)
                            KeyValue("Status", job.status)
                            job.summary?.let { KeyValue("Summary", it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(uiState: MainUiState) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Diagnostics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (uiState.logs.isEmpty()) {
                Text("No runtime logs yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
                uiState.logs.take(8).forEach { entry ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(entry.level.uppercase(), style = MaterialTheme.typography.labelMedium)
                        Text(entry.message, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyValue(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private suspend fun requestGoogleIdToken(
    activity: ComponentActivity,
    webClientId: String,
): String {
    val credentialManager = CredentialManager.create(activity)
    val googleSignInOption = GetSignInWithGoogleOption.Builder(
        serverClientId = webClientId,
    )
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleSignInOption)
        .build()

    val result = credentialManager.getCredential(
        context = activity,
        request = request,
    )
    val credential = result.credential
    if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
    error("Google ID token credential not returned.")
}
