package com.example.ai

import android.util.Log
import com.example.data.AgentConfig
import com.example.data.AgentRole
import com.example.data.EntityRole
import com.example.data.GameProject
import com.example.data.MotionType
import com.example.data.SceneEntity
import com.example.data.ShapeType
import com.example.data.sanitizeHexColor
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "MultiAgentOrch"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class DirectorOutput(
    val title: String,
    val genre: String,
    val summary: String,
    val coreLoop: String,
    val winCondition: String,
    val cameraStyle: String,
    val paletteNotes: String,
)

data class WorldOutput(
    val skyColor: String,
    val groundColor: String,
    val gridColor: String,
    val fogColor: String,
    val accentColor: String,
    val entities: List<SceneEntity>,
    val designNote: String,
)

data class PhysicsOutput(
    val gravity: Double,
    val moveSpeed: Double,
    val jumpForce: Double,
    val scorePerItem: Long,
    val controlsSummary: String,
    val hudObjective: String,
    val kotlinScript: String,
    val tuningNote: String,
)

data class ShaderOutput(
    val skyColor: String,
    val gridColor: String,
    val fogColor: String,
    val accentColor: String,
    val lightingRig: String,
    val musicMood: String,
    val sfxNotes: String,
)

data class QaOutput(
    val score: Long,
    val summary: String,
    val tips: List<String>,
)

class MultiAgentOrchestrator {

    private val directorSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Catchy short 3D game title (max 36 chars)"),
            "genre" to Schema.string(description = "Short genre label (e.g. Parkour, Sci-Fi, Arena)"),
            "summary" to Schema.string(description = "Concise creative direction brief (2-3 sentences)"),
            "coreLoop" to Schema.string(description = "Moment-to-moment gameplay loop"),
            "winCondition" to Schema.string(description = "How the player wins"),
            "cameraStyle" to Schema.string(description = "Camera framing description"),
            "paletteNotes" to Schema.string(description = "Recommended hex color palette notes"),
        )
    )

    private val worldSchema = Schema.obj(
        properties = mapOf(
            "skyColor" to Schema.string(description = "Dark atmospheric sky color hex #RRGGBB"),
            "groundColor" to Schema.string(description = "Ground plane hex #RRGGBB"),
            "gridColor" to Schema.string(description = "Blueprint grid line hex #RRGGBB"),
            "fogColor" to Schema.string(description = "Horizon fog hex #RRGGBB"),
            "accentColor" to Schema.string(description = "Primary neon/accent hex #RRGGBB"),
            "designNote" to Schema.string(description = "Short note explaining level layout"),
            "entities" to Schema.array(
                description = "14 to 22 well-spaced 3D scene entities forming a playable level centered around x in [-10,10], z in [-12,10], y >= 0",
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Unique concise entity name"),
                        "shape" to Schema.enumeration(ShapeType.entries.map { it.id }),
                        "role" to Schema.enumeration(EntityRole.entries.map { it.id }),
                        "motion" to Schema.enumeration(MotionType.entries.map { it.id }),
                        "x" to Schema.double(description = "World X in [-10.0, 10.0]"),
                        "y" to Schema.double(description = "World Y center in [0.2, 7.0]"),
                        "z" to Schema.double(description = "World Z in [-12.0, 10.0]"),
                        "scaleX" to Schema.double(description = "Scale X in [0.4, 5.0]"),
                        "scaleY" to Schema.double(description = "Scale Y in [0.3, 6.0]"),
                        "scaleZ" to Schema.double(description = "Scale Z in [0.4, 5.0]"),
                        "rotY" to Schema.double(description = "Yaw rotation degrees in [0, 360]"),
                        "colorHex" to Schema.string(description = "Hex color #RRGGBB"),
                        "emissive" to Schema.boolean(description = "True for glowing accents, collectibles, goals, beacons"),
                    )
                )
            ),
        )
    )

    private val physicsSchema = Schema.obj(
        properties = mapOf(
            "gravity" to Schema.double(description = "Gravity acceleration in [5.0, 28.0]"),
            "moveSpeed" to Schema.double(description = "Player speed in [4.0, 16.0]"),
            "jumpForce" to Schema.double(description = "Jump impulse in [6.0, 18.0]"),
            "scorePerItem" to Schema.integer(description = "Points per collectible in [25, 500]"),
            "controlsSummary" to Schema.string(description = "Short control instructions"),
            "hudObjective" to Schema.string(description = "Very short objective banner (max 50 chars)"),
            "kotlinScript" to Schema.string(description = "Clean, concise Kotlin gameplay controller snippet (25-45 lines)"),
            "tuningNote" to Schema.string(description = "One-sentence summary of physics tuning"),
        )
    )

    private val shaderSchema = Schema.obj(
        properties = mapOf(
            "skyColor" to Schema.string(description = "Refined sky color hex #RRGGBB"),
            "gridColor" to Schema.string(description = "Refined grid color hex #RRGGBB"),
            "fogColor" to Schema.string(description = "Refined fog color hex #RRGGBB"),
            "accentColor" to Schema.string(description = "Refined accent color hex #RRGGBB"),
            "lightingRig" to Schema.string(description = "Key, rim, and ambient lighting rig notes"),
            "musicMood" to Schema.string(description = "Adaptive soundtrack mood"),
            "sfxNotes" to Schema.string(description = "Sound effect palette for jump, pickup, hazard, goal"),
        )
    )

    private val qaSchema = Schema.obj(
        properties = mapOf(
            "score" to Schema.integer(description = "Overall playability score from 60 to 99"),
            "summary" to Schema.string(description = "Concise 2-sentence critique of the 3D scene and mechanics"),
            "tips" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 specific, actionable polish recommendations"
            ),
        )
    )

    private fun buildModelPair(schema: Schema, maxTokens: Int = 4096): Pair<GenerativeModel, GenerativeModel> {
        val primary = Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
        val fallback = Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
        return primary to fallback
    }

    private val directorModels by lazy { buildModelPair(directorSchema, 4096) }
    private val worldModels by lazy { buildModelPair(worldSchema, 8192) }
    private val physicsModels by lazy { buildModelPair(physicsSchema, 4096) }
    private val shaderModels by lazy { buildModelPair(shaderSchema, 4096) }
    private val qaModels by lazy { buildModelPair(qaSchema, 4096) }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun runJsonWithFallback(
        pair: Pair<GenerativeModel, GenerativeModel>,
        prompt: String,
        onStatusText: ((String) -> Unit)? = null,
    ): JSONObject {
        val raw = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamToText(pair.first, prompt, onStatusText)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to $FALLBACK_MODEL", e)
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamToText(pair.second, prompt, onStatusText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; failing over to $FALLBACK_MODEL", e)
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamToText(pair.second, prompt, onStatusText)
            }
        }
        if (raw.isBlank()) {
            throw IllegalStateException("AI agent returned an empty response.")
        }
        return JSONObject(raw)
    }

    private suspend fun streamToText(
        model: GenerativeModel,
        prompt: String,
        onStatusText: ((String) -> Unit)?,
    ): String {
        val buffer = StringBuilder()
        var reportedStart = false
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                if (!reportedStart) {
                    reportedStart = true
                    onStatusText?.invoke("Receiving structured output...")
                }
            }
        }
        return buffer.toString()
    }

    suspend fun runDirector(
        userPrompt: String,
        genreHint: String,
        config: AgentConfig?,
        onStatus: (String) -> Unit = {},
    ): DirectorOutput {
        val directive = config?.customDirective?.takeIf { it.isNotBlank() }
            ?: AgentRole.DIRECTOR.defaultDirective
        val prompt = """
            You are the DIRECTOR AI agent in a multi-agent 3D game creation studio called ForgeCrew.
            Analyze the user's game idea and emit a crisp, inspiring design brief that downstream World Architect and Physics agents will execute.
            User idea: "$userPrompt"
            Preferred genre: "$genreHint"
            Director directive: "$directive"
            Keep every field punchy and concrete.
        """.trimIndent()

        val json = runJsonWithFallback(directorModels, prompt, onStatus)
        return DirectorOutput(
            title = json.optString("title", "Untitled 3D Game").take(80),
            genre = json.optString("genre", genreHint).take(40),
            summary = json.optString("summary", "").take(2000),
            coreLoop = json.optString("coreLoop", "").take(1000),
            winCondition = json.optString("winCondition", "Reach the glowing goal beacon.").take(500),
            cameraStyle = json.optString("cameraStyle", "Elevated orbit / chase camera").take(250),
            paletteNotes = json.optString("paletteNotes", "Deep obsidian slate with cyan and coral accents"),
        )
    }

    suspend fun runWorldArchitect(
        userPrompt: String,
        directorBrief: DirectorOutput?,
        existingEntities: List<SceneEntity> = emptyList(),
        refinementInstruction: String? = null,
        config: AgentConfig?,
        onStatus: (String) -> Unit = {},
    ): WorldOutput {
        val directive = config?.customDirective?.takeIf { it.isNotBlank() }
            ?: AgentRole.WORLD.defaultDirective
        val briefContext = directorBrief?.let {
            "Title: ${it.title}\nGenre: ${it.genre}\nCore Loop: ${it.coreLoop}\nWin: ${it.winCondition}\nPalette: ${it.paletteNotes}"
        } ?: "No upstream director brief; infer directly from the game concept."

        val existingContext = if (existingEntities.isNotEmpty() && !refinementInstruction.isNullOrBlank()) {
            val summary = existingEntities.take(24).joinToString("\n") {
                "- ${it.name}: shape=${it.shape}, role=${it.role}, motion=${it.motion}, pos=(${it.x}, ${it.y}, ${it.z}), scale=(${it.scaleX}, ${it.scaleY}, ${it.scaleZ}), color=${it.colorHex}, emissive=${it.emissive}"
            }
            "\nExisting 3D Scene:\n$summary\nUser/QA Refinement Request: \"$refinementInstruction\"\nPreserve strong elements while applying the requested upgrades."
        } else ""

        val prompt = """
            You are the WORLD ARCHITECT AI agent in ForgeCrew, a real-time 3D game builder.
            Construct a playable, visually striking low-poly 3D scene using ONLY the allowed shapes: cube, platform, cylinder, sphere, pyramid, ring, crystal, arch.
            Rules:
            - Include EXACTLY 1 entity with role="player" near (0, 0.7, 6) with scale around (0.8, 1.2, 0.8).
            - Include EXACTLY 1 entity with role="goal" (emissive=true, prominent landmark like pyramid/ring/arch) far from player near z in [-9, -6].
            - Include 3 to 5 entities with role="collectible" (crystal/ring/sphere, emissive=true, motion="spin" or "float").
            - Include 2 to 4 entities with role="obstacle" or role="enemy" (distinct warm color, e.g., #FF6B4A or #F43F5E).
            - Include 4 to 8 entities with role="terrain" (platforms/stepping stones/pillars) and 2 to 4 "landmark" towers or arches for silhouette drama.
            - Keep ground-resting platforms centered at y = scaleY/2 so players can stand on them smoothly.
            - Use cohesive dark sky/fog/ground colors so luminous cyan/emerald/coral accents pop in a dark viewport.
            - All hex colors must be #RRGGBB format.
            Original concept: "$userPrompt"
            Upstream Director Brief:
            $briefContext
            $existingContext
            Architect directive: "$directive"
        """.trimIndent()

        val json = runJsonWithFallback(worldModels, prompt, onStatus)
        val entitiesJson = json.optJSONArray("entities") ?: JSONArray()
        val parsedEntities = mutableListOf<SceneEntity>()
        for (i in 0 until entitiesJson.length().coerceAtMost(40)) {
            val obj = entitiesJson.optJSONObject(i) ?: continue
            parsedEntities.add(
                SceneEntity(
                    name = obj.optString("name", "Mesh ${i + 1}").take(60),
                    shape = ShapeType.fromId(obj.optString("shape", "cube")).id,
                    role = EntityRole.fromId(obj.optString("role", "terrain")).id,
                    motion = MotionType.fromId(obj.optString("motion", "static")).id,
                    x = obj.optDouble("x", 0.0).coerceIn(-12.0, 12.0),
                    y = obj.optDouble("y", 0.6).coerceIn(0.2, 10.0),
                    z = obj.optDouble("z", 0.0).coerceIn(-14.0, 12.0),
                    scaleX = obj.optDouble("scaleX", 1.2).coerceIn(0.3, 8.0),
                    scaleY = obj.optDouble("scaleY", 1.0).coerceIn(0.25, 8.0),
                    scaleZ = obj.optDouble("scaleZ", 1.2).coerceIn(0.3, 8.0),
                    rotY = obj.optDouble("rotY", 0.0).coerceIn(-360.0, 360.0),
                    colorHex = sanitizeHexColor(obj.optString("colorHex"), "#22D3EE"),
                    emissive = obj.optBoolean("emissive", false),
                )
            )
        }

        // Guarantee playable player + goal anchors if the model ever omits one
        val ensured = parsedEntities.toMutableList()
        if (ensured.none { it.role == EntityRole.PLAYER.id }) {
            ensured.add(
                SceneEntity(
                    name = "Player Avatar",
                    shape = ShapeType.CUBE.id,
                    role = EntityRole.PLAYER.id,
                    motion = MotionType.STATIC.id,
                    x = 0.0, y = 0.8, z = 6.5,
                    scaleX = 0.8, scaleY = 1.2, scaleZ = 0.8,
                    colorHex = "#22D3EE", emissive = true,
                )
            )
        }
        if (ensured.none { it.role == EntityRole.GOAL.id }) {
            ensured.add(
                SceneEntity(
                    name = "Goal Beacon",
                    shape = ShapeType.PYRAMID.id,
                    role = EntityRole.GOAL.id,
                    motion = MotionType.PULSE.id,
                    x = 0.0, y = 1.6, z = -8.5,
                    scaleX = 1.6, scaleY = 3.0, scaleZ = 1.6,
                    colorHex = "#FF6B4A", emissive = true,
                )
            )
        }

        return WorldOutput(
            skyColor = sanitizeHexColor(json.optString("skyColor"), "#0B0F17"),
            groundColor = sanitizeHexColor(json.optString("groundColor"), "#141C2B"),
            gridColor = sanitizeHexColor(json.optString("gridColor"), "#22D3EE"),
            fogColor = sanitizeHexColor(json.optString("fogColor"), "#0F172A"),
            accentColor = sanitizeHexColor(json.optString("accentColor"), "#FF6B4A"),
            entities = ensured,
            designNote = json.optString("designNote", "Generated ${ensured.size} 3D entities.").take(400),
        )
    }

    suspend fun runPhysicsEngineer(
        projectTitle: String,
        genre: String,
        coreLoop: String,
        entities: List<SceneEntity>,
        config: AgentConfig?,
        refinementNote: String? = null,
        onStatus: (String) -> Unit = {},
    ): PhysicsOutput {
        val directive = config?.customDirective?.takeIf { it.isNotBlank() }
            ?: AgentRole.PHYSICS.defaultDirective
        val collectibles = entities.count { it.role == EntityRole.COLLECTIBLE.id }
        val hazards = entities.count { it.role == EntityRole.OBSTACLE.id || it.role == EntityRole.ENEMY.id }
        val prompt = """
            You are the PHYSICS & MECHANICS AI agent in ForgeCrew.
            Tune playable physics parameters and write a clean, idiomatic Kotlin gameplay controller snippet tailored to this 3D scene.
            Game: "$projectTitle" ($genre)
            Core loop: "$coreLoop"
            Scene summary: ${entities.size} entities ($collectibles collectibles, $hazards obstacles/hazards).
            ${refinementNote?.let { "Refinement instruction: \"$it\"" } ?: ""}
            Directive: "$directive"
        """.trimIndent()

        val json = runJsonWithFallback(physicsModels, prompt, onStatus)
        return PhysicsOutput(
            gravity = json.optDouble("gravity", 16.0).coerceIn(5.0, 28.0),
            moveSpeed = json.optDouble("moveSpeed", 8.5).coerceIn(4.0, 16.0),
            jumpForce = json.optDouble("jumpForce", 10.5).coerceIn(6.0, 18.0),
            scorePerItem = json.optLong("scorePerItem", 100L).coerceIn(25L, 500L),
            controlsSummary = json.optString("controlsSummary", "D-pad moves, Jump leaps.").take(500),
            hudObjective = json.optString("hudObjective", "Collect orbs & reach the goal").take(250),
            kotlinScript = json.optString("kotlinScript", "// Generated game controller").take(14000),
            tuningNote = json.optString("tuningNote", "Physics constants tuned.").take(300),
        )
    }

    suspend fun runShaderAgent(
        project: GameProject,
        entities: List<SceneEntity>,
        config: AgentConfig?,
        onStatus: (String) -> Unit = {},
    ): ShaderOutput {
        val directive = config?.customDirective?.takeIf { it.isNotBlank() }
            ?: AgentRole.SHADER.defaultDirective
        val prompt = """
            You are the SHADER & AUDIO AI agent in ForgeCrew.
            Design the atmosphere, lighting rig, hex color refinements, music mood, and sound effect palette for this 3D game.
            Game: "${project.title}" (${project.genre})
            Prompt: "${project.prompt}"
            Current palette: sky=${project.skyColor}, grid=${project.gridColor}, fog=${project.fogColor}, accent=${project.accentColor}
            Emissive objects: ${entities.count { it.emissive }} of ${entities.size}.
            Keep skyColor dark (#080D16 to #1A1228 style) so neon geometry pops.
            Directive: "$directive"
        """.trimIndent()

        val json = runJsonWithFallback(shaderModels, prompt, onStatus)
        return ShaderOutput(
            skyColor = sanitizeHexColor(json.optString("skyColor"), project.skyColor),
            gridColor = sanitizeHexColor(json.optString("gridColor"), project.gridColor),
            fogColor = sanitizeHexColor(json.optString("fogColor"), project.fogColor),
            accentColor = sanitizeHexColor(json.optString("accentColor"), project.accentColor),
            lightingRig = json.optString("lightingRig", "Directional cyan key + warm rim light").take(1100),
            musicMood = json.optString("musicMood", "Driving dark synth ambience").take(350),
            sfxNotes = json.optString("sfxNotes", "Crisp chime on pickup, low thud on landing").take(1600),
        )
    }

    suspend fun runQaCritic(
        project: GameProject,
        entities: List<SceneEntity>,
        config: AgentConfig?,
        onStatus: (String) -> Unit = {},
    ): QaOutput {
        val directive = config?.customDirective?.takeIf { it.isNotBlank() }
            ?: AgentRole.QA.defaultDirective
        val roleCounts = entities.groupingBy { it.role }.eachCount()
        val prompt = """
            You are the QA CRITIC AI agent in ForgeCrew.
            Audit this multi-agent 3D game build for playability, readability, level flow, and polish.
            Game: "${project.title}" (${project.genre})
            Core loop: "${project.coreLoop}"
            Win condition: "${project.winCondition}"
            Physics: gravity=${project.gravity}, speed=${project.moveSpeed}, jump=${project.jumpForce}
            Scene composition: ${entities.size} entities — $roleCounts
            Lighting: ${project.lightingRig}
            Directive: "$directive"
            Return a realistic playability score (60..99), concise 2-sentence review, and 3 to 5 crisp, concrete tips the user can tap to apply via the agents.
        """.trimIndent()

        val json = runJsonWithFallback(qaModels, prompt, onStatus)
        val tipsArr = json.optJSONArray("tips") ?: JSONArray()
        val tips = (0 until tipsArr.length().coerceAtMost(6))
            .mapNotNull { tipsArr.optString(it).takeIf { s -> s.isNotBlank() }?.take(180) }
        return QaOutput(
            score = json.optLong("score", 84L).coerceIn(0L, 100L),
            summary = json.optString("summary", "Solid playable layout with clear visual landmarks.").take(2200),
            tips = tips.ifEmpty { listOf("Add an extra collectible along the outer flank") },
        )
    }
}
