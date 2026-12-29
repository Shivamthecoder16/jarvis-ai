package com.jarvis.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import com.jarvis.companion.data.LocalMemoryItem
import com.jarvis.companion.ui.components.GlassIconBadge
import com.jarvis.companion.ui.components.GlassSectionLabel
import com.jarvis.companion.ui.components.LiquidGlassCircleButton
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet

@Composable
fun MemoriesScreen(
    memories: List<LocalMemoryItem>,
    onAdd: (content: String, category: String) -> Unit,
    onUpdate: (id: String, content: String, category: String) -> Unit,
    onDelete: (id: String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<LocalMemoryItem?>(null) }
    var draftContent by remember { mutableStateOf("") }
    var draftCategory by remember { mutableStateOf("Preference") }

    val filtered = remember(memories, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) memories else memories.filter {
            it.content.lowercase().contains(q) || it.category.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Saved locally and auto-learned from your chats to personalize every reply.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.64f)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidGlassSurface(
                cornerRadius = 999.dp,
                tintAlpha = 0.56f,
                borderAlpha = 0.26f,
                accentGlow = JarvisCyan,
                modifier = Modifier.weight(1f)
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search memories...", color = Color.White.copy(alpha = 0.52f)) },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.68f),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = JarvisCyan,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            LiquidGlassCircleButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Add memory",
                onClick = {
                    draftContent = ""
                    draftCategory = "Preference"
                    showAdd = true
                },
                size = 48.dp,
                iconSize = 22.dp,
                accentTint = JarvisMagenta,
                activeGlow = true
            )
        }

        if (filtered.isEmpty()) {
            LiquidGlassSurface(
                cornerRadius = 26.dp,
                tintAlpha = 0.54f,
                borderAlpha = 0.24f,
                accentGlow = JarvisViolet,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassIconBadge(icon = Icons.Rounded.Psychology, tint = JarvisMagenta, size = 52.dp, iconSize = 26.dp)
                    Text(
                        text = if (query.isBlank()) "No memories yet" else "No matching memories",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = "JARVIS learns things like your name, favorite apps, and preferences automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.62f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            GlassSectionLabel("${filtered.size} Saved")
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { item ->
                    LiquidGlassSurface(
                        cornerRadius = 22.dp,
                        tintAlpha = 0.54f,
                        borderAlpha = 0.24f,
                        accentGlow = JarvisViolet,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GlassIconBadge(icon = Icons.Rounded.Psychology, tint = JarvisCyan, size = 34.dp, iconSize = 17.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.category.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisCyan,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    editingItem = item
                                    draftContent = item.content
                                    draftCategory = item.category
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = "Edit",
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onDelete(item.id) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Delete",
                                    tint = JarvisRose.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (showAdd || editingItem != null) {
        val isEdit = editingItem != null
        AlertDialog(
            containerColor = Color(0xF00B0D1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            onDismissRequest = {
                showAdd = false
                editingItem = null
            },
            title = { Text(if (isEdit) "Edit Memory" else "Add Memory", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draftCategory,
                        onValueChange = { draftCategory = it },
                        label = { Text("Category") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftContent,
                        onValueChange = { draftContent = it },
                        label = { Text("Memory") },
                        placeholder = { Text("e.g. I prefer short bullet answers") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val content = draftContent.trim()
                        val cat = draftCategory.trim().ifBlank { "Preference" }
                        if (content.isNotEmpty()) {
                            if (isEdit) {
                                onUpdate(editingItem!!.id, content, cat)
                            } else {
                                onAdd(content, cat)
                            }
                        }
                        showAdd = false
                        editingItem = null
                    }
                ) {
                    Text(if (isEdit) "Save" else "Add", color = JarvisCyan, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAdd = false
                    editingItem = null
                }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.65f))
                }
            }
        )
    }
}
