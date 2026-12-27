package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Grid4x4
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AgentRole
import com.example.data.EntityRole
import com.example.data.GameProject
import com.example.data.MotionType
import com.example.data.SceneEntity
import com.example.data.ShapeType
import com.example.data.parseHexToComposeColor
import com.example.engine3d.InteractiveScene3D
import com.example.engine3d.PlayRuntimeState
import com.example.engine3d.Vec3
import com.example.viewmodel.PipelineUiState
import kotlin.math.sqrt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewportScreen(
    project: GameProject?,
    entities: List<SceneEntity>,
    selectedEntityId: String?,
    pipelineState: PipelineUiState,
    onSelectEntity: (String?) -> Unit,
    onAddEntity: (SceneEntity) -> Unit,
    onUpdateEntity: (SceneEntity) -> Unit,
    onDeleteEntity: (String) -> Unit,
    onRefineScene: (String) -> Unit,
    onGoToCrew: () -> Unit,
) {
    if (project == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ViewInAr,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = "No Active 3D Scene",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Launch your AI agent crew or pick a project to preview it in 3D.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onGoToCrew, shape = RoundedCornerShape(14.dp)) {
                    Text("Open Crew Graph")
                }
            }
        }
        return
    }

    var yawDeg by remember { mutableFloatStateOf(36f) }
    var pitchDeg by remember { mutableFloatStateOf(26f) }
    var zoom by remember { mutableFloatStateOf(1.0f) }
    var timeSec by remember { mutableFloatStateOf(0f) }
    var wireframe by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(true) }
    var autoOrbit by remember { mutableStateOf(false) }
    var playMode by remember { mutableStateOf(false) }
    var showOutliner by remember { mutableStateOf(false) }
    var refineInput by remember { mutableStateOf("") }

    // Continuous movement input flags for Play Mode
    var moveLeft by remember { mutableStateOf(false) }
    var moveRight by remember { mutableStateOf(false) }
    var moveForward by remember { mutableStateOf(false) }
    var moveBack by remember { mutableStateOf(false) }
    var jumpQueued by remember { mutableStateOf(false) }

    val playerSpawn = remember(project.id, entities) {
        val p = entities.firstOrNull { it.role == EntityRole.PLAYER.id }
        if (p != null) Vec3(p.x.toFloat(), p.y.toFloat().coerceAtLeast(0.6f), p.z.toFloat())
        else Vec3(0f, 0.7f, 6.5f)
    }

    var playState by remember(project.id) {
        mutableStateOf(PlayRuntimeState(playerPos = playerSpawn))
    }

    fun resetPlay() {
        playState = PlayRuntimeState(playerPos = playerSpawn)
    }

    val totalCollectibles = remember(entities) {
        entities.count { it.role == EntityRole.COLLECTIBLE.id }
    }

    // Real-time render & physics loop
    LaunchedEffect(project.id, playMode, autoOrbit, entities) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos == 0L) {
                    lastNanos = nanos
                    return@withFrameNanos
                }
                val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = nanos
                timeSec += dt
                if (autoOrbit && !playMode) {
                    yawDeg = (yawDeg + dt * 16f) % 360f
                }

                if (playMode && !playState.won) {
                    val speed = project.moveSpeed.toFloat().coerceIn(3f, 20f)
                    val gravity = project.gravity.toFloat().coerceIn(5f, 32f)
                    val jumpVel = project.jumpForce.toFloat().coerceIn(5f, 22f)

                    var dx = 0f
                    var dz = 0f
                    if (moveLeft) dx -= 1f
                    if (moveRight) dx += 1f
                    if (moveForward) dz -= 1f
                    if (moveBack) dz += 1f
                    val len = sqrt(dx * dx + dz * dz)
                    if (len > 0f) {
                        dx = dx / len * speed * dt
                        dz = dz / len * speed * dt
                    }

                    var nx = (playState.playerPos.x + dx).coerceIn(-11.5f, 11.5f)
                    var nz = (playState.playerPos.z + dz).coerceIn(-13.5f, 11.5f)
                    var ny = playState.playerPos.y
                    var vy = playState.velocityY
                    var grounded = playState.grounded

                    if (jumpQueued && grounded) {
                        vy = jumpVel
                        grounded = false
                        jumpQueued = false
                    } else if (jumpQueued) {
                        jumpQueued = false
                    }

                    vy -= gravity * dt
                    ny += vy * dt

                    // Ground & platform collision
                    var floorY = 0.65f
                    entities.filter { it.role == EntityRole.TERRAIN.id }.forEach { plat ->
                        val hx = plat.scaleX.toFloat() * 0.5f + 0.35f
                        val hz = plat.scaleZ.toFloat() * 0.5f + 0.35f
                        val topY = (plat.y + plat.scaleY * 0.5).toFloat() + 0.6f
                        if (nx in (plat.x.toFloat() - hx)..(plat.x.toFloat() + hx) &&
                            nz in (plat.z.toFloat() - hz)..(plat.z.toFloat() + hz) &&
                            playState.playerPos.y >= topY - 0.55f
                        ) {
                            if (topY > floorY) floorY = topY
                        }
                    }

                    if (ny <= floorY) {
                        ny = floorY
                        vy = 0f
                        grounded = true
                    }

                    var score = playState.score
                    val collected = playState.collectedIds.toMutableSet()
                    var hits = playState.hitCount
                    var won = false

                    entities.forEach { e ->
                        if (e.id in collected) return@forEach
                        val distX = nx - e.x.toFloat()
                        val distY = ny - e.y.toFloat()
                        val distZ = nz - e.z.toFloat()
                        val dist = sqrt(distX * distX + distY * distY + distZ * distZ)
                        when (EntityRole.fromId(e.role)) {
                            EntityRole.COLLECTIBLE -> {
                                if (dist < 1.35f) {
                                    collected.add(e.id)
                                    score += project.scorePerItem.toInt()
                                }
                            }
                            EntityRole.GOAL -> {
                                if (dist < 1.9f) {
                                    won = true
                                }
                            }
                            EntityRole.ENEMY, EntityRole.OBSTACLE -> {
                                if (dist < 1.05f) {
                                    hits += 1
                                    nx = playerSpawn.x
                                    nz = playerSpawn.z
                                    ny = playerSpawn.y
                                    vy = 0f
                                }
                            }
                            else -> Unit
                        }
                    }

                    playState = playState.copy(
                        playerPos = Vec3(nx, ny, nz),
                        velocityY = vy,
                        grounded = grounded,
                        score = score,
                        collectedIds = collected,
                        hitCount = hits,
                        won = won,
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Top Viewport Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entities.size} objs • g=${"%.1f".format(project.gravity)} • v=${"%.1f".format(project.moveSpeed)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ModePill(
                    label = "Orbit",
                    selected = !playMode,
                    onClick = { playMode = false },
                    tag = "mode_orbit_button",
                )
                ModePill(
                    label = "Play",
                    selected = playMode,
                    onClick = {
                        resetPlay()
                        playMode = true
                        autoOrbit = false
                    },
                    tag = "mode_play_button",
                )
            }
        }

        // Main Interactive 3D Canvas Box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp)),
        ) {
            InteractiveScene3D(
                entities = entities,
                skyHex = project.skyColor,
                groundHex = project.groundColor,
                gridHex = project.gridColor,
                fogHex = project.fogColor,
                accentHex = project.accentColor,
                yawDeg = yawDeg,
                pitchDeg = pitchDeg,
                zoom = zoom,
                timeSec = timeSec,
                wireframe = wireframe,
                showGrid = showGrid,
                selectedEntityId = selectedEntityId,
                playMode = playMode,
                playState = playState,
                onCameraDelta = { dYaw, dPitch, zScale ->
                    yawDeg = (yawDeg + dYaw) % 360f
                    pitchDeg = (pitchDeg + dPitch).coerceIn(10f, 75f)
                    zoom = (zoom * zScale).coerceIn(0.55f, 2.4f)
                    if (dYaw != 0f || dPitch != 0f) autoOrbit = false
                },
            )

            // Top-Left Tool Controls / Play HUD
            if (!playMode) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.78f))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(14.dp),
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { wireframe = !wireframe }) {
                        Icon(
                            Icons.Filled.Visibility,
                            contentDescription = stringResource(R.string.cd_wireframe_toggle),
                            tint = if (wireframe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = { showGrid = !showGrid }) {
                        Icon(
                            Icons.Filled.Grid4x4,
                            contentDescription = stringResource(R.string.cd_grid_toggle),
                            tint = if (showGrid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = { autoOrbit = !autoOrbit }) {
                        Icon(
                            Icons.Filled.RotateRight,
                            contentDescription = "Auto orbit",
                            tint = if (autoOrbit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = {
                        yawDeg = 36f
                        pitchDeg = 26f
                        zoom = 1.0f
                    }) {
                        Icon(
                            Icons.Filled.CenterFocusStrong,
                            contentDescription = stringResource(R.string.cd_reset_camera),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.84f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "SCORE ${playState.score}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "${playState.collectedIds.size}/$totalCollectibles",
                            style = MaterialTheme.typography.labelMedium,
                            color = AgentRole.SHADER.accent,
                        )
                        IconButton(onClick = { resetPlay() }) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Reset run",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Bottom-Left Outliner Trigger in Orbit Mode
            if (!playMode) {
                Surface(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.84f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        .clickable { showOutliner = true }
                        .testTag("outliner_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Filled.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("Scene (${entities.size})", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Play Mode Controls Overlay
            if (playMode) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // Directional pad
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HoldButton(Icons.Filled.KeyboardArrowUp, "Move forward") { moveForward = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            HoldButton(Icons.Filled.KeyboardArrowLeft, "Move left") { moveLeft = it }
                            HoldButton(Icons.Filled.KeyboardArrowDown, "Move back") { moveBack = it }
                            HoldButton(Icons.Filled.KeyboardArrowRight, "Move right") { moveRight = it }
                        }
                    }

                    // Jump button
                    Surface(
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.92f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(68.dp)
                            .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .clickable { jumpQueued = true }
                            .testTag("play_jump_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "JUMP",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondary,
                            )
                        }
                    }
                }
            }

            // Win Overlay
            if (playMode && playState.won) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .border(1.5.dp, AgentRole.SHADER.accent, RoundedCornerShape(22.dp))
                            .padding(24.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = AgentRole.SHADER.accent, modifier = Modifier.size(36.dp))
                            Text("Goal Reached!", style = MaterialTheme.typography.headlineMedium)
                            Text("Score: ${playState.score} • Hits: ${playState.hitCount}", style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { resetPlay() }, shape = RoundedCornerShape(12.dp)) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Play Again")
                            }
                        }
                    }
                }
            }

            // Active Refining Indicator Overlay
            if (pipelineState.running) {
                Surface(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Agents updating...", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Refine with Crew Bottom Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = refineInput,
                onValueChange = { refineInput = it.take(300) },
                placeholder = { Text("Ask crew to tweak scene, gravity, hazards...") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("refine_scene_input"),
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (refineInput.isNotBlank() && !pipelineState.running) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .size(52.dp)
                    .clickable(enabled = refineInput.isNotBlank() && !pipelineState.running) {
                        onRefineScene(refineInput)
                        refineInput = ""
                    }
                    .testTag("refine_send_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send refinement",
                        tint = if (refineInput.isNotBlank() && !pipelineState.running) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showOutliner) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showOutliner = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            SceneOutlinerSheet(
                entities = entities,
                selectedEntityId = selectedEntityId,
                onSelectEntity = onSelectEntity,
                onAddEntity = onAddEntity,
                onUpdateEntity = onUpdateEntity,
                onDeleteEntity = onDeleteEntity,
            )
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun HoldButton(
    icon: ImageVector,
    description: String,
    onPressedChanged: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.78f),
        modifier = Modifier
            .size(50.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onPressedChanged(true)
                        tryAwaitRelease()
                        onPressedChanged(false)
                    }
                )
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SceneOutlinerSheet(
    entities: List<SceneEntity>,
    selectedEntityId: String?,
    onSelectEntity: (String?) -> Unit,
    onAddEntity: (SceneEntity) -> Unit,
    onUpdateEntity: (SceneEntity) -> Unit,
    onDeleteEntity: (String) -> Unit,
) {
    val selected = entities.firstOrNull { it.id == selectedEntityId }
    val paletteSwatches = listOf("#22D3EE", "#FF6B4A", "#34D399", "#818CF8", "#FBBF24", "#F43F5E")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Scene Hierarchy (${entities.size})", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(
                onClick = {
                    onAddEntity(
                        SceneEntity(
                            name = "New Crystal ${entities.size + 1}",
                            shape = ShapeType.CRYSTAL.id,
                            role = EntityRole.COLLECTIBLE.id,
                            motion = MotionType.FLOAT.id,
                            x = 0.0, y = 1.6, z = 0.0,
                            scaleX = 0.9, scaleY = 1.2, scaleZ = 0.9,
                            colorHex = "#34D399", emissive = true,
                        )
                    )
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }

        if (selected != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(selected.name, style = MaterialTheme.typography.titleSmall)
                        IconButton(onClick = { onDeleteEntity(selected.id) }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete object", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    Text("Shape", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ShapeType.entries) { s ->
                            FilterChip(
                                selected = selected.shape == s.id,
                                onClick = { onUpdateEntity(selected.copy(shape = s.id)) },
                                label = { Text(s.label) },
                            )
                        }
                    }
                    Text("Motion", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MotionType.entries) { m ->
                            FilterChip(
                                selected = selected.motion == m.id,
                                onClick = { onUpdateEntity(selected.copy(motion = m.id)) },
                                label = { Text(m.label) },
                            )
                        }
                    }
                    Text("Height Y: ${"%.1f".format(selected.y)}", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = selected.y.toFloat(),
                        onValueChange = { onUpdateEntity(selected.copy(y = it.toDouble())) },
                        valueRange = 0.2f..8.0f,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            paletteSwatches.forEach { hex ->
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(parseHexToComposeColor(hex))
                                        .border(
                                            width = if (selected.colorHex.equals(hex, ignoreCase = true)) 2.dp else 0.dp,
                                            color = Color.White,
                                            shape = CircleShape,
                                        )
                                        .clickable { onUpdateEntity(selected.copy(colorHex = hex)) }
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Glow", style = MaterialTheme.typography.labelSmall)
                            Switch(
                                checked = selected.emissive,
                                onCheckedChange = { onUpdateEntity(selected.copy(emissive = it)) },
                            )
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(entities, key = { it.id }) { ent ->
                val isSel = ent.id == selectedEntityId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSel) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        )
                        .clickable { onSelectEntity(if (isSel) null else ent.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(parseHexToComposeColor(ent.colorHex))
                        )
                        Column {
                            Text(ent.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${ent.shape} • ${ent.role} • ${ent.motion}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        "(${"%.0f".format(ent.x)}, ${"%.1f".format(ent.y)}, ${"%.0f".format(ent.z)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
