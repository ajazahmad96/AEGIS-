package com.ajaz.aegis.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ajaz.aegis.ui.AppViewModelProvider
import com.ajaz.aegis.ui.components.LogoMark
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.settings.Card
import com.ajaz.aegis.ui.settings.fieldColors
import com.ajaz.aegis.ui.theme.Aegis

/** Sign-in / sign-up / verify / forgot / new-password. Uses the same theme, cards, fields and buttons as Settings. */
@Composable
fun AuthScreen() {
    val vm: AuthViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val ui by vm.ui.collectAsStateWithLifecycle()
    val colors = Aegis.colors
    val uriHandler = LocalUriHandler.current
    var email by rememberSaveable(ui.screen, ui.email) { mutableStateOf(ui.email) }
    var pass by rememberSaveable(ui.screen) { mutableStateOf("") }
    var pass2 by rememberSaveable(ui.screen) { mutableStateOf("") }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LogoMark(84.dp)
                Text("AEGIS", fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 7.sp, color = colors.ink)
                Text(
                    when (ui.screen) {
                        AuthScreenKind.SignIn -> "Sign in to continue"
                        AuthScreenKind.SignUp -> "Create your AEGIS account"
                        AuthScreenKind.Verify -> "Verify your email"
                        AuthScreenKind.Forgot -> "Reset your password"
                        AuthScreenKind.NewPassword -> "Choose a new password"
                    },
                    color = colors.muted, fontSize = 15.sp
                )
                Spacer(Modifier.height(2.dp))

                when (ui.screen) {
                    AuthScreenKind.Verify -> Card {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Check your email", fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                            Text(
                                "We sent a confirmation link to ${ui.email}. Open it to verify your address, then sign in. Your account isn’t active until you do.",
                                fontSize = 13.5.sp, color = colors.muted, lineHeight = 19.sp
                            )
                        }
                    }
                    else -> Card {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (ui.screen != AuthScreenKind.NewPassword) {
                                OutlinedTextField(
                                    email, { email = it.take(254) }, label = { Text("Email") }, singleLine = true, shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors(), modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                                )
                            }
                            if (ui.screen != AuthScreenKind.Forgot) {
                                OutlinedTextField(
                                    pass, { pass = it.take(128) }, label = { Text(if (ui.screen == AuthScreenKind.NewPassword) "New password" else "Password") },
                                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                                )
                            }
                            if (ui.screen == AuthScreenKind.SignUp || ui.screen == AuthScreenKind.NewPassword) {
                                OutlinedTextField(
                                    pass2, { pass2 = it.take(128) }, label = { Text("Confirm password") }, singleLine = true, shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors(), modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                                )
                            }
                        }
                    }
                }

                ui.error?.let { Text(it, color = colors.danger, fontSize = 14.sp, textAlign = TextAlign.Center) }
                ui.info?.let { Text(it, color = colors.success, fontSize = 14.sp, textAlign = TextAlign.Center) }

                when (ui.screen) {
                    AuthScreenKind.SignIn -> {
                        AuthButton("Sign in", busy = ui.busy) { vm.signIn(email, pass) }
                        Divider("or")
                        AuthButton("Continue with Google", ghost = true, busy = ui.busy) { vm.googleUrl()?.let(uriHandler::openUri) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            LinkText("Forgot password?") { vm.go(AuthScreenKind.Forgot, email) }
                            LinkText("Create account") { vm.go(AuthScreenKind.SignUp, email) }
                        }
                    }
                    AuthScreenKind.SignUp -> {
                        AuthButton("Create account", busy = ui.busy) { vm.signUp(email, pass, pass2) }
                        Divider("or")
                        AuthButton("Continue with Google", ghost = true, busy = ui.busy) { vm.googleUrl()?.let(uriHandler::openUri) }
                        LinkText("I already have an account") { vm.go(AuthScreenKind.SignIn, email) }
                    }
                    AuthScreenKind.Verify -> {
                        AuthButton("I’ve verified — sign in") { vm.go(AuthScreenKind.SignIn) }
                        AuthButton(if (ui.resendIn > 0) "Resend in ${ui.resendIn}s" else "Resend email", ghost = true, enabled = ui.resendIn == 0, busy = ui.busy) { vm.resend() }
                        LinkText("Use a different email") { vm.go(AuthScreenKind.SignUp) }
                    }
                    AuthScreenKind.Forgot -> {
                        AuthButton("Send reset link", busy = ui.busy) { vm.forgot(email) }
                        LinkText("Back to sign in") { vm.go(AuthScreenKind.SignIn, email) }
                    }
                    AuthScreenKind.NewPassword -> AuthButton("Save new password", busy = ui.busy) { vm.newPassword(pass, pass2) }
                }
            }
        }
    }
}

@Composable
private fun AuthButton(text: String, ghost: Boolean = false, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    val colors = Aegis.colors
    val active = enabled && !busy
    Text(
        if (busy) "Please wait…" else text, color = if (ghost) colors.ink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
            .background((if (ghost) colors.btn else colors.navy).copy(alpha = if (active) 1f else 0.5f))
            .pressable(enabled = active) { onClick() }.padding(horizontal = 22.dp, vertical = 14.dp)
    )
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Text(text, color = Aegis.colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { onClick() }.padding(vertical = 8.dp, horizontal = 2.dp))
}

@Composable
private fun Divider(label: String) {
    val colors = Aegis.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(colors.hairline))
        Text(label, color = colors.muted, fontSize = 13.sp)
        Box(Modifier.weight(1f).height(1.dp).background(colors.hairline))
    }
}
