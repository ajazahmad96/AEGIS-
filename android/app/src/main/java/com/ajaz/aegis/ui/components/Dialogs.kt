package com.ajaz.aegis.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ajaz.aegis.ui.theme.Aegis

@Composable
fun ConfirmDialog(
    title: String, message: String, confirmText: String, danger: Boolean = false,
    onConfirm: () -> Unit, onDismiss: () -> Unit
) {
    val c = Aegis.colors
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        title = { Text(title, color = c.ink) }, text = { Text(message, color = c.muted) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText, color = if (danger) c.danger else c.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.muted) } }
    )
}

@Composable
fun PromptDialog(title: String, initial: String, confirmText: String = "Save", onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val c = Aegis.colors
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        title = { Text(title, color = c.ink) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(80) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions.Default,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accentStrong, unfocusedBorderColor = c.hairline,
                    focusedTextColor = c.ink, unfocusedTextColor = c.ink, cursorColor = c.accentStrong
                )
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirmText, color = c.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.muted) } }
    )
}
