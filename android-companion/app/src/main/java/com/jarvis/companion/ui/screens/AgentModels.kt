package com.jarvis.companion.ui.screens

data class SourceChip(
    val title: String,
    val url: String
)

data class AgentChatEntry(
    val role: String,
    val content: String,
    val mode: String = "demo",
    val imageBase64: String? = null,
    val imageMimeType: String? = null,
    val pendingApprovalId: String? = null,
    val pendingApprovalSummary: String? = null,
    val pendingApprovalRisk: String? = null,
    val approvalDecision: String? = null,
    val sources: List<SourceChip> = emptyList()
)

data class AgentGoalEntry(
    val id: String,
    val goal: String,
    val status: String,
    val summary: String
)
