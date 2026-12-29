package com.jarvis.companion.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jarvis.companion.data.LocalProject
import com.jarvis.companion.ui.components.GlassIconBadge
import com.jarvis.companion.ui.components.GlassSectionLabel
import com.jarvis.companion.ui.components.LiquidGlassCircleButton
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet

/**
 * Spatial Glass 2.0 Projects workspace screen for organizing focused chats locally.
 */
@Composable
fun ProjectsScreen(
    projects: List<LocalProject>,
    onCreateProject: (name: String, description: String) -> Unit,
    onDeleteProject: (projectId: String) -> Unit,
    onStartProjectChat: (LocalProject) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var descInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Focused Workspaces",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Text(
                    "Keep related chats and notes neatly grouped",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f)
                )
            }
            LiquidGlassCircleButton(
                icon = Icons.Rounded.Add,
                contentDescription = "New Project",
                onClick = { showCreate = true },
                size = 46.dp,
                iconSize = 22.dp,
                accentTint = JarvisMagenta,
                activeGlow = true
            )
        }

        if (projects.isEmpty()) {
            LiquidGlassSurface(
                cornerRadius = 26.dp,
                tintAlpha = 0.54f,
                borderAlpha = 0.24f,
                accentGlow = JarvisCyan,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GlassIconBadge(icon = Icons.Rounded.FolderOpen, tint = JarvisCyan, size = 52.dp, iconSize = 26.dp)
                    Text(
                        "No projects yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        "Tap + to create a workspace folder for study, coding, or planning.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.62f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            GlassSectionLabel("${projects.size} Workspaces")
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(projects, key = { it.id }) { proj ->
                    LiquidGlassSurface(
                        cornerRadius = 22.dp,
                        tintAlpha = 0.54f,
                        borderAlpha = 0.24f,
                        accentGlow = JarvisViolet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onStartProjectChat(proj) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GlassIconBadge(icon = Icons.Rounded.FolderOpen, tint = JarvisViolet, size = 38.dp, iconSize = 19.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    proj.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                if (proj.description.isNotBlank()) {
                                    Text(
                                        proj.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.62f)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteProject(proj.id) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Delete project",
                                    tint = JarvisRose.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "Open project",
                                tint = Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            containerColor = Color(0xF00B0D1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            onDismissRequest = { showCreate = false },
            title = { Text("New Project", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Project name") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = descInput,
                        onValueChange = { descInput = it },
                        label = { Text("Notes / goal (optional)") },
                        maxLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = nameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateProject(trimmed, descInput.trim())
                            nameInput = ""
                            descInput = ""
                            showCreate = false
                        }
                    }
                ) {
                    Text("Create", color = JarvisCyan, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.65f))
                }
            }
        )
    }
}
