package com.example.data

import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AmberCritic
import com.example.ui.theme.CoralBeacon
import com.example.ui.theme.CyanElectric
import com.example.ui.theme.EmeraldShader
import com.example.ui.theme.IndigoLogic
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AgentRole(
    val id: String,
    val displayName: String,
    val shortTitle: String,
    val roleSummary: String,
    val accent: Color,
    val defaultConnections: List<String>,
    val defaultDirective: String,
) {
    DIRECTOR(
        id = "director",
        displayName = "Director",
        shortTitle = "DIR",
        roleSummary = "Shapes genre, core loop, camera feel, and visual pillars.",
        accent = CoralBeacon,
        defaultConnections = listOf("world", "physics"),
        defaultDirective = "Craft an unforgettable hook, clear win goal, and cohesive color mood.",
    ),
    WORLD(
        id = "world",
        displayName = "World Architect",
        shortTitle = "WLD",
        roleSummary = "Builds 3D geometry, platforms, obstacles, collectibles, and landmarks.",
        accent = CyanElectric,
        defaultConnections = listOf("physics", "shader"),
        defaultDirective = "Build bold low-poly silhouettes with clear depth spacing and sightlines.",
    ),
    PHYSICS(
        id = "physics",
        displayName = "Physics Engineer",
        shortTitle = "PHY",
        roleSummary = "Tunes gravity, jump arcs, controls, scoring, and writes Kotlin game code.",
        accent = IndigoLogic,
        defaultConnections = listOf("shader", "qa"),
        defaultDirective = "Ensure responsive movement, forgiving jump arcs, and crisp Kotlin logic.",
    ),
    SHADER(
        id = "shader",
        displayName = "Shader & Audio",
        shortTitle = "SHD",
        roleSummary = "Designs lighting rigs, emissive accents, fog depth, music mood, and SFX.",
        accent = EmeraldShader,
        defaultConnections = listOf("qa"),
        defaultDirective = "Use high-contrast rim lighting and reactive audio cues for pickups and jumps.",
    ),
    QA(
        id = "qa",
        displayName = "QA Critic",
        shortTitle = "QA",
        roleSummary = "Audits playability, scores the build, and outputs targeted polish fixes.",
        accent = AmberCritic,
        defaultConnections = emptyList(),
        defaultDirective = "Spot reachability issues, visual clutter, and missing player feedback.",
    );

    companion object {
        fun fromId(id: String): AgentRole = entries.firstOrNull { it.id == id } ?: DIRECTOR
    }
}

enum class PipelineMode(val id: String, val label: String, val description: String) {
    RELAY("relay", "Sequential Relay", "Full 5-agent handoff chain from Director to QA Critic."),
    CRITIC("critic", "Deep Critique", "Full chain plus an automated polish pass from QA feedback."),
    FAST("fast", "Fast Draft", "Director + World Architect + Physics for rapid 3D prototyping.");

    companion object {
        fun fromId(id: String): PipelineMode = entries.firstOrNull { it.id == id } ?: RELAY
    }
}

enum class ProjectStatus(val id: String) {
    DRAFT("draft"),
    BUILDING("building"),
    READY("ready"),
    ERROR("error");

    companion object {
        fun fromId(id: String): ProjectStatus = entries.firstOrNull { it.id == id } ?: DRAFT
    }
}

enum class ShapeType(val id: String, val label: String) {
    CUBE("cube", "Cube"),
    PLATFORM("platform", "Platform"),
    CYLINDER("cylinder", "Cylinder"),
    SPHERE("sphere", "Sphere"),
    PYRAMID("pyramid", "Pyramid"),
    RING("ring", "Ring"),
    CRYSTAL("crystal", "Crystal"),
    ARCH("arch", "Arch");

    companion object {
        fun fromId(id: String): ShapeType = entries.firstOrNull { it.id == id } ?: CUBE
    }
}

enum class EntityRole(val id: String, val label: String) {
    PLAYER("player", "Player"),
    TERRAIN("terrain", "Terrain"),
    OBSTACLE("obstacle", "Obstacle"),
    COLLECTIBLE("collectible", "Collectible"),
    LANDMARK("landmark", "Landmark"),
    ENEMY("enemy", "Hazard"),
    GOAL("goal", "Goal");

    companion object {
        fun fromId(id: String): EntityRole = entries.firstOrNull { it.id == id } ?: TERRAIN
    }
}

enum class MotionType(val id: String, val label: String) {
    STATIC("static", "Static"),
    FLOAT("float", "Float"),
    SPIN("spin", "Spin"),
    PATROL("patrol", "Patrol"),
    PULSE("pulse", "Pulse");

    companion object {
        fun fromId(id: String): MotionType = entries.firstOrNull { it.id == id } ?: STATIC
    }
}

@Keep
@IgnoreExtraProperties
data class GameProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "Untitled 3D Game",
    val prompt: String = "",
    val genre: String = "Arcade",
    val status: String = ProjectStatus.DRAFT.id,
    val pipelineMode: String = PipelineMode.RELAY.id,
    val activeAgents: List<String> = AgentRole.entries.map { it.id },
    val directorSummary: String = "",
    val coreLoop: String = "",
    val winCondition: String = "",
    val cameraStyle: String = "Isometric chase camera",
    val skyColor: String = "#0B0F17",
    val groundColor: String = "#141C2B",
    val gridColor: String = "#22D3EE",
    val fogColor: String = "#0F172A",
    val accentColor: String = "#FF6B4A",
    val gravity: Double = 16.0,
    val moveSpeed: Double = 8.5,
    val jumpForce: Double = 10.5,
    val scorePerItem: Long = 100L,
    val controlsSummary: String = "D-pad moves, Jump leaps over obstacles.",
    val hudObjective: String = "Collect orbs & reach the goal",
    val kotlinScript: String = "",
    val lightingRig: String = "",
    val musicMood: String = "",
    val sfxNotes: String = "",
    val qaScore: Long = 0L,
    val qaSummary: String = "",
    val qaTips: List<String> = emptyList(),
    val entityCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SceneEntity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "Block",
    val shape: String = ShapeType.CUBE.id,
    val role: String = EntityRole.TERRAIN.id,
    val motion: String = MotionType.STATIC.id,
    val x: Double = 0.0,
    val y: Double = 0.5,
    val z: Double = 0.0,
    val scaleX: Double = 1.0,
    val scaleY: Double = 1.0,
    val scaleZ: Double = 1.0,
    val rotY: Double = 0.0,
    val colorHex: String = "#22D3EE",
    val emissive: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AgentMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fromAgent: String = "system",
    val toAgent: String = "all",
    val summary: String = "",
    val detail: String = "",
    val stageOrder: Long = 0L,
    val status: String = "info",
    @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AgentConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val agentId: String = AgentRole.DIRECTOR.id,
    val enabled: Boolean = true,
    val customDirective: String = "",
    val connectedTo: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class StarterPreset(
    val title: String,
    val genre: String,
    val prompt: String,
)

val STARTER_PRESETS = listOf(
    StarterPreset(
        title = "Neon Sky-Runner",
        genre = "Parkour",
        prompt = "Floating neon basalt sky-runner with glowing cyan stepping platforms, spinning energy rings to collect, patrolling coral drone hazards, and a towering beacon goal.",
    ),
    StarterPreset(
        title = "Crystal Temple Dash",
        genre = "Adventure",
        prompt = "Ancient floating ruin arena with towering stone arches, emerald levitating crystals to gather, sandstone pillars, and a radiant pyramid shrine at the far end.",
    ),
    StarterPreset(
        title = "Orbital Gravity Arena",
        genre = "Sci-Fi",
        prompt = "Low-gravity space station deck surrounded by glowing orbital rings, hovering plasma cores, rotating radar towers, and high-altitude jump pads.",
    ),
    StarterPreset(
        title = "Volcanic Citadel",
        genre = "Action",
        prompt = "Obsidian fortress over magma glow with staggered bridge platforms, pulsing ember hazards, golden relic shards, and a twin-spire throne portal.",
    ),
)

fun sanitizeHexColor(raw: String?, fallback: String): String {
    if (raw.isNullOrBlank()) return fallback
    val trimmed = raw.trim().let { if (it.startsWith("#")) it else "#$it" }
    val hex6 = Regex("^#[0-9a-fA-F]{6}$")
    val hex8 = Regex("^#[0-9a-fA-F]{8}$")
    if (hex6.matches(trimmed) || hex8.matches(trimmed)) {
        return trimmed.uppercase()
    }
    return fallback
}

fun parseHexToComposeColor(hex: String, fallback: Color = CyanElectric): Color {
    return try {
        val clean = sanitizeHexColor(hex, "").removePrefix("#")
        if (clean.length == 6) {
            Color(android.graphics.Color.parseColor("#$clean"))
        } else if (clean.length == 8) {
            Color(android.graphics.Color.parseColor("#$clean"))
        } else {
            fallback
        }
    } catch (_: Exception) {
        fallback
    }
}

fun defaultAgentConfigMap(): Map<String, AgentConfig> =
    AgentRole.entries.associate { role ->
        role.id to AgentConfig(
            id = role.id,
            agentId = role.id,
            enabled = true,
            customDirective = role.defaultDirective,
            connectedTo = role.defaultConnections,
        )
    }
