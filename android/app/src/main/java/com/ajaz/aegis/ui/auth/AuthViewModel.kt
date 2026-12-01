package com.ajaz.aegis.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ajaz.aegis.AppContainer
import com.ajaz.aegis.data.auth.AuthRepository
import com.ajaz.aegis.data.auth.AuthResult
import com.ajaz.aegis.data.auth.AuthState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthScreenKind { SignIn, SignUp, Verify, Forgot, NewPassword }

data class AuthUi(
    val screen: AuthScreenKind = AuthScreenKind.SignIn,
    val email: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val resendIn: Int = 0
)

class AuthViewModel(container: AppContainer) : ViewModel() {
    private val auth = container.auth
    private val _ui = MutableStateFlow(AuthUi())
    val ui: StateFlow<AuthUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            auth.state.collect { st ->
                when (st) {
                    is AuthState.NeedsVerification -> _ui.update { it.copy(screen = AuthScreenKind.Verify, email = st.email, busy = false) }
                    AuthState.Recovery -> _ui.update { it.copy(screen = AuthScreenKind.NewPassword, busy = false, error = null) }
                    is AuthState.SignedOut -> _ui.update {
                        val away = it.screen == AuthScreenKind.Verify || it.screen == AuthScreenKind.NewPassword
                        it.copy(screen = if (away) AuthScreenKind.SignIn else it.screen, busy = false, error = st.message ?: it.error)
                    }
                    else -> Unit
                }
            }
        }
    }

    fun go(screen: AuthScreenKind, email: String? = null) =
        _ui.update { it.copy(screen = screen, error = null, info = null, email = email ?: it.email) }

    private fun valid(email: String) = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$").matches(email)

    private fun run(block: suspend () -> AuthResult) {
        _ui.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            when (val r = block()) {
                AuthResult.Ok -> _ui.update { it.copy(busy = false) }
                is AuthResult.Info -> _ui.update { it.copy(busy = false, info = r.message) }
                is AuthResult.Error -> _ui.update { it.copy(busy = false, error = r.message) }
            }
        }
    }

    private fun fail(msg: String) = _ui.update { it.copy(error = msg, info = null) }

    fun signIn(email: String, password: String) {
        val e = email.trim()
        if (!valid(e)) return fail("Enter a valid email address.")
        if (password.isEmpty()) return fail("Enter your password.")
        _ui.update { it.copy(email = e) }
        run { auth.signIn(e, password) }
    }

    fun signUp(email: String, p1: String, p2: String) {
        val e = email.trim()
        if (!valid(e)) return fail("Enter a valid email address.")
        if (p1.length < AuthRepository.MIN_PASSWORD) return fail("Use at least ${AuthRepository.MIN_PASSWORD} characters for your password.")
        if (p1 != p2) return fail("The two passwords don’t match.")
        _ui.update { it.copy(email = e) }
        run { auth.signUp(e, p1) }
    }

    fun forgot(email: String) {
        val e = email.trim()
        if (!valid(e)) return fail("Enter a valid email address.")
        _ui.update { it.copy(email = e) }
        run { auth.sendPasswordReset(e) }
    }

    fun newPassword(p1: String, p2: String) {
        if (p1.length < AuthRepository.MIN_PASSWORD) return fail("Use at least ${AuthRepository.MIN_PASSWORD} characters.")
        if (p1 != p2) return fail("The two passwords don’t match.")
        run { auth.setNewPassword(p1) }
    }

    fun resend() {
        val email = _ui.value.email
        if (_ui.value.resendIn > 0 || email.isBlank()) return
        run { auth.resendVerification(email) }
        viewModelScope.launch {
            for (left in 30 downTo 1) { _ui.update { it.copy(resendIn = left) }; delay(1000) }
            _ui.update { it.copy(resendIn = 0) }
        }
    }

    /** URL to open in the browser for Google sign-in (PKCE). Null when the build has no Supabase settings. */
    fun googleUrl(): String? {
        val url = auth.googleSignInUrl()
        if (url == null) fail(AuthRepository.NOT_CONFIGURED)
        return url
    }
}
