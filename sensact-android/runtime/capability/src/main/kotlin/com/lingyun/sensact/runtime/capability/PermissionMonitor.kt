package com.lingyun.sensact.runtime.capability

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object RuntimeBlockedReasons {
    const val CAMERA_PERMISSION_DENIED = "camera_permission_denied"
    const val CONTACTS_PERMISSION_DENIED = "contacts_permission_denied"
    const val SCREEN_CAPTURE_NOT_AUTHORIZED = "screen_capture_not_authorized"
}

data class RuntimePermissionState(
    val cameraGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val screenCaptureAuthorized: Boolean = false,
) {
    fun blockedReasonFor(capabilityKey: String): String? = when (capabilityKey) {
        "vision.camera_capture" -> if (cameraGranted) null else RuntimeBlockedReasons.CAMERA_PERMISSION_DENIED
        "contacts.find_contact" -> if (contactsGranted) null else RuntimeBlockedReasons.CONTACTS_PERMISSION_DENIED
        "device.screen_capture" -> if (screenCaptureAuthorized) null else RuntimeBlockedReasons.SCREEN_CAPTURE_NOT_AUTHORIZED
        else -> null
    }
}

interface PermissionMonitor {
    val state: StateFlow<RuntimePermissionState>
    fun currentState(): RuntimePermissionState
    fun blockedReasonFor(capabilityKey: String): String?
    fun refresh() = Unit
}

class MutablePermissionMonitor(
    initialState: RuntimePermissionState = RuntimePermissionState(),
) : PermissionMonitor {

    private val mutableState = MutableStateFlow(initialState)

    override val state: StateFlow<RuntimePermissionState> = mutableState.asStateFlow()

    override fun currentState(): RuntimePermissionState = state.value

    override fun blockedReasonFor(capabilityKey: String): String? = currentState().blockedReasonFor(capabilityKey)

    fun update(
        cameraGranted: Boolean = currentState().cameraGranted,
        contactsGranted: Boolean = currentState().contactsGranted,
        screenCaptureAuthorized: Boolean = currentState().screenCaptureAuthorized,
    ) {
        mutableState.value = RuntimePermissionState(
            cameraGranted = cameraGranted,
            contactsGranted = contactsGranted,
            screenCaptureAuthorized = screenCaptureAuthorized,
        )
    }
}
