package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.DirectorOutput
import com.example.ai.MultiAgentOrchestrator
import com.example.data.AgentConfig
import com.example.data.AgentMessage
import com.example.data.AgentRole
import com.example.data.GameProject
import com.example.data.GameRepository
import com.example.data.PipelineMode
import com.example.data.ProjectStatus
import com.example.data.SceneEntity
import com.example.data.UiState
import com.example.data.defaultAgentConfigMap
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StudioTab { PROJECTS, CREW, VIEWPORT, SPECS }

enum class AgentRunStatus { IDLE, RUNNING, DONE, ERROR, SKIPPED }

data class PipelineUiState(
    val running: Boolean = false,
    val activeAgentId: String? = null,
    val statusLine: String = "",
    val progress: Float = 0f,
    val agentStatuses: Map<String, AgentRunStatus> = AgentRole.entries.associate { it.id to AgentRunStatus.IDLE },
    val errorMessage: String? = null,
    val lastSuccessNote: String? = null,
)

private const val TAG = "StudioViewModel"
private const val STOP_TIMEOUT_MS = 5000L

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModel(
    private val repository: GameRepository,
    private val orchestrator: MultiAgentOrchestrator,
    val currentUserId: String,
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(StudioTab.PROJECTS)
    val selectedTab: StateFlow<StudioTab> = _selectedTab.asStateFlow()

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private val _selectedEntityId = MutableStateFlow<String?>(null)
    val selectedEntityId: StateFlow<String?> = _selectedEntityId.asStateFlow()

    private val _pipelineState = MutableStateFlow(PipelineUiState())
    val pipelineState: StateFlow<PipelineUiState> = _pipelineState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    val projectsState: StateFlow<UiState<List<GameProject>>> =
        repository.observeProjects(currentUserId)
            .map<List<GameProject>, UiState<List<GameProject>>> { list ->
                if (_selectedProjectId.value == null && list.isNotEmpty()) {
                    _selectedProjectId.value = list.first().id
                }
                UiState.Success(list)
            }
            .catch { error ->
                emit(handleStreamError(error, "Failed to load projects"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading,
            )

    val agentConfigs: StateFlow<Map<String, AgentConfig>> =
        repository.observeAgentConfigs(currentUserId)
            .map { list ->
                val base = defaultAgentConfigMap().toMutableMap()
                list.forEach { cfg ->
                    val role = AgentRole.fromId(cfg.agentId)
                    base[role.id] = cfg.copy(
                        customDirective = cfg.customDirective.ifBlank { role.defaultDirective }
                    )
                }
                base.toMap()
            }
            .catch { error ->
                val fs = unwrapFirestoreError(error)
                if (fs == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing agent configs", fs ?: error)
                emit(defaultAgentConfigMap())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = defaultAgentConfigMap(),
            )

    val activeEntitiesState: StateFlow<UiState<List<SceneEntity>>> =
        _selectedProjectId
            .flatMapLatest { projectId ->
                if (projectId.isNullOrBlank()) {
                    flowOf(UiState.Success(emptyList()))
                } else {
                    repository.observeEntities(currentUserId, projectId)
                        .map<List<SceneEntity>, UiState<List<SceneEntity>>> { UiState.Success(it) }
                        .catch { error -> emit(handleStreamError(error, "Failed to load 3D scene")) }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(emptyList()),
            )

    val activeMessagesState: StateFlow<UiState<List<AgentMessage>>> =
        _selectedProjectId
            .flatMapLatest { projectId ->
                if (projectId.isNullOrBlank()) {
                    flowOf(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(currentUserId, projectId)
                        .map<List<AgentMessage>, UiState<List<AgentMessage>>> { UiState.Success(it) }
                        .catch { error -> emit(handleStreamError(error, "Failed to load handoff log")) }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(emptyList()),
            )

    fun selectTab(tab: StudioTab) {
        _selectedTab.value = tab
    }

    fun selectProject(projectId: String, openTab: StudioTab? = null) {
        _selectedProjectId.value = projectId
        _selectedEntityId.value = null
        if (openTab != null) _selectedTab.value = openTab
    }

    fun selectEntity(entityId: String?) {
        _selectedEntityId.value = entityId
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun clearPipelineError() {
        _pipelineState.update { it.copy(errorMessage = null, lastSuccessNote = null) }
    }

    fun saveAgentConfig(config: AgentConfig) {
        viewModelScope.launch {
            repository.saveAgentConfig(config)
                .onSuccess { _toastMessage.value = "${AgentRole.fromId(config.agentId).displayName} updated" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to save agent config" }
        }
    }

    fun toggleAgentEnabled(role: AgentRole) {
        val current = agentConfigs.value[role.id] ?: defaultAgentConfigMap()[role.id]!!
        // Always keep at least World Architect or 1 agent active
        val enabledCount = agentConfigs.value.values.count { it.enabled }
        if (current.enabled && enabledCount <= 1) {
            _toastMessage.value = "Keep at least one AI agent active."
            return
        }
        saveAgentConfig(current.copy(enabled = !current.enabled))
    }

    fun toggleConnection(fromRole: AgentRole, toRole: AgentRole) {
        if (fromRole == toRole) return
        val current = agentConfigs.value[fromRole.id] ?: defaultAgentConfigMap()[fromRole.id]!!
        val next = current.connectedTo.toMutableList()
        if (toRole.id in next) next.remove(toRole.id) else next.add(toRole.id)
        saveAgentConfig(current.copy(connectedTo = next))
    }

    fun launchNewGamePipeline(
        title: String,
        prompt: String,
        genre: String,
        pipelineMode: PipelineMode,
    ) {
        if (_pipelineState.value.running) return
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) {
            _pipelineState.update { it.copy(errorMessage = "Describe your 3D game idea first.") }
            return
        }

        val configs = agentConfigs.value
        val activeIds = when (pipelineMode) {
            PipelineMode.FAST -> listOf("director", "world", "physics")
                .filter { configs[it]?.enabled != false }
                .ifEmpty { listOf("world") }
            else -> AgentRole.entries.map { it.id }
                .filter { configs[it]?.enabled != false }
                .ifEmpty { listOf("world") }
        }

        viewModelScope.launch {
            _selectedTab.value = StudioTab.CREW
            _pipelineState.value = PipelineUiState(
                running = true,
                statusLine = "Creating cloud project...",
                progress = 0.05f,
                agentStatuses = AgentRole.entries.associate {
                    it.id to if (it.id in activeIds) AgentRunStatus.IDLE else AgentRunStatus.SKIPPED
                },
            )

            val createRes = repository.createProject(
                title = title.ifBlank { cleanPrompt.take(28).trim() },
                prompt = cleanPrompt,
                genre = genre.ifBlank { "Arcade" },
                pipelineMode = pipelineMode,
                activeAgents = activeIds,
            )

            val projectId = createRes.getOrElse { error ->
                _pipelineState.update {
                    it.copy(
                        running = false,
                        errorMessage = error.localizedMessage ?: "Failed to create project.",
                    )
                }
                return@launch
            }

            _selectedProjectId.value = projectId
            var stageCounter = 0L
            repository.addMessage(
                projectId = projectId,
                fromAgent = "user",
                toAgent = activeIds.first(),
                summary = "Project brief dispatched",
                detail = cleanPrompt,
                stageOrder = stageCounter++,
                status = "info",
            )

            var workingProject = GameProject(
                id = projectId,
                userId = currentUserId,
                title = title.ifBlank { "Untitled 3D Game" },
                prompt = cleanPrompt,
                genre = genre.ifBlank { "Arcade" },
                pipelineMode = pipelineMode.id,
                activeAgents = activeIds,
            )
            var directorBrief: DirectorOutput? = null
            var latestEntities: List<SceneEntity> = emptyList()

            try {
                // 1. DIRECTOR AGENT
                if ("director" in activeIds) {
                    setAgentRunning("director", "Director crafting design brief...", 0.14f)
                    val brief = orchestrator.runDirector(
                        userPrompt = cleanPrompt,
                        genreHint = genre,
                        config = configs["director"],
                        onStatus = { msg -> _pipelineState.update { it.copy(statusLine = "Director: $msg") } },
                    )
                    directorBrief = brief
                    workingProject = workingProject.copy(
                        title = brief.title,
                        genre = brief.genre,
                        directorSummary = brief.summary,
                        coreLoop = brief.coreLoop,
                        winCondition = brief.winCondition,
                        cameraStyle = brief.cameraStyle,
                    )
                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "title" to brief.title,
                            "genre" to brief.genre,
                            "directorSummary" to brief.summary,
                            "coreLoop" to brief.coreLoop,
                            "winCondition" to brief.winCondition,
                            "cameraStyle" to brief.cameraStyle,
                        )
                    )
                    val nextTarget = configs["director"]?.connectedTo?.firstOrNull { it in activeIds } ?: "world"
                    repository.addMessage(
                        projectId = projectId,
                        fromAgent = "director",
                        toAgent = nextTarget,
                        summary = "Approved concept: ${brief.title}",
                        detail = "${brief.summary}\nCore loop: ${brief.coreLoop}",
                        stageOrder = stageCounter++,
                    )
                    markAgentDone("director", 0.28f)
                }

                // 2. WORLD ARCHITECT AGENT
                if ("world" in activeIds) {
                    setAgentRunning("world", "World Architect assembling 3D scene graph...", 0.34f)
                    val world = orchestrator.runWorldArchitect(
                        userPrompt = cleanPrompt,
                        directorBrief = directorBrief,
                        config = configs["world"],
                        onStatus = { msg -> _pipelineState.update { it.copy(statusLine = "World Architect: $msg") } },
                    )
                    latestEntities = world.entities
                    workingProject = workingProject.copy(
                        skyColor = world.skyColor,
                        groundColor = world.groundColor,
                        gridColor = world.gridColor,
                        fogColor = world.fogColor,
                        accentColor = world.accentColor,
                        entityCount = world.entities.size.toLong(),
                    )
                    repository.replaceEntities(projectId, world.entities)
                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "skyColor" to world.skyColor,
                            "groundColor" to world.groundColor,
                            "gridColor" to world.gridColor,
                            "fogColor" to world.fogColor,
                            "accentColor" to world.accentColor,
                        )
                    )
                    val nextTarget = configs["world"]?.connectedTo?.firstOrNull { it in activeIds } ?: "physics"
                    repository.addMessage(
                        projectId = projectId,
                        fromAgent = "world",
                        toAgent = nextTarget,
                        summary = "Built ${world.entities.size} 3D entities",
                        detail = world.designNote,
                        stageOrder = stageCounter++,
                    )
                    markAgentDone("world", 0.54f)
                }

                // 3. PHYSICS & MECHANICS AGENT
                if ("physics" in activeIds) {
                    setAgentRunning("physics", "Physics Engineer tuning mechanics & Kotlin script...", 0.58f)
                    val physics = orchestrator.runPhysicsEngineer(
                        projectTitle = workingProject.title,
                        genre = workingProject.genre,
                        coreLoop = workingProject.coreLoop.ifBlank { cleanPrompt },
                        entities = latestEntities,
                        config = configs["physics"],
                        onStatus = { msg -> _pipelineState.update { it.copy(statusLine = "Physics Engineer: $msg") } },
                    )
                    workingProject = workingProject.copy(
                        gravity = physics.gravity,
                        moveSpeed = physics.moveSpeed,
                        jumpForce = physics.jumpForce,
                        scorePerItem = physics.scorePerItem,
                        controlsSummary = physics.controlsSummary,
                        hudObjective = physics.hudObjective,
                        kotlinScript = physics.kotlinScript,
                    )
                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "gravity" to physics.gravity,
                            "moveSpeed" to physics.moveSpeed,
                            "jumpForce" to physics.jumpForce,
                            "scorePerItem" to physics.scorePerItem,
                            "controlsSummary" to physics.controlsSummary,
                            "hudObjective" to physics.hudObjective,
                            "kotlinScript" to physics.kotlinScript,
                        )
                    )
                    val nextTarget = configs["physics"]?.connectedTo?.firstOrNull { it in activeIds } ?: "shader"
                    repository.addMessage(
                        projectId = projectId,
                        fromAgent = "physics",
                        toAgent = nextTarget,
                        summary = "Tuned gravity ${"%.1f".format(physics.gravity)} & generated script",
                        detail = physics.tuningNote,
                        stageOrder = stageCounter++,
                    )
                    markAgentDone("physics", 0.72f)
                }

                // 4. SHADER & AUDIO AGENT
                if ("shader" in activeIds) {
                    setAgentRunning("shader", "Shader & Audio crafting lighting & ambience...", 0.76f)
                    val shader = orchestrator.runShaderAgent(
                        project = workingProject,
                        entities = latestEntities,
                        config = configs["shader"],
                        onStatus = { msg -> _pipelineState.update { it.copy(statusLine = "Shader & Audio: $msg") } },
                    )
                    workingProject = workingProject.copy(
                        skyColor = shader.skyColor,
                        gridColor = shader.gridColor,
                        fogColor = shader.fogColor,
                        accentColor = shader.accentColor,
                        lightingRig = shader.lightingRig,
                        musicMood = shader.musicMood,
                        sfxNotes = shader.sfxNotes,
                    )
                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "skyColor" to shader.skyColor,
                            "gridColor" to shader.gridColor,
                            "fogColor" to shader.fogColor,
                            "accentColor" to shader.accentColor,
                            "lightingRig" to shader.lightingRig,
                            "musicMood" to shader.musicMood,
                            "sfxNotes" to shader.sfxNotes,
                        )
                    )
                    val nextTarget = configs["shader"]?.connectedTo?.firstOrNull { it in activeIds } ?: "qa"
                    repository.addMessage(
                        projectId = projectId,
                        fromAgent = "shader",
                        toAgent = nextTarget,
                        summary = "Applied lighting rig & audio palette",
                        detail = "Music: ${shader.musicMood}. ${shader.lightingRig}",
                        stageOrder = stageCounter++,
                    )
                    markAgentDone("shader", 0.86f)
                }

                // 5. QA CRITIC AGENT
                if ("qa" in activeIds) {
                    setAgentRunning("qa", "QA Critic reviewing playability...", 0.90f)
                    val qa = orchestrator.runQaCritic(
                        project = workingProject,
                        entities = latestEntities,
                        config = configs["qa"],
                        onStatus = { msg -> _pipelineState.update { it.copy(statusLine = "QA Critic: $msg") } },
                    )
                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "qaScore" to qa.score,
                            "qaSummary" to qa.summary,
                            "qaTips" to qa.tips,
                        )
                    )
                    repository.addMessage(
                        projectId = projectId,
                        fromAgent = "qa",
                        toAgent = "user",
                        summary = "QA Score: ${qa.score}/100",
                        detail = qa.summary,
                        stageOrder = stageCounter++,
                    )
                    markAgentDone("qa", 0.96f)

                    // Optional automated polish pass in Deep Critique mode
                    if (pipelineMode == PipelineMode.CRITIC && "world" in activeIds && qa.tips.isNotEmpty()) {
                        setAgentRunning("world", "Deep Critique: applying top QA polish...", 0.97f)
                        val polished = orchestrator.runWorldArchitect(
                            userPrompt = cleanPrompt,
                            directorBrief = directorBrief,
                            existingEntities = latestEntities,
                            refinementInstruction = "Apply these QA fixes: ${qa.tips.take(2).joinToString("; ")}",
                            config = configs["world"],
                        )
                        repository.replaceEntities(projectId, polished.entities)
                        repository.addMessage(
                            projectId = projectId,
                            fromAgent = "world",
                            toAgent = "qa",
                            summary = "Applied QA polish pass (${polished.entities.size} entities)",
                            detail = polished.designNote,
                            stageOrder = stageCounter++,
                        )
                        markAgentDone("world", 0.99f)
                    }
                }

                repository.updateProjectFields(projectId, mapOf("status" to ProjectStatus.READY.id))
                _pipelineState.update {
                    it.copy(
                        running = false,
                        activeAgentId = null,
                        progress = 1f,
                        statusLine = "Build complete! Opening 3D Viewport...",
                        lastSuccessNote = "${workingProject.title} built by ${activeIds.size} connected agents.",
                    )
                }
                _toastMessage.value = "${workingProject.title} is ready to play!"
                _selectedTab.value = StudioTab.VIEWPORT
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Multi-agent pipeline failed", e)
                val failedAgent = _pipelineState.value.activeAgentId
                val message = e.localizedMessage ?: "Agent pipeline failed. Please try again."
                repository.updateProjectFields(projectId, mapOf("status" to ProjectStatus.ERROR.id))
                if (failedAgent != null) {
                    repository.addMessage(
                        projectId = projectId,
                        fromAgent = failedAgent,
                        toAgent = "user",
                        summary = "${AgentRole.fromId(failedAgent).displayName} encountered an error",
                        detail = message.take(1500),
                        stageOrder = stageCounter,
                        status = "error",
                    )
                }
                _pipelineState.update { st ->
                    val nextStatuses = st.agentStatuses.toMutableMap()
                    if (failedAgent != null) nextStatuses[failedAgent] = AgentRunStatus.ERROR
                    st.copy(
                        running = false,
                        activeAgentId = null,
                        agentStatuses = nextStatuses,
                        statusLine = "Pipeline paused",
                        errorMessage = message,
                    )
                }
            }
        }
    }

    fun refineActiveScene(instruction: String) {
        val cleanInstruction = instruction.trim()
        val projectId = _selectedProjectId.value ?: return
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return
        val entities = (activeEntitiesState.value as? UiState.Success)?.data ?: emptyList()
        if (cleanInstruction.isBlank() || _pipelineState.value.running) return

        val configs = agentConfigs.value
        viewModelScope.launch {
            _pipelineState.value = PipelineUiState(
                running = true,
                activeAgentId = "world",
                statusLine = "Refining 3D scene with World & Physics agents...",
                progress = 0.25f,
                agentStatuses = mapOf(
                    "world" to AgentRunStatus.RUNNING,
                    "physics" to AgentRunStatus.IDLE,
                ),
            )
            val stageBase = ((activeMessagesState.value as? UiState.Success)?.data?.maxOfOrNull { it.stageOrder } ?: 0L) + 1L
            try {
                repository.addMessage(
                    projectId = projectId,
                    fromAgent = "user",
                    toAgent = "world",
                    summary = "Refinement request",
                    detail = cleanInstruction,
                    stageOrder = stageBase,
                    status = "info",
                )
                val world = orchestrator.runWorldArchitect(
                    userPrompt = project.prompt,
                    directorBrief = DirectorOutput(
                        title = project.title,
                        genre = project.genre,
                        summary = project.directorSummary,
                        coreLoop = project.coreLoop,
                        winCondition = project.winCondition,
                        cameraStyle = project.cameraStyle,
                        paletteNotes = project.accentColor,
                    ),
                    existingEntities = entities,
                    refinementInstruction = cleanInstruction,
                    config = configs["world"],
                )
                repository.replaceEntities(projectId, world.entities)
                repository.updateProjectFields(
                    projectId,
                    mapOf(
                        "skyColor" to world.skyColor,
                        "groundColor" to world.groundColor,
                        "gridColor" to world.gridColor,
                        "fogColor" to world.fogColor,
                        "accentColor" to world.accentColor,
                    )
                )
                repository.addMessage(
                    projectId = projectId,
                    fromAgent = "world",
                    toAgent = "physics",
                    summary = "Updated scene (${world.entities.size} entities)",
                    detail = world.designNote,
                    stageOrder = stageBase + 1L,
                )

                setAgentRunning("physics", "Physics Engineer rebalancing...", 0.72f)
                val physics = orchestrator.runPhysicsEngineer(
                    projectTitle = project.title,
                    genre = project.genre,
                    coreLoop = project.coreLoop.ifBlank { project.prompt },
                    entities = world.entities,
                    config = configs["physics"],
                    refinementNote = cleanInstruction,
                )
                repository.updateProjectFields(
                    projectId,
                    mapOf(
                        "gravity" to physics.gravity,
                        "moveSpeed" to physics.moveSpeed,
                        "jumpForce" to physics.jumpForce,
                        "scorePerItem" to physics.scorePerItem,
                        "controlsSummary" to physics.controlsSummary,
                        "hudObjective" to physics.hudObjective,
                        "kotlinScript" to physics.kotlinScript,
                        "status" to ProjectStatus.READY.id,
                    )
                )
                repository.addMessage(
                    projectId = projectId,
                    fromAgent = "physics",
                    toAgent = "user",
                    summary = "Rebalanced physics & updated script",
                    detail = physics.tuningNote,
                    stageOrder = stageBase + 2L,
                )
                _pipelineState.value = PipelineUiState(
                    running = false,
                    progress = 1f,
                    lastSuccessNote = "Scene updated by World + Physics agents.",
                )
                _toastMessage.value = "Scene refined by crew!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scene refinement failed", e)
                _pipelineState.update {
                    it.copy(
                        running = false,
                        activeAgentId = null,
                        errorMessage = e.localizedMessage ?: "Refinement failed.",
                    )
                }
            }
        }
    }

    fun addEntity(entity: SceneEntity) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.addEntity(projectId, entity)
                .onSuccess { newId ->
                    _selectedEntityId.value = newId
                    _toastMessage.value = "Added ${entity.name}"
                }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not add entity" }
        }
    }

    fun updateEntity(entity: SceneEntity) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.updateEntity(projectId, entity)
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not update entity" }
        }
    }

    fun deleteEntity(entityId: String) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.deleteEntity(projectId, entityId)
                .onSuccess {
                    if (_selectedEntityId.value == entityId) _selectedEntityId.value = null
                    _toastMessage.value = "Removed object"
                }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not remove object" }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
                .onSuccess {
                    if (_selectedProjectId.value == projectId) {
                        _selectedProjectId.value = null
                        _selectedEntityId.value = null
                    }
                    _toastMessage.value = "Project deleted"
                }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to delete project" }
        }
    }

    private fun setAgentRunning(agentId: String, status: String, progress: Float) {
        _pipelineState.update { st ->
            val next = st.agentStatuses.toMutableMap()
            next[agentId] = AgentRunStatus.RUNNING
            st.copy(
                activeAgentId = agentId,
                statusLine = status,
                progress = progress,
                agentStatuses = next,
            )
        }
    }

    private fun markAgentDone(agentId: String, progress: Float) {
        _pipelineState.update { st ->
            val next = st.agentStatuses.toMutableMap()
            next[agentId] = AgentRunStatus.DONE
            st.copy(progress = progress, agentStatuses = next)
        }
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private fun handleStreamError(error: Throwable, fallback: String): UiState.Error {
        val fsError = unwrapFirestoreError(error)
        if (fsError == null && error is CancellationException) throw error
        val root = fsError ?: error
        Log.w(TAG, fallback, root)
        return UiState.Error(root.message ?: fallback)
    }
}
