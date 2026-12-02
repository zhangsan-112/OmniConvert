package com.omniconvert.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.omniconvert.app.presentation.screens.HistoryScreen
import com.omniconvert.app.presentation.screens.HomeScreen
import com.omniconvert.app.presentation.screens.SettingsScreen
import com.omniconvert.app.presentation.screens.WorkspaceScreen
import com.omniconvert.app.presentation.state.OmniConvertViewModel
import com.omniconvert.app.presentation.theme.OmniConvertTheme

private object Routes {
    const val HOME = "home"
    const val WORKSPACE = "workspace"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as OmniConvertApplication).container

        setContent {
            val viewModel: OmniConvertViewModel = viewModel(
                factory = OmniConvertViewModel.Factory(appContainer)
            )
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

            OmniConvertTheme(themeMode = themeMode) {
                OmniConvertAppRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun OmniConvertAppRoot(viewModel: OmniConvertViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val workspace by viewModel.workspace.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val fontDiagnostics by viewModel.fontDiagnostics.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    val showBottomBar = currentRoute in setOf(Routes.HOME, Routes.HISTORY, Routes.SETTINGS)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentRoute == Routes.HOME,
                        onClick = {
                            navController.navigate(Routes.HOME) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Rounded.Home, contentDescription = "转换台") },
                        label = { Text("转换台") }
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.HISTORY,
                        onClick = {
                            navController.navigate(Routes.HISTORY) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Rounded.History, contentDescription = "历史") },
                        label = { Text("历史") }
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = {
                            navController.navigate(Routes.SETTINGS) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = "设置") },
                        label = { Text("设置") }
                    )
                }
            }
        }
    ) { outerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .consumeWindowInsets(outerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        recentHistory = history,
                        fontDiagnostics = fontDiagnostics,
                        onSelectTool = { type ->
                            viewModel.selectConversionType(type)
                            navController.navigate(Routes.WORKSPACE)
                        },
                        onOpenHistory = {
                            navController.navigate(Routes.HISTORY)
                        },
                        onOpenSettings = {
                            navController.navigate(Routes.SETTINGS)
                        }
                    )
                }

                composable(Routes.WORKSPACE) {
                    WorkspaceScreen(
                        state = workspace,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.HISTORY) {
                    HistoryScreen(
                        history = history,
                        onOpenItem = { item ->
                            viewModel.openFile(
                                context = context,
                                uriString = item.outputUriString,
                                extension = item.conversionType.outputExtension
                            )
                        },
                        onRenameItem = { item, newName ->
                            viewModel.renameHistoryItem(context, item, newName)
                        },
                        onShareItem = { item ->
                            viewModel.shareFile(
                                context = context,
                                uriString = item.outputUriString,
                                extension = item.conversionType.outputExtension,
                                title = item.outputFileName
                            )
                        },
                        onDeleteItem = viewModel::removeHistoryItem,
                        onClearAll = viewModel::clearHistory
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        themeMode = themeMode,
                        fontDiagnostics = fontDiagnostics,
                        onChangeTheme = viewModel::setThemeMode,
                        onRefreshFonts = viewModel::refreshFontDiagnostics
                    )
                }
            }
        }
    }
}
