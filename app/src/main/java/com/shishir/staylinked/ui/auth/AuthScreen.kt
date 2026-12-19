package com.shishir.staylinked.ui.auth

import android.app.Activity
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var register by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var googleLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var resetSent by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp).padding(top = 72.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LinkMark(Modifier.size(76.dp))
            Spacer(Modifier.height(22.dp))
            Text("StayLinked", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                if (com.shishir.staylinked.StayLinkedApp.isHub) "The home phone that watches over things."
                else "Never leave home without what matters.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(36.dp))

            SlButton(
                text = "Continue with Google",
                onClick = {
                    googleLoading = true; error = null
                    scope.launch {
                        try {
                            vm.auth.googleSignIn(ctx as Activity)
                        } catch (e: Exception) {
                            error = e.message ?: "Google sign-in failed"
                        }
                        googleLoading = false
                    }
                },
                loading = googleLoading,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f))
                Text("  or  ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(Modifier.weight(1f))
            }
            Spacer(Modifier.height(20.dp))

            AnimatedVisibility(visible = register) {
                Column {
                    SlTextField(name, { name = it }, "Your name")
                    Spacer(Modifier.height(12.dp))
                }
            }
            SlTextField(email, { email = it }, "Email",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            Spacer(Modifier.height(12.dp))
            SlTextField(password, { password = it }, "Password", isPassword = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))

            AnimatedVisibility(visible = error != null) {
                Text(error ?: "", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 10.dp))
            }
            AnimatedVisibility(visible = resetSent) {
                Text("Reset link sent — check your inbox.", color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 10.dp))
            }

            Spacer(Modifier.height(20.dp))
            SlButton(
                text = if (register) "Create account" else "Sign in",
                icon = if (register) Icons.Rounded.PersonAdd else Icons.Rounded.Login,
                loading = loading,
                onClick = {
                    loading = true; error = null; resetSent = false
                    scope.launch {
                        try {
                            if (register) vm.auth.register(name, email, password)
                            else vm.auth.emailLogin(email, password)
                        } catch (e: Exception) {
                            error = e.message ?: "Authentication failed"
                        }
                        loading = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { register = !register; error = null }) {
                    Text(if (register) "I have an account" else "Create account")
                }
                if (!register) TextButton(onClick = {
                    if (email.isBlank()) { error = "Enter your email first"; return@TextButton }
                    scope.launch {
                        try { vm.auth.resetPassword(email); resetSent = true }
                        catch (e: Exception) { error = e.message ?: "Could not send reset email" }
                    }
                }) { Text("Forgot password?") }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Sign in with the same account on both phones to link them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}