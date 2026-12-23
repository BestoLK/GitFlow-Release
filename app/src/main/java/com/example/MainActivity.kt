package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowTheme
import com.example.data.update.UpdateNotificationHelper
import com.example.data.update.UpdateScheduler
import com.example.domain.models.ThemeMode
import com.example.feature.ai.AIAssistantScreen
import com.example.feature.ai.AIAssistantViewModel
import com.example.feature.changes.ChangesScreen
import com.example.feature.changes.ChangesViewModel
import com.example.feature.home.HomeScreen
import com.example.feature.home.HomeViewModel
import com.example.feature.repositories.RepositoriesScreen
import com.example.feature.repositories.RepositoriesViewModel
import com.example.feature.repositories.RepositoryWorkspaceScreen
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel
import com.example.feature.update.UpdatePromptDialog
import com.example.feature.update.UpdateScreen
import com.example.feature.update.UpdateViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute

@Serializable data object RepositoriesRoute

@Serializable data class WorkspaceRoute(val repoId: String, val initialTab: Int = 0)

@Serializable data object ChangesRoute

@Serializable data object AIAssistantRoute

@Serializable data object SettingsRoute

@Serializable data object UpdateRoute

private data class TopLevelDestination(
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val route: Any,
  val testTag: String,
)

class MainActivity : ComponentActivity() {

  private var openUpdatesRequest by mutableStateOf(false)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val container = AppContainer.getInstance(applicationContext)
    openUpdatesRequest =
      intent?.getBooleanExtra(UpdateNotificationHelper.EXTRA_OPEN_UPDATES, false) == true
    UpdateNotificationHelper.ensureChannel(applicationContext)
    lifecycleScope.launch {
      val settings = container.settingsRepository.getSettings()
      UpdateScheduler.schedule(
        applicationContext,
        settings.autoUpdateCheckEnabled,
        settings.updateCheckIntervalHours,
      )
      if (settings.autoUpdateCheckEnabled) {
        UpdateScheduler.enqueueImmediateCheckIfDue(
          applicationContext,
          settings.lastUpdateCheckAt,
          settings.updateCheckIntervalHours,
        )
      }
    }
    setContent {
      GitFlowApp(
        container = container,
        openUpdatesRequest = openUpdatesRequest,
        onOpenUpdatesHandled = { openUpdatesRequest = false },
      )
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (intent.getBooleanExtra(UpdateNotificationHelper.EXTRA_OPEN_UPDATES, false)) {
      openUpdatesRequest = true
    }
  }
}

@Composable
fun GitFlowApp(
  container: AppContainer,
  openUpdatesRequest: Boolean = false,
  onOpenUpdatesHandled: () -> Unit = {},
) {
  val factory = remember(container) { GitFlowViewModelFactory(container) }
  val settingsVm: SettingsViewModel = viewModel(factory = factory)
  val settingsState by settingsVm.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
  LaunchedEffect(Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  val useDarkTheme =
    when (settingsState.settings.themeMode) {
      ThemeMode.DARK -> true
      ThemeMode.LIGHT -> false
      ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

  GitFlowTheme(darkTheme = useDarkTheme) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val homeVm: HomeViewModel = viewModel(factory = factory)
    val reposVm: RepositoriesViewModel = viewModel(factory = factory)
    val changesVm: ChangesViewModel = viewModel(factory = factory)
    val aiVm: AIAssistantViewModel = viewModel(factory = factory)
    val updateVm: UpdateViewModel = viewModel(factory = factory)
    val updateState by updateVm.uiState.collectAsStateWithLifecycle()

    // Automatic update check whenever the app is opened / returns to the foreground.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, updateVm) {
      val observer =
        LifecycleEventObserver { _, event ->
          if (event == Lifecycle.Event.ON_START) updateVm.onAppOpened()
        }
      lifecycleOwner.lifecycle.addObserver(observer)
      onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(openUpdatesRequest) {
      if (openUpdatesRequest) {
        navController.navigate(UpdateRoute) { launchSingleTop = true }
        onOpenUpdatesHandled()
      }
    }

    LaunchedEffect(backStackEntry?.id) {
      homeVm.dismissError()
      reposVm.dismissMessages()
      changesVm.dismissMessages()
      aiVm.dismissError()
      settingsVm.dismissMessages()
    }

    var quickCreateRepo by remember { mutableStateOf(false) }
    var quickCloneRepo by remember { mutableStateOf(false) }

    val destinations = remember {
      listOf(
        TopLevelDestination("Home", Icons.Filled.Home, Icons.Outlined.Home, HomeRoute, "nav_home"),
        TopLevelDestination(
          "Repos",
          Icons.Filled.FolderCopy,
          Icons.Outlined.FolderCopy,
          RepositoriesRoute,
          "nav_repos",
        ),
        TopLevelDestination(
          "Changes",
          Icons.Filled.CompareArrows,
          Icons.Outlined.CompareArrows,
          ChangesRoute,
          "nav_changes",
        ),
        TopLevelDestination(
          "AI",
          Icons.Filled.AutoAwesome,
          Icons.Outlined.AutoAwesome,
          AIAssistantRoute,
          "nav_ai",
        ),
        TopLevelDestination(
          "Settings",
          Icons.Filled.Settings,
          Icons.Outlined.Settings,
          SettingsRoute,
          "nav_settings",
        ),
      )
    }

    fun navigateTopLevel(route: Any) {
      navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
      }
    }

    val isWorkspace =
      currentDest?.hasRoute(WorkspaceRoute::class) == true ||
        currentDest?.hasRoute(UpdateRoute::class) == true
    val isUpdateRoute = currentDest?.hasRoute(UpdateRoute::class) == true

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useNavRail = maxWidth >= 600.dp

      Scaffold(
        containerColor = GitFlowPalette.colors.canvas,
        contentWindowInsets = WindowInsets.statusBars,
        bottomBar = {
          if (!useNavRail && !isWorkspace) {
            NavigationBar(
              containerColor = GitFlowPalette.colors.surfaceSubtle,
              windowInsets = WindowInsets.navigationBars,
            ) {
              destinations.forEach { dest ->
                val selected =
                  when (dest.route) {
                    HomeRoute -> currentDest?.hasRoute(HomeRoute::class) == true
                    RepositoriesRoute -> currentDest?.hasRoute(RepositoriesRoute::class) == true
                    ChangesRoute -> currentDest?.hasRoute(ChangesRoute::class) == true
                    AIAssistantRoute -> currentDest?.hasRoute(AIAssistantRoute::class) == true
                    SettingsRoute -> currentDest?.hasRoute(SettingsRoute::class) == true
                    else -> false
                  }
                NavigationBarItem(
                  selected = selected,
                  onClick = { navigateTopLevel(dest.route) },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = dest.label,
                    )
                  },
                  label = { Text(dest.label) },
                  modifier = Modifier.testTag(dest.testTag),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Row(
          modifier =
            Modifier.fillMaxSize()
              .padding(innerPadding)
              .consumeWindowInsets(innerPadding)
              .let {
                if (useNavRail || isWorkspace) {
                  it.windowInsetsPadding(WindowInsets.navigationBars)
                    .consumeWindowInsets(WindowInsets.navigationBars)
                } else {
                  it
                }
              }
              .imePadding(),
        ) {
          if (useNavRail && !isWorkspace) {
            NavigationRail(containerColor = GitFlowPalette.colors.surfaceSubtle) {
              destinations.forEach { dest ->
                val selected =
                  when (dest.route) {
                    HomeRoute -> currentDest?.hasRoute(HomeRoute::class) == true
                    RepositoriesRoute -> currentDest?.hasRoute(RepositoriesRoute::class) == true
                    ChangesRoute -> currentDest?.hasRoute(ChangesRoute::class) == true
                    AIAssistantRoute -> currentDest?.hasRoute(AIAssistantRoute::class) == true
                    SettingsRoute -> currentDest?.hasRoute(SettingsRoute::class) == true
                    else -> false
                  }
                NavigationRailItem(
                  selected = selected,
                  onClick = { navigateTopLevel(dest.route) },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = dest.label,
                    )
                  },
                  label = { Text(dest.label) },
                  modifier = Modifier.testTag(dest.testTag),
                )
              }
            }
          }

          Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            NavHost(navController = navController, startDestination = HomeRoute) {
              composable<HomeRoute> {
                HomeScreen(
                  viewModel = homeVm,
                  onOpenRepository = { id -> navController.navigate(WorkspaceRoute(id)) },
                  onNavigateToRepositories = { navigateTopLevel(RepositoriesRoute) },
                  onNavigateToChanges = { navigateTopLevel(ChangesRoute) },
                  onNavigateToSettings = { navigateTopLevel(SettingsRoute) },
                  onQuickCreateRepo = {
                    quickCreateRepo = true
                    navigateTopLevel(RepositoriesRoute)
                  },
                  onQuickCloneRepo = {
                    quickCloneRepo = true
                    navigateTopLevel(RepositoriesRoute)
                  },
                )
              }

              composable<RepositoriesRoute> {
                RepositoriesScreen(
                  viewModel = reposVm,
                  initialShowCreateDialog = quickCreateRepo,
                  initialShowCloneDialog = quickCloneRepo,
                  onClearInitialDialogs = {
                    quickCreateRepo = false
                    quickCloneRepo = false
                  },
                  onOpenWorkspace = { id -> navController.navigate(WorkspaceRoute(id)) },
                )
              }

              composable<WorkspaceRoute> { entry ->
                val route = entry.toRoute<WorkspaceRoute>()
                RepositoryWorkspaceScreen(
                  repoId = route.repoId,
                  initialTab = route.initialTab,
                  viewModel = reposVm,
                  onBack = { navController.popBackStack() },
                  onOpenChanges = { navigateTopLevel(ChangesRoute) },
                )
              }

              composable<ChangesRoute> {
                ChangesScreen(
                  viewModel = changesVm,
                  onOpenSettings = { navigateTopLevel(SettingsRoute) },
                  onOpenConflicts = { repoId ->
                    navController.navigate(WorkspaceRoute(repoId, initialTab = 2))
                  },
                )
              }

              composable<AIAssistantRoute> {
                AIAssistantScreen(
                  viewModel = aiVm,
                  onOpenSettings = { navigateTopLevel(SettingsRoute) },
                )
              }

              composable<SettingsRoute> {
                SettingsScreen(
                  viewModel = settingsVm,
                  updateViewModel = updateVm,
                  onOpenUpdates = { navController.navigate(UpdateRoute) { launchSingleTop = true } },
                )
              }

              composable<UpdateRoute> {
                UpdateScreen(
                  viewModel = updateVm,
                  onBack = { navController.popBackStack() },
                )
              }
            }
          }
        }
      }
    }

    if (updateState.showUpdateDialog && !isUpdateRoute) {
      UpdatePromptDialog(
        state = updateState,
        onDownload = updateVm::downloadUpdate,
        onCancelDownload = updateVm::cancelDownload,
        onInstall = updateVm::installUpdate,
        onLater = updateVm::dismissUpdateDialog,
        onBetaChange = updateVm::setReceiveBetaUpdates,
      )
    }
  }
}

private class GitFlowViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T =
    when {
      modelClass.isAssignableFrom(HomeViewModel::class.java) -> HomeViewModel(container) as T
      modelClass.isAssignableFrom(RepositoriesViewModel::class.java) ->
        RepositoriesViewModel(container) as T
      modelClass.isAssignableFrom(ChangesViewModel::class.java) -> ChangesViewModel(container) as T
      modelClass.isAssignableFrom(AIAssistantViewModel::class.java) ->
        AIAssistantViewModel(container) as T
      modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
        SettingsViewModel(container) as T
      modelClass.isAssignableFrom(UpdateViewModel::class.java) -> UpdateViewModel(container) as T
      else -> error("Unknown ViewModel class: ${modelClass.name}")
    }
}
