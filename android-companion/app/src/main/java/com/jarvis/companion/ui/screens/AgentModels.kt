package com.jarvis.companion.ui.screens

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
