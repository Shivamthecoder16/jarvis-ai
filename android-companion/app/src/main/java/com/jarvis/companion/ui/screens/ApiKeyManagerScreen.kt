package com.jarvis.companion.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.jarvis.companion.ui.components.GlassIconBadge
import com.jarvis.companion.ui.components.GlassSectionLabel
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.components.SecureScreenEffect
import com.jarvis.companion.ui.theme.JarvisAmber
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCrimson
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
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
    var testingKey by remember(selectedProvider) { mutableStateOf(false) }

    val statusColor = when (status) {
        ProviderConnectionStatus.CONNECTED -> JarvisEmerald
        ProviderConnectionStatus.CONFIGURED -> JarvisCyan
        ProviderConnectionStatus.UNAVAILABLE -> JarvisAmber
        ProviderConnectionStatus.NOT_CONFIGURED -> Color.White.copy(alpha = 0.56f)
    }

    if (showDeleteDialog) {
        AlertDialog(
            containerColor = Color(0xF00B0D1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Saved API Key?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "This permanently removes the saved ${selectedProvider.displayName} credential " +
                        "from Android Keystore-encrypted storage on this device."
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
                ) { Text("Delete", color = JarvisRose, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.65f))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Keys are encrypted locally with Android Keystore (AES-256-GCM) and never logged.",
            color = Color.White.copy(alpha = 0.62f),
            style = MaterialTheme.typography.bodySmall
        )

        GlassSectionLabel("Provider")
        LiquidGlassSurface(
            cornerRadius = 24.dp,
            tintAlpha = 0.54f,
            borderAlpha = 0.24f,
            accentGlow = JarvisCyan,
            modifier = Modifier.fillMaxWidth()
        ) {
            FlowRow(
                modifier = Modifier.padding(14.dp),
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

        GlassSectionLabel("Model")
        LiquidGlassSurface(
            cornerRadius = 24.dp,
            tintAlpha = 0.54f,
            borderAlpha = 0.24f,
            accentGlow = JarvisViolet,
            modifier = Modifier.fillMaxWidth()
        ) {
            FlowRow(
                modifier = Modifier.padding(14.dp),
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

        GlassSectionLabel("Status")
        LiquidGlassSurface(
            cornerRadius = 24.dp,
            tintAlpha = 0.56f,
            borderAlpha = 0.26f,
            accentGlow = statusColor,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassIconBadge(icon = Icons.Rounded.VerifiedUser, tint = statusColor, size = 34.dp, iconSize = 17.dp)
                        Text("Connection", fontWeight = FontWeight.Medium, color = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(statusColor.copy(alpha = 0.16f))
                            .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(status.label, color = statusColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(
                    text = if (selectedProvider.requiresApiKey) {
                        "Saved Key: $maskedSavedKey"
                    } else {
                        "Local provider selected — no API key required."
                    },
                    color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (selectedProvider.requiresApiKey) {
            GlassSectionLabel("Credential")
            LiquidGlassSurface(
                cornerRadius = 24.dp,
                tintAlpha = 0.56f,
                borderAlpha = 0.26f,
                accentGlow = JarvisMagenta,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isEditing || !hasSavedKey) {
                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it },
                            label = { Text("${selectedProvider.displayName} API Key") },
                            placeholder = { Text(selectedProvider.keyPrefixHint) },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null, tint = JarvisCyan) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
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
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Brush.horizontalGradient(listOf(JarvisCrimson, JarvisMagenta, JarvisBlue)))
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
                                            feedback = "Key encrypted and saved locally. Tap below to verify online."
                                            feedbackIsError = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Text(if (hasSavedKey) "Replace Key" else "Save Key", color = Color.White, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (hasSavedKey) {
                                OutlinedButton(
                                    onClick = {
                                        keyInput = ""
                                        showKey = false
                                        isEditing = false
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.height(46.dp)
                                ) { Text("Cancel") }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { isEditing = true },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) { Text("Edit / Replace") }
                            Button(
                                onClick = { showDeleteDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisRose),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) { Text("Delete Key", color = Color.White) }
                        }
                    }
                }
            }
        }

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
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            if (testingKey) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = JarvisCyan)
                Spacer(Modifier.width(8.dp))
                Text("Verifying...", color = Color.White)
            } else {
                Text(
                    if (selectedProvider.requiresApiKey && serverUrl.isNotBlank()) "Test & Verify Key Online"
                    else "Validate Key Format (Local Check)",
                    color = JarvisCyan,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!feedback.isNullOrBlank()) {
            val fbColor = when {
                feedbackIsError -> JarvisRose
                status == ProviderConnectionStatus.CONNECTED -> JarvisEmerald
                else -> JarvisAmber
            }
            LiquidGlassSurface(
                cornerRadius = 18.dp,
                tintAlpha = 0.56f,
                borderAlpha = 0.30f,
                accentGlow = fbColor,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = feedback.orEmpty(),
                    color = fbColor,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}
