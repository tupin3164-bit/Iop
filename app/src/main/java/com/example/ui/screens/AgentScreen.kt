package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AgentTask
import com.example.data.AgentTaskStatus
import com.example.ui.AppViewModel
import com.example.ui.DataUiState
import com.example.ui.components.GlassCard
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusEmerald

@Composable
fun AgentScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    val tasksState by viewModel.agentTasksState.collectAsStateWithLifecycle()
    val isPlanning by viewModel.isPlanningTask.collectAsStateWithLifecycle()
    val executingId by viewModel.executingTaskId.collectAsStateWithLifecycle()

    var goalInput by remember { mutableStateOf("") }
    val templates = listOf(
        "Plan a 7-day study roadmap for Android Jetpack Compose",
        "Draft a polite bilingual product launch announcement email",
        "Break down migrating a REST app to offline-first architecture"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 760.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "AI Agent Planner",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Breaks complex goals into structured steps and asks your confirmation before consequential actions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Honest Android Sandbox Notice
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.glowPrimary.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, tokens.glowPrimary.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = tokens.glowPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Safety boundary: Tasks execute strictly as safe in-app planning and drafting. This app never performs silent background automation or unrestricted Android OS control.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Goal Input Card
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = goalInput,
                        onValueChange = { goalInput = it },
                        label = { Text("Describe your task or objective") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_goal_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        templates.forEach { sample ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, tokens.cardBorder.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { goalInput = sample }
                            ) {
                                Text(
                                    text = sample.take(32) + "...",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val current = goalInput
                            goalInput = ""
                            viewModel.planAgentTask(current)
                        },
                        enabled = goalInput.isNotBlank() && !isPlanning,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.glowPrimary,
                            contentColor = Color(0xFF04101D)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("plan_task_button")
                    ) {
                        if (isPlanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color(0xFF04101D),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Breaking down steps...")
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Create Execution Plan")
                        }
                    }
                }
            }
        }

        when (val state = tasksState) {
            DataUiState.Loading -> {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = tokens.glowPrimary)
                    }
                }
            }
            is DataUiState.Error -> {
                item {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is DataUiState.Success -> {
                if (state.data.isEmpty()) {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "No agent tasks yet. Enter an objective above and Gemini will break it into reviewable steps.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(state.data, key = { it.id }) { task ->
                        AgentTaskCard(
                            task = task,
                            isExecuting = executingId == task.id,
                            onConfirmAndRun = { viewModel.confirmAndExecuteTask(task) },
                            onCancel = { viewModel.cancelAgentTask(task) },
                            onDelete = { viewModel.deleteAgentTask(task.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentTaskCard(
    task: AgentTask,
    isExecuting: Boolean,
    onConfirmAndRun: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    val status = AgentTaskStatus.fromRaw(task.status)
    val doneCount = task.steps.count { it.status == "DONE" }
    val progress = if (task.steps.isNotEmpty()) doneCount.toFloat() / task.steps.size else 0f

    val badgeColor = when (status) {
        AgentTaskStatus.COMPLETED -> StatusEmerald
        AgentTaskStatus.AWAITING_CONFIRMATION -> StatusAmber
        AgentTaskStatus.FAILED, AgentTaskStatus.CANCELLED -> MaterialTheme.colorScheme.error
        else -> tokens.glowPrimary
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = status.name.replace("_", " "),
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = task.goal,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (task.summary.isNotBlank()) {
                        Text(
                            text = task.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete task",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (task.steps.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { if (isExecuting) progress.coerceAtLeast(0.15f) else progress },
                    color = badgeColor,
                    trackColor = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    task.steps.forEachIndexed { idx, step ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.04f),
                            border = BorderStroke(
                                1.dp,
                                if (step.consequential && step.status != "DONE") {
                                    StatusAmber.copy(alpha = 0.4f)
                                } else {
                                    Color.White.copy(alpha = 0.06f)
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    when (step.status) {
                                        "DONE" -> Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Done",
                                            tint = StatusEmerald,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        "RUNNING" -> CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = tokens.glowPrimary
                                        )
                                        else -> Text(
                                            text = "${idx + 1}.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.glowPrimary
                                        )
                                    }
                                    Text(
                                        text = step.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (step.consequential) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = "Requires confirmation",
                                            tint = StatusAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = step.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (step.result.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(StatusEmerald.copy(alpha = 0.09f))
                                            .padding(8.dp)
                                    ) {
                                        Text(
                                            text = step.result,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (status == AgentTaskStatus.AWAITING_CONFIRMATION || status == AgentTaskStatus.PLANNED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Cancel")
                    }
                    Button(
                        onClick = onConfirmAndRun,
                        enabled = !isExecuting,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (task.requiresConfirmation) StatusAmber else tokens.glowPrimary,
                            contentColor = Color(0xFF0A0D14)
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                            .testTag("confirm_agent_task_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (task.requiresConfirmation) "Confirm & Run" else "Run Steps")
                    }
                }
            }
        }
    }
}
