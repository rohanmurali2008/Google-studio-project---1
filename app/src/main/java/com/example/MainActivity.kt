package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.MultiAgentOrchestrator
import com.example.data.GameRepository
import com.example.data.UiState
import com.example.data.configureAppCheck
import com.example.ui.AuthScreen
import com.example.ui.CrewGraphScreen
import com.example.ui.ProjectsScreen
import com.example.ui.SpecsScreen
import com.example.ui.ViewportScreen
import com.example.ui.signOutFromStudio
import com.example.ui.theme.ForgeCrewTheme
import com.example.viewmodel.StudioTab
import com.example.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure App Check with launch intent before Compose UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            ForgeCrewTheme {
                ForgeCrewRoot()
            }
        }
    }
}

@Composable
private fun ForgeCrewRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedStudio(
                currentUserId = user.uid,
                userDisplayName = user.displayName ?: user.email?.substringBefore("@") ?: "Creator",
            )
        }
    }
}

private data class NavItem(
    val tab: StudioTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

private val NAV_ITEMS = listOf(
    NavItem(StudioTab.PROJECTS, R.string.nav_projects, Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen, "nav_projects"),
    NavItem(StudioTab.CREW, R.string.nav_crew, Icons.Filled.Hub, Icons.Outlined.Hub, "nav_crew"),
    NavItem(StudioTab.VIEWPORT, R.string.nav_viewport, Icons.Filled.ViewInAr, Icons.Outlined.ViewInAr, "nav_viewport"),
    NavItem(StudioTab.SPECS, R.string.nav_specs, Icons.Filled.Description, Icons.Outlined.Description, "nav_specs"),
)

@Composable
private fun AuthenticatedStudio(
    currentUserId: String,
    userDisplayName: String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: StudioViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                StudioViewModel(
                    repository = GameRepository(db),
                    orchestrator = MultiAgentOrchestrator(),
                    currentUserId = currentUserId,
                )
            }
        }
    )

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val selectedEntityId by viewModel.selectedEntityId.collectAsStateWithLifecycle()
    val entitiesState by viewModel.activeEntitiesState.collectAsStateWithLifecycle()
    val messagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val agentConfigs by viewModel.agentConfigs.collectAsStateWithLifecycle()
    val pipelineState by viewModel.pipelineState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    if (selectedTab != StudioTab.PROJECTS) {
        BackHandler { viewModel.selectTab(StudioTab.PROJECTS) }
    }

    val projects = (projectsState as? UiState.Success)?.data.orEmpty()
    val activeProject = projects.firstOrNull { it.id == selectedProjectId }
    val activeEntities = (entitiesState as? UiState.Success)?.data.orEmpty()
    val activeMessages = (messagesState as? UiState.Success)?.data.orEmpty()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.statusBars,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = selectedTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag(item.tag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = selectedTab == item.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag(item.tag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (selectedTab) {
                        StudioTab.PROJECTS -> ProjectsScreen(
                            projectsState = projectsState,
                            selectedProjectId = selectedProjectId,
                            activeEntities = activeEntities,
                            userDisplayName = userDisplayName,
                            isPipelineRunning = pipelineState.running,
                            onSelectProject = { id -> viewModel.selectProject(id, StudioTab.VIEWPORT) },
                            onOpenCrew = { viewModel.selectTab(StudioTab.CREW) },
                            onLaunchGame = { title, prompt, genre, mode ->
                                viewModel.launchNewGamePipeline(title, prompt, genre, mode)
                            },
                            onDeleteProject = { id -> viewModel.deleteProject(id) },
                            onSignOut = {
                                signOutFromStudio(credentialManager, scope)
                            },
                        )

                        StudioTab.CREW -> CrewGraphScreen(
                            agentConfigs = agentConfigs,
                            pipelineState = pipelineState,
                            onToggleAgent = viewModel::toggleAgentEnabled,
                            onToggleConnection = viewModel::toggleConnection,
                            onSaveDirective = viewModel::saveAgentConfig,
                            onLaunchPipeline = { title, prompt, genre, mode ->
                                viewModel.launchNewGamePipeline(title, prompt, genre, mode)
                            },
                            onDismissError = viewModel::clearPipelineError,
                        )

                        StudioTab.VIEWPORT -> ViewportScreen(
                            project = activeProject,
                            entities = activeEntities,
                            selectedEntityId = selectedEntityId,
                            pipelineState = pipelineState,
                            onSelectEntity = viewModel::selectEntity,
                            onAddEntity = viewModel::addEntity,
                            onUpdateEntity = viewModel::updateEntity,
                            onDeleteEntity = viewModel::deleteEntity,
                            onRefineScene = viewModel::refineActiveScene,
                            onGoToCrew = { viewModel.selectTab(StudioTab.CREW) },
                        )

                        StudioTab.SPECS -> SpecsScreen(
                            project = activeProject,
                            messages = activeMessages,
                            isPipelineRunning = pipelineState.running,
                            onApplyQaTip = { tip ->
                                viewModel.refineActiveScene(tip)
                                viewModel.selectTab(StudioTab.VIEWPORT)
                            },
                            onCopiedToast = { /* clipboard updated */ },
                        )
                    }
                }
            }
        }
    }
}
