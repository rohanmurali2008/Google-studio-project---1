package com.example.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.AgentConfig
import com.example.data.AgentRole
import com.example.data.PipelineMode
import com.example.viewmodel.AgentRunStatus
import com.example.viewmodel.PipelineUiState
import kotlin.math.roundToInt

private fun agentIcon(role: AgentRole): ImageVector = when (role) {
    AgentRole.DIRECTOR -> Icons.Filled.MovieCreation
    AgentRole.WORLD -> Icons.Filled.Architecture
    AgentRole.PHYSICS -> Icons.Filled.Code
    AgentRole.SHADER -> Icons.Filled.AutoAwesome
    AgentRole.QA -> Icons.Filled.BugReport
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrewGraphScreen(
    agentConfigs: Map<String, AgentConfig>,
    pipelineState: PipelineUiState,
    onToggleAgent: (AgentRole) -> Unit,
    onToggleConnection: (AgentRole, AgentRole) -> Unit,
    onSaveDirective: (AgentConfig) -> Unit,
    onLaunchPipeline: (title: String, prompt: String, genre: String, mode: PipelineMode) -> Unit,
    onDismissError: () -> Unit,
) {
    var prompt by remember { mutableStateOf("") }
    var selectedGenre by remember { mutableStateOf("Parkour") }
    var selectedMode by remember { mutableStateOf(PipelineMode.RELAY) }
    var inspectingRole by remember { mutableStateOf<AgentRole?>(null) }

    val pulseTransition = rememberInfiniteTransition(label = "wire_pulse")
    val wirePhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wire_phase",
    )

    val outlineColor = MaterialTheme.colorScheme.outline
    val activeWireColor = MaterialTheme.colorScheme.primary

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Agent Crew Graph",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Tap any node to toggle wires & edit directives",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    val activeCount = agentConfigs.values.count { it.enabled }
                    Text(
                        text = "$activeCount/5 LIVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Interactive Node Graph Canvas
        item {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(332.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp)),
            ) {
                val boxW = maxWidth
                val boxH = maxHeight

                // Normalized node center positions (x, y)
                val nodeCenters = mapOf(
                    AgentRole.DIRECTOR to (0.50f to 0.16f),
                    AgentRole.WORLD to (0.24f to 0.46f),
                    AgentRole.PHYSICS to (0.76f to 0.46f),
                    AgentRole.SHADER to (0.30f to 0.80f),
                    AgentRole.QA to (0.72f to 0.80f),
                )

                // Draw Bezier handoff wires + animated data packets
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Subtle blueprint dots
                    val dotStep = 36f
                    var dx = dotStep / 2f
                    while (dx < size.width) {
                        var dy = dotStep / 2f
                        while (dy < size.height) {
                            drawCircle(
                                color = outlineColor.copy(alpha = 0.25f),
                                radius = 1.6f,
                                center = Offset(dx, dy),
                            )
                            dy += dotStep
                        }
                        dx += dotStep
                    }

                    AgentRole.entries.forEach { fromRole ->
                        val fromCfg = agentConfigs[fromRole.id] ?: return@forEach
                        val fromNorm = nodeCenters[fromRole] ?: return@forEach
                        val start = Offset(fromNorm.first * size.width, fromNorm.second * size.height)

                        fromCfg.connectedTo.forEach { targetId ->
                            val toRole = AgentRole.fromId(targetId)
                            val toCfg = agentConfigs[toRole.id]
                            val toNorm = nodeCenters[toRole] ?: return@forEach
                            val end = Offset(toNorm.first * size.width, toNorm.second * size.height)
                            val midY = (start.y + end.y) * 0.5f
                            val path = Path().apply {
                                moveTo(start.x, start.y)
                                cubicTo(start.x, midY, end.x, midY, end.x, end.y)
                            }
                            val wireOn = fromCfg.enabled && (toCfg?.enabled == true)
                            val isStreaming = pipelineState.running &&
                                (pipelineState.activeAgentId == fromRole.id || pipelineState.activeAgentId == toRole.id)
                            val strokeCol = when {
                                isStreaming -> activeWireColor
                                wireOn -> fromRole.accent.copy(alpha = 0.65f)
                                else -> outlineColor.copy(alpha = 0.35f)
                            }
                            drawPath(
                                path = path,
                                color = strokeCol,
                                style = Stroke(
                                    width = if (isStreaming) 5f else if (wireOn) 3f else 2f,
                                    cap = StrokeCap.Round,
                                    pathEffect = if (!wireOn) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null,
                                ),
                            )
                            if (wireOn) {
                                // Animated packet dot along cubic Bezier
                                val t = wirePhase
                                val u = 1f - t
                                val c1 = Offset(start.x, midY)
                                val c2 = Offset(end.x, midY)
                                val px = u * u * u * start.x + 3 * u * u * t * c1.x + 3 * u * t * t * c2.x + t * t * t * end.x
                                val py = u * u * u * start.y + 3 * u * u * t * c1.y + 3 * u * t * t * c2.y + t * t * t * end.y
                                drawCircle(
                                    color = if (isStreaming) activeWireColor else fromRole.accent,
                                    radius = if (isStreaming) 7f else 4.5f,
                                    center = Offset(px, py),
                                )
                            }
                        }
                    }
                }

                // Render clickable Agent Nodes
                val nodeW = 128.dp
                val nodeH = 66.dp
                AgentRole.entries.forEach { role ->
                    val cfg = agentConfigs[role.id]
                    val enabled = cfg?.enabled != false
                    val runStatus = pipelineState.agentStatuses[role.id] ?: AgentRunStatus.IDLE
                    val center = nodeCenters[role] ?: (0.5f to 0.5f)
                    val xOffset = boxW * center.first - nodeW / 2
                    val yOffset = boxH * center.second - nodeH / 2

                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(xOffset.roundToPx(), yOffset.roundToPx())
                            }
                            .size(width = nodeW, height = nodeH)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (enabled) MaterialTheme.colorScheme.surfaceContainer
                                else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f)
                            )
                            .border(
                                width = if (runStatus == AgentRunStatus.RUNNING) 2.dp else 1.2.dp,
                                color = when (runStatus) {
                                    AgentRunStatus.RUNNING -> role.accent
                                    AgentRunStatus.DONE -> role.accent.copy(alpha = 0.85f)
                                    AgentRunStatus.ERROR -> MaterialTheme.colorScheme.error
                                    else -> if (enabled) role.accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable { inspectingRole = role }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("agent_node_${role.id}"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(role.accent.copy(alpha = if (enabled) 0.18f else 0.06f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                when (runStatus) {
                                    AgentRunStatus.RUNNING -> CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = role.accent,
                                        strokeWidth = 2.dp,
                                    )
                                    AgentRunStatus.DONE -> Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Completed",
                                        tint = role.accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    AgentRunStatus.ERROR -> Icon(
                                        Icons.Filled.ErrorOutline,
                                        contentDescription = "Error",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    else -> Icon(
                                        agentIcon(role),
                                        contentDescription = null,
                                        tint = if (enabled) role.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = role.shortTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (enabled) role.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = role.displayName.substringBefore(" "),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Execution Banner
        if (pipelineState.running || pipelineState.errorMessage != null || pipelineState.lastSuccessNote != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (pipelineState.errorMessage != null) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (pipelineState.errorMessage != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                            RoundedCornerShape(16.dp),
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = when {
                                    pipelineState.errorMessage != null -> "Pipeline Error"
                                    pipelineState.running -> "Crew Running..."
                                    else -> "Build Complete"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            if (pipelineState.running) {
                                Text(
                                    text = "${(pipelineState.progress * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                androidx.compose.material3.TextButton(
                                    onClick = onDismissError,
                                ) {
                                    Text(
                                        text = "Dismiss",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        if (pipelineState.running) {
                            LinearProgressIndicator(
                                progress = { pipelineState.progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }
                        Text(
                            text = pipelineState.errorMessage
                                ?: pipelineState.lastSuccessNote
                                ?: pipelineState.statusLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Launch New Multi-Agent Run Composer
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Dispatch New Game Build",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it.take(580) },
                        placeholder = { Text("e.g., Cyber rooftop parkour with glowing drone obstacles & jump pads") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("crew_prompt_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PipelineMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedMode == mode,
                                onClick = { selectedMode = mode },
                                label = { Text(mode.label.substringBefore(" "), maxLines = 1) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Text(
                        text = selectedMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Parkour", "Sci-Fi", "Arena", "Puzzle").forEach { g ->
                            FilterChip(
                                selected = selectedGenre == g,
                                onClick = { selectedGenre = g },
                                label = { Text(g) },
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onLaunchPipeline("", prompt, selectedGenre, selectedMode)
                            prompt = ""
                        },
                        enabled = prompt.trim().isNotBlank() && !pipelineState.running,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("launch_crew_button"),
                    ) {
                        if (pipelineState.running) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onSecondary,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Agents Working...")
                        } else {
                            Icon(Icons.Filled.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Launch Connected Crew", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    inspectingRole?.let { role ->
        val config = agentConfigs[role.id] ?: AgentConfig(
            agentId = role.id,
            enabled = true,
            customDirective = role.defaultDirective,
            connectedTo = role.defaultConnections,
        )
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { inspectingRole = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AgentNodeInspectorSheet(
                role = role,
                config = config,
                onToggleEnabled = { onToggleAgent(role) },
                onToggleTarget = { target -> onToggleConnection(role, target) },
                onSaveDirective = { text ->
                    onSaveDirective(config.copy(customDirective = text))
                    inspectingRole = null
                },
            )
        }
    }
}

@Composable
private fun AgentNodeInspectorSheet(
    role: AgentRole,
    config: AgentConfig,
    onToggleEnabled: () -> Unit,
    onToggleTarget: (AgentRole) -> Unit,
    onSaveDirective: (String) -> Unit,
) {
    var directive by remember(config.agentId, config.customDirective) {
        mutableStateOf(config.customDirective)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(role.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(agentIcon(role), contentDescription = null, tint = role.accent)
                }
                Column {
                    Text(role.displayName, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        role.roleSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(checked = config.enabled, onCheckedChange = { onToggleEnabled() })
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp), tint = role.accent)
                Text("Handoff Connections (sends output to)", style = MaterialTheme.typography.titleSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AgentRole.entries.filter { it != role }.forEach { target ->
                    FilterChip(
                        selected = target.id in config.connectedTo,
                        onClick = { onToggleTarget(target) },
                        label = { Text(target.shortTitle) },
                    )
                }
            }
        }

        OutlinedTextField(
            value = directive,
            onValueChange = { directive = it.take(380) },
            label = { Text("Agent Specialty Directive") },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { onSaveDirective(directive) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text("Save Agent Directive")
        }
    }
}
