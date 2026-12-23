package com.jarvis.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisSurface
import com.jarvis.companion.ui.theme.JarvisTextSecondary

data class AgentChatEntry(
    val role: String,
    val content: String,
    val mode: String = "demo"
)

data class AgentGoalEntry(
    val id: String,
    val goal: String,
    val status: String,
    val summary: String
)

/**
 * Phase 2B: Conversational Chat, Agent Goal Progress, Approvals trigger, and Emergency Stop.
 */
@Composable
fun AgentScreen(
    messages: List<AgentChatEntry>,
    goals: List<AgentGoalEntry>,
    isBusy: Boolean,
    errorMessage: String?,
    onSendMessage: (String) -> Unit,
    onCreateGoal: (String) -> Unit,
    onStepGoal: (String) -> Unit,
    onStopGoal: (String) -> Unit,
    onRefresh: () -> Unit
) {
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "JARVIS Agent Control",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            OutlinedButton(onClick = onRefresh, shape = RoundedCornerShape(10.dp)) {
                Text("Refresh")
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(text = errorMessage, color = JarvisRose, style = MaterialTheme.typography.bodySmall)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Send Message or Plan Goal", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Ask JARVIS or enter a goal") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (input.isNotBlank()) {
                                onSendMessage(input.trim())
                                input = ""
                            }
                        },
                        enabled = !isBusy && input.isNotBlank(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Send Chat")
                    }
                    OutlinedButton(
                        onClick = {
                            if (input.isNotBlank()) {
                                onCreateGoal(input.trim())
                                input = ""
                            }
                        },
                        enabled = !isBusy && input.isNotBlank(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Plan Goal")
                    }
                }
            }
        }

        if (goals.isNotEmpty()) {
            Text("Active & Recent Goals", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
            goals.forEach { g ->
                val isActive = g.status == "planned" || g.status == "running" || g.status == "awaiting_approval"
                Card(
                    colors = CardDefaults.cardColors(containerColor = JarvisSurface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(g.goal, fontWeight = FontWeight.SemiBold)
                        Text("Status: ${g.status} · ${g.summary}", color = JarvisTextSecondary, style = MaterialTheme.typography.bodySmall)
                        if (isActive) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onStepGoal(g.id) },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Next Step")
                                }
                                Button(
                                    onClick = { onStopGoal(g.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = JarvisRose),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Stop")
                                }
                            }
                        }
                    }
                }
            }
        }

        Text("Recent Conversation", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
        if (messages.isEmpty()) {
            Text("No messages yet.", color = JarvisTextSecondary)
        } else {
            messages.takeLast(12).forEach { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = JarvisSurface),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = if (msg.role == "user") "You" else "JARVIS (${msg.mode})",
                            fontWeight = FontWeight.SemiBold,
                            color = if (msg.role == "user") JarvisCyan else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
