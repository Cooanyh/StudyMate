package xin.coren.studymate

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.CancellationException
import xin.coren.studymate.core.GithubReleaseInfo
import xin.coren.studymate.core.GithubReleaseUpdater
import xin.coren.studymate.core.HiddenCourseManager
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.auth.StudySessionStore
import xin.coren.studymate.data.study.StudyTaskHelper
import xin.coren.studymate.ui.components.StartupUpdateDialog
import xin.coren.studymate.ui.feature.auth.LoginDestination
import xin.coren.studymate.ui.feature.auth.LoginScreen
import xin.coren.studymate.ui.feature.quiz.RandomQuizDestination
import xin.coren.studymate.ui.feature.quiz.RandomQuizWebViewScreen
import xin.coren.studymate.ui.feature.settings.SettingGraphDestination
import xin.coren.studymate.ui.feature.settings.SettingHomeDestination
import xin.coren.studymate.ui.feature.settings.SettingScreen
import xin.coren.studymate.ui.feature.study.StudyGraphDestination
import xin.coren.studymate.ui.feature.study.StudyHomeDestination
import xin.coren.studymate.ui.feature.study.StudyScreen
import xin.coren.studymate.ui.feature.study.StudyTaskListDestination
import xin.coren.studymate.ui.feature.study.StudyTaskListScreen
import xin.coren.studymate.ui.feature.study.StudyWebViewDestination
import xin.coren.studymate.ui.feature.study.StudyWebViewScreen
import xin.coren.studymate.ui.theme.AppThemeManager
import xin.coren.studymate.ui.theme.LocalIosColors
import xin.coren.studymate.ui.theme.StudyMateTheme
import xin.coren.studymate.widget.StudyMateWidgetProvider

class MainActivity : ComponentActivity() {
    private var widgetActionState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppThemeManager.init(applicationContext)
        HiddenCourseManager.init(applicationContext)
        StudySessionStore.load(applicationContext)
        StudyHttpClient.loadFromStore(applicationContext)
        widgetActionState.value = intent?.getStringExtra(StudyMateWidgetProvider.EXTRA_WIDGET_ACTION)
        enableEdgeToEdge()

        setContent {
            StudyMateTheme {
                val snackbarHostState = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides snackbarHostState) {
                    StudyMateApp(
                        widgetAction = widgetActionState.value,
                        onConsumeWidgetAction = { widgetActionState.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        widgetActionState.value = intent.getStringExtra(StudyMateWidgetProvider.EXTRA_WIDGET_ACTION)
    }
}

@Composable
private fun StudyMateApp(
    widgetAction: String?,
    onConsumeWidgetAction: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = LocalSnackbarHostState.current
    val iosColors = LocalIosColors.current

    var availableUpdate by remember { mutableStateOf<GithubReleaseInfo?>(null) }

    LaunchedEffect(Unit) {
        runCatching {
            GithubReleaseUpdater.checkLatestRelease()
        }.onSuccess { release ->
            if (release != null) {
                availableUpdate = release
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    availableUpdate?.let { release ->
        StartupUpdateDialog(
            release = release,
            onDismissRequest = { availableUpdate = null }
        )
    }

    val startDestination: Any = if (StudyHttpClient.instance != null) {
        StudyGraphDestination
    } else {
        LoginDestination
    }

    LaunchedEffect(widgetAction) {
        when (widgetAction) {
            StudyMateWidgetProvider.ACTION_OPEN_RANDOM_QUIZ -> {
                navController.navigate(RandomQuizDestination) {
                    launchSingleTop = true
                }
                onConsumeWidgetAction()
            }
            StudyMateWidgetProvider.ACTION_OPEN_STUDY -> {
                if (StudyHttpClient.instance != null) {
                    navController.navigate(StudyGraphDestination) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
                onConsumeWidgetAction()
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isBottomBarVisible = currentDestination?.let { dest ->
        dest.hasRoute<StudyHomeDestination>() || dest.hasRoute<SettingHomeDestination>()
    } == true

    Scaffold(
        containerColor = iosColors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (isBottomBarVisible) {
                NavigationBar(
                    containerColor = iosColors.tabBar,
                    tonalElevation = 0.dp
                ) {
                    val isStudySelected = currentDestination?.hierarchy?.any {
                        it.hasRoute<StudyGraphDestination>()
                    } == true
                    val isSettingSelected = currentDestination?.hierarchy?.any {
                        it.hasRoute<SettingGraphDestination>()
                    } == true

                    NavigationBarItem(
                        selected = isStudySelected,
                        onClick = {
                            navController.navigate(StudyGraphDestination) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_graduation_cap),
                                contentDescription = "学习",
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = { Text("学习", fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = iosColors.primary,
                            selectedTextColor = iosColors.primary,
                            unselectedIconColor = iosColors.secondaryLabel,
                            unselectedTextColor = iosColors.secondaryLabel,
                            indicatorColor = Color.Transparent
                        )
                    )

                    NavigationBarItem(
                        selected = isSettingSelected,
                        onClick = {
                            navController.navigate(SettingGraphDestination) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_settings),
                                contentDescription = "设置",
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = { Text("设置", fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = iosColors.primary,
                            selectedTextColor = iosColors.primary,
                            unselectedIconColor = iosColors.secondaryLabel,
                            unselectedTextColor = iosColors.secondaryLabel,
                            indicatorColor = Color.Transparent
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = startDestination
            ) {
                composable<LoginDestination> {
                    LoginScreen(
                        onLoginSuccess = {
                            navController.navigate(StudyGraphDestination) {
                                popUpTo(LoginDestination) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    )
                }

                navigation<StudyGraphDestination>(startDestination = StudyHomeDestination) {
                    composable<StudyHomeDestination> {
                        StudyScreen(
                            onOpenTaskList = { taskType ->
                                navController.navigate(StudyTaskListDestination(taskType))
                            },
                            onOpenWebView = { title, url ->
                                navController.navigate(StudyWebViewDestination(title, url))
                            },
                            onOpenRandomQuiz = {
                                navController.navigate(RandomQuizDestination)
                            }
                        )
                    }
                    composable<StudyTaskListDestination> { backStackEntry ->
                        val route = backStackEntry.toRoute<StudyTaskListDestination>()
                        StudyTaskListScreen(
                            taskType = route.taskType,
                            onBack = { navController.popBackStack() },
                            onOpenWebView = { title, url ->
                                navController.navigate(StudyWebViewDestination(title, url))
                            }
                        )
                    }
                    composable<StudyWebViewDestination> { backStackEntry ->
                        val route = backStackEntry.toRoute<StudyWebViewDestination>()
                        StudyWebViewScreen(
                            title = route.title,
                            url = route.url,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }

                composable<RandomQuizDestination> {
                    RandomQuizWebViewScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                navigation<SettingGraphDestination>(startDestination = SettingHomeDestination) {
                    composable<SettingHomeDestination> {
                        SettingScreen(
                            onLogoutToLogin = {
                                StudyTaskHelper.clearMemoryCache()
                                navController.navigate(LoginDestination) {
                                    popUpTo(0) { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                            onAddOrSwitchAccount = {
                                navController.navigate(LoginDestination) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
