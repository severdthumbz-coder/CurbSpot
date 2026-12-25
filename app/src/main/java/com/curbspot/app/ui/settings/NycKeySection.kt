package com.curbspot.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.curbspot.app.ui.components.Section

/**
 * Where a driver puts their own free NYC 311 key, so snow and emergency suspensions can be checked
 * without a key being built into the app.
 */
@Composable
fun NycKeySection(
    entered: Boolean,
    builtIn: Boolean,
    onSave: (String) -> String?,
    onRemove: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Section("NYC 311 key (optional)") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "With a key, the app checks the city's 311 calendar for snow and emergency suspensions of " +
                    "alternate-side parking. Get a free one at api-portal.nyc.gov: create an account, subscribe to " +
                    "NYC 311 Public Developers, then copy the key from your profile. It stays on this phone.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                when {
                    entered -> "Using the key you entered."
                    builtIn -> "Using the key this build came with."
                    else -> "No key: only the city's published holiday calendar is used."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (entered) "Replace the key" else "Paste your key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        error = onSave(text)
                        if (error == null) text = ""
                    },
                    enabled = text.isNotBlank(),
                ) { Text("Save key") }
                if (entered) TextButton(onClick = onRemove) { Text("Remove key") }
            }
        }
    }
}
