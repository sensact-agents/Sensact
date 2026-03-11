package com.lingyun.sensact.runtime.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

interface AuthRepository {
    val sessionState: StateFlow<RuntimeSessionState>
    suspend fun initialize()
    suspend fun signInWithGoogleIdToken(idToken: String, accessToken: String? = null)
    suspend fun signOut()
    fun currentUserIdOrNull(): String?
    fun currentAccessTokenOrNull(): String?
}

class SupabaseAuthRepository(
    private val supabaseClient: SupabaseClient,
) : AuthRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _sessionState = MutableStateFlow<RuntimeSessionState>(RuntimeSessionState.Initializing)

    override val sessionState: StateFlow<RuntimeSessionState> = _sessionState.asStateFlow()

    init {
        scope.launch {
            supabaseClient.auth.sessionStatus.collectLatest { status ->
                _sessionState.value = status.toRuntimeSessionState()
            }
        }
    }

    override suspend fun initialize() {
        supabaseClient.auth.loadFromStorage()
        runCatching {
            if (supabaseClient.auth.currentSessionOrNull() != null) {
                supabaseClient.auth.retrieveUserForCurrentSession(updateSession = true)
            }
        }.onFailure { error ->
            _sessionState.value = RuntimeSessionState.Error(error.message ?: "Failed to initialize auth session.")
        }
    }

    override suspend fun signInWithGoogleIdToken(idToken: String, accessToken: String?) {
        supabaseClient.auth.signInWith(IDToken) {
            this.idToken = idToken
            provider = Google
            this.accessToken = accessToken
        }
        val user = supabaseClient.auth.retrieveUserForCurrentSession(updateSession = true)
        val session = supabaseClient.auth.currentSessionOrNull()
        if (session != null) {
            _sessionState.value = RuntimeSessionState.SignedIn(
                userId = user.id,
                email = user.email,
                accessToken = session.accessToken,
            )
        }
        try {
            supabaseClient.realtime.setAuth(supabaseClient.auth.currentAccessTokenOrNull())
        } catch (_: Throwable) {
        }
    }

    override suspend fun signOut() {
        supabaseClient.auth.signOut()
        try {
            supabaseClient.realtime.setAuth(null)
        } catch (_: Throwable) {
        }
        _sessionState.value = RuntimeSessionState.SignedOut
    }

    override fun currentUserIdOrNull(): String? = when (val state = sessionState.value) {
        is RuntimeSessionState.SignedIn -> state.userId
        else -> null
    }

    override fun currentAccessTokenOrNull(): String? = when (val state = sessionState.value) {
        is RuntimeSessionState.SignedIn -> state.accessToken
        else -> null
    }

    private fun SessionStatus.toRuntimeSessionState(): RuntimeSessionState = when (this) {
        SessionStatus.Initializing -> RuntimeSessionState.Initializing
        is SessionStatus.Authenticated -> RuntimeSessionState.SignedIn(
            userId = session.user?.id.orEmpty(),
            email = session.user?.email,
            accessToken = session.accessToken,
        )

        is SessionStatus.NotAuthenticated -> RuntimeSessionState.SignedOut
        is SessionStatus.RefreshFailure -> RuntimeSessionState.Error("Session refresh failed.")
    }
}
