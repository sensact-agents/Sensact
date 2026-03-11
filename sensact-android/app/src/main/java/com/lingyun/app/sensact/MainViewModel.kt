package com.lingyun.app.sensact

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lingyun.sensact.runtime.capability.PermissionMonitor
import com.lingyun.sensact.runtime.capability.ScreenCaptureAuthorizationStore
import com.lingyun.sensact.runtime.core.RuntimeCoordinator
import com.lingyun.sensact.runtime.core.RuntimeCoordinatorState
import com.lingyun.sensact.runtime.core.RuntimePhase
import com.lingyun.sensact.runtime.core.SessionManager
import com.lingyun.sensact.runtime.data.RuntimeDeviceState
import com.lingyun.sensact.runtime.data.RuntimeSessionState
import com.lingyun.sensact.runtime.data.SensactRuntimeConfig
import com.lingyun.sensact.runtime.diagnostics.RecentJobSummary
import com.lingyun.sensact.runtime.diagnostics.RuntimeDiagnostics
import com.lingyun.sensact.runtime.diagnostics.RuntimeLogEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val coordinatorPhase: RuntimePhase = RuntimePhase.IDLE,
    val sessionState: RuntimeSessionState = RuntimeSessionState.Initializing,
    val deviceState: RuntimeDeviceState? = null,
    val permissionSummary: Map<String, String> = emptyMap(),
    val capabilityAvailability: Map<String, String> = emptyMap(),
    val recentJobs: List<RecentJobSummary> = emptyList(),
    val logs: List<RuntimeLogEntry> = emptyList(),
    val isWorking: Boolean = false,
    val message: String? = null,
)

class MainViewModel(
    val config: SensactRuntimeConfig,
    private val sessionManager: SessionManager,
    private val runtimeCoordinator: RuntimeCoordinator,
    private val permissionMonitor: PermissionMonitor,
    private val screenCaptureAuthorizationStore: ScreenCaptureAuthorizationStore,
    private val diagnostics: RuntimeDiagnostics,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = mutableUiState.asStateFlow()

    init {
        runtimeCoordinator.start()
        viewModelScope.launch {
            combine(
                runtimeCoordinator.state,
                diagnostics.permissionSummary,
                diagnostics.capabilityAvailability,
                diagnostics.recentJobs,
                diagnostics.logs,
            ) { coordinatorState, permissionSummary, capabilityAvailability, recentJobs, logs ->
                coordinatorState to DashboardSnapshot(
                    permissionSummary = permissionSummary,
                    capabilityAvailability = capabilityAvailability,
                    recentJobs = recentJobs,
                    logs = logs,
                )
            }.collect { (coordinatorState, dashboard) ->
                mutableUiState.update { current ->
                    current.copy(
                        coordinatorPhase = coordinatorState.phase,
                        sessionState = coordinatorState.sessionState,
                        deviceState = coordinatorState.deviceState,
                        permissionSummary = dashboard.permissionSummary,
                        capabilityAvailability = dashboard.capabilityAvailability,
                        recentJobs = dashboard.recentJobs,
                        logs = dashboard.logs,
                        message = coordinatorState.lastError ?: current.message,
                    )
                }
            }
        }
    }

    fun signInWithGoogleIdToken(idToken: String) {
        viewModelScope.launch {
            setWorking(true)
            runCatching {
                sessionManager.signInWithGoogleIdToken(idToken)
            }.onSuccess {
                mutableUiState.update { it.copy(message = "Signed in successfully.") }
            }.onFailure { error ->
                mutableUiState.update { it.copy(message = error.message ?: "Google sign-in failed.") }
                diagnostics.record("Google sign-in failed: ${error.message}", level = "error")
            }
            setWorking(false)
        }
    }

    fun signOut() {
        viewModelScope.launch {
            setWorking(true)
            screenCaptureAuthorizationStore.clear()
            permissionMonitor.refresh()
            sessionManager.signOut()
            mutableUiState.update { it.copy(message = "Signed out.") }
            setWorking(false)
        }
    }

    fun refreshRuntime() {
        viewModelScope.launch {
            setWorking(true)
            permissionMonitor.refresh()
            runCatching { runtimeCoordinator.refresh() }
                .onFailure { error ->
                    diagnostics.record("Runtime refresh failed: ${error.message}", level = "error")
                    mutableUiState.update { it.copy(message = error.message ?: "Runtime refresh failed.") }
                }
            setWorking(false)
        }
    }

    fun onSystemPermissionChanged() {
        viewModelScope.launch {
            permissionMonitor.refresh()
            runtimeCoordinator.refresh()
        }
    }

    fun onScreenCaptureAuthorizationResult(resultCode: Int, data: Intent?) {
        viewModelScope.launch {
            screenCaptureAuthorizationStore.updateGrant(resultCode, data)
            permissionMonitor.refresh()
            runtimeCoordinator.onScreenCaptureAuthorizationChanged()
            mutableUiState.update {
                it.copy(
                    message = if (data != null) "Screen capture authorized." else "Screen capture authorization cleared.",
                )
            }
        }
    }

    fun clearMessage() {
        mutableUiState.update { it.copy(message = null) }
    }

    private fun setWorking(value: Boolean) {
        mutableUiState.update { it.copy(isWorking = value) }
    }

    private data class DashboardSnapshot(
        val permissionSummary: Map<String, String>,
        val capabilityAvailability: Map<String, String>,
        val recentJobs: List<RecentJobSummary>,
        val logs: List<RuntimeLogEntry>,
    )
}
