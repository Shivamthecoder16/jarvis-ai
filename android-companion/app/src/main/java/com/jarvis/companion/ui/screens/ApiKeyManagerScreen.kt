package com.jarvis.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.companion.data.AiProvider
import com.jarvis.companion.data.ApiKeyStorage
import com.jarvis.companion.data.ApiKeyValidator
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.data.Phase1LocalOnlyProviderAdapter
import com.jarvis.companion.data.ProviderConnectionStatus
import com.jarvis.companion.ui.theme.JarvisAmber
import com.jarvis.companion.ui.components.SecureScreenEffect
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisSurface
import com.jarvis.companion.ui.theme.JarvisTextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiKeyManagerScreen(serverUrl: String = "") {
    SecureScreenEffect()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = remember { ApiKeyStorage(context) }
    val apiClient = remember { JarvisApiClient() }

    var selectedProvider by remember { mutableStateOf(storage.getSelectedProvider()) }
    var selectedModel by remember(selectedProvider) {
        mutableStateOf(storage.getSelectedModel(selectedProvider))
    }
    var hasSavedKey by remember(selectedProvider) {
        mutableStateOf(storage.hasApiKey(selectedProvider))
    }
    var maskedSavedKey by remember(selectedProvider) {
        mutableStateOf(storage.getMaskedApiKey(selectedProvider))
    }
    var status by remember(selectedProvider) {
        mutableStateOf(storage.getConfigurationStatus(selectedProvider))
    }

    var keyInput by remember(selectedProvider) { mutableStateOf("") }
    var showKey by remember(selectedProvider) { mutableStateOf(false) }
    var isEditing by remember(selectedProvider) { mutableStateOf(!hasSavedKey) }
    var feedback by remember(selectedProvider) { mutableStateOf<String?>(null) }
    var feedbackIsError by remember(selectedProvider) { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val statusColor = when (status) {
        ProviderConnectionStatus.CONNECTED -> JarvisEmerald
        ProviderConnectionStatus.CONFIGURED -> JarvisCyan
        ProviderConnectionStatus.UNAVAILABLE -> JarvisAmber
        ProviderConnectionStatus.NOT_CONFIGURED -> JarvisTextSecondary
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Saved API Key?") },
            text = {
                Text(
                    "This permanently removes the saved ${selectedProvider.displayName} credential " +
                        "from Android Keystore-encrypted storage on this tablet."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        storage.deleteApiKey(selectedProvider)
                        hasSavedKey = false
                        maskedSavedKey = storage.getMaskedApiKey(selectedProvider)
                        status = storage.getConfigurationStatus(selectedProvider)
                        keyInput = ""
                        isEditing = true
                        feedback = "Saved ${selectedProvider.displayName} key deleted."
                        feedbackIsError = false
                        showDeleteDialog = false
                    }
                ) {
                    Text("Delete", color = JarvisRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "API Key Manager",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Keys are encrypted locally with Android Keystore (AES-256-GCM). " +
                "They survive restarts and normal updates, are cleared on uninstall/reset, " +
                "and are never sent to the JARVIS cloud backend or logged.",
            color = JarvisTextSecondary,
            style = MaterialTheme.typography.bodySmall
        )

        // 1. Provider selection
        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AI Provider", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiProvider.entries.forEach { provider ->
                        FilterChip(
                            selected = selectedProvider == provider,
                            onClick = {
                                selectedProvider = provider
                                storage.setSelectedProvider(provider)
                            },
                            label = { Text(provider.displayName) }
                        )
                    }
                }
            }
        }

        // 2. Model selection (stored separately from credentials)
        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Model Selection (Separate from Key)", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    selectedProvider.availableModels.forEach { model ->
                        FilterChip(
                            selected = selectedModel == model,
                            onClick = {
                                selectedModel = model
                                storage.setSelectedModel(selectedProvider, model)
                                feedback = "Selected model: $model"
                                feedbackIsError = false
                            },
                            label = { Text(model) }
                        )
                    }
                }
            }
        }

        // 3. Status & Masked saved key
        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Configuration Status", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                    Text(status.label, color = statusColor, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = if (selectedProvider.requiresApiKey) {
                        "Saved Key (Masked): $maskedSavedKey"
                    } else {
                        "Local provider selected — no API key required."
                    },
                    color = JarvisTextSecondary
                )
            }
        }

        // 4. Key entry / edit / replace / delete
        if (selectedProvider.requiresApiKey) {
            Card(
                colors = CardDefaults.cardColors(containerColor = JarvisSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (hasSavedKey && !isEditing) "Manage Saved Key" else if (hasSavedKey) "Replace API Key" else "Add API Key",
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisCyan
                    )

                    if (isEditing || !hasSavedKey) {
                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it },
                            label = { Text("${selectedProvider.displayName} API Key") },
                            placeholder = { Text(selectedProvider.keyPrefixHint) },
                            singleLine = true,
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showKey = !showKey }) {
                                    Icon(
                                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showKey) "Hide key" else "Show key"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val error = ApiKeyValidator.validateFormat(selectedProvider, keyInput)
                                    if (error != null) {
                                        feedback = error
                                        feedbackIsError = true
                                    } else {
                                        storage.saveApiKey(selectedProvider, keyInput)
                                        hasSavedKey = true
                                        maskedSavedKey = storage.getMaskedApiKey(selectedProvider)
                                        status = ProviderConnectionStatus.CONFIGURED
                                        keyInput = ""
                                        showKey = false
                                        isEditing = false
                                        feedback = "Key encrypted and saved locally (not yet verified online)."
                                        feedbackIsError = false
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text(if (hasSavedKey) "Replace Key" else "Save API Key")
                            }

                            if (hasSavedKey) {
                                OutlinedButton(
                                    onClick = {
                                        keyInput = ""
                                        showKey = false
                                        isEditing = false
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Cancel")
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { isEditing = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Edit / Replace")
                            }
                            Button(
                                onClick = { showDeleteDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisRose),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Delete Key")
                            }
                        }
                    }
                }
            }
        }

        // 5. Real online key verification via backend (falls back to local format check if offline/unset)
        var testingKey by remember(selectedProvider) { mutableStateOf(false) }
        OutlinedButton(
            onClick = {
                if (testingKey) return@OutlinedButton
                scope.launch {
                    testingKey = true
                    val keyForCheck = if (selectedProvider.requiresApiKey) {
                        storage.readApiKeyForTest(selectedProvider)
                    } else null
                    if (selectedProvider.requiresApiKey && keyForCheck.isNullOrBlank()) {
                        status = ProviderConnectionStatus.NOT_CONFIGURED
                        feedback = "No saved ${selectedProvider.displayName} API key found."
                        feedbackIsError = true
                    } else if (selectedProvider.requiresApiKey && serverUrl.isNotBlank()) {
                        val formatErr = ApiKeyValidator.validateFormat(selectedProvider, keyForCheck.orEmpty())
                        if (formatErr != null) {
                            status = ProviderConnectionStatus.UNAVAILABLE
                            feedback = formatErr
                            feedbackIsError = true
                        } else {
                            feedback = "Verifying ${selectedProvider.displayName} key online..."
                            feedbackIsError = false
                            apiClient.verifyApiKey(serverUrl, selectedProvider.id, keyForCheck.orEmpty())
                                .onSuccess { (ok, msg) ->
                                    status = if (ok) ProviderConnectionStatus.CONNECTED else ProviderConnectionStatus.UNAVAILABLE
                                    feedback = msg
                                    feedbackIsError = !ok
                                }
                                .onFailure { err ->
                                    val adapter = Phase1LocalOnlyProviderAdapter(selectedProvider)
                                    val localResult = adapter.testConfiguration(keyForCheck, selectedModel)
                                    status = localResult.status
                                    feedback = "Offline check only (${err.message}). ${localResult.message}"
                                    feedbackIsError = true
                                }
                        }
                    } else {
                        val adapter = Phase1LocalOnlyProviderAdapter(selectedProvider)
                        val result = adapter.testConfiguration(keyForCheck, selectedModel)
                        status = result.status
                        feedback = result.message
                        feedbackIsError = result.status == ProviderConnectionStatus.NOT_CONFIGURED
                    }
                    testingKey = false
                }
            },
            enabled = !testingKey,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text(
                if (testingKey) "Verifying..."
                else if (selectedProvider.requiresApiKey && serverUrl.isNotBlank()) "Test & Verify Key Online"
                else "Validate Key Format (Local Check)"
            )
        }

        if (!feedback.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = JarvisSurface),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = feedback.orEmpty(),
                    color = when {
                        feedbackIsError -> JarvisRose
                        status == ProviderConnectionStatus.CONNECTED -> JarvisEmerald
                        else -> JarvisAmber
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}
