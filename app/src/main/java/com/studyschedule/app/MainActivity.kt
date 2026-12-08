package com.studyschedule.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.studyschedule.app.bot.QqBotService
import com.studyschedule.app.notify.QqNotificationListener
import com.studyschedule.app.ui.ConfirmScreen
import com.studyschedule.app.ui.GuideScreen
import com.studyschedule.app.ui.HomeScreen
import com.studyschedule.app.ui.ScheduleViewModel
import com.studyschedule.app.ui.SettingsScreen
import com.studyschedule.app.ui.XuexitongLoginScreen
import com.studyschedule.app.ui.XuexitongScreen
import com.studyschedule.app.ui.theme.StudyScheduleTheme

class MainActivity : ComponentActivity() {

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 结果不影响主流程，授权失败仅无法推送提醒 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (AppGraph.settings.botEnabled && AppGraph.settings.botAutoStart) {
            runCatching {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, QqBotService::class.java)
                )
            }
        }
        setContent {
            val mode by AppGraph.themeMode.collectAsState()
            val darkTheme = when (mode) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            StudyScheduleTheme(darkTheme = darkTheme) {
                AppRoot()
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val navController = rememberNavController()
    // 在 Activity 作用域创建，保证三个页面共享同一个 ViewModel
    val scheduleViewModel: ScheduleViewModel = viewModel()

    // 通知监听在授予权限 / 打开自启动后不会自动重连，这里主动请求系统重新绑定一次
    val appContext = LocalContext.current
    LaunchedEffect(Unit) {
        QqNotificationListener.requestRebind(appContext)
    }

    NavHost(
        navController = navController,
        startDestination = if (AppGraph.settings.onboardingDone) "home" else "guide_first"
    ) {
        composable("guide_first") {
            GuideScreen(
                onDone = {
                    AppGraph.settings.onboardingDone = true
                    navController.navigate("home") {
                        popUpTo("guide_first") { inclusive = true }
                    }
                },
                onOpenSettings = {
                    AppGraph.settings.onboardingDone = true
                    navController.navigate("settings") {
                        popUpTo("guide_first") { inclusive = true }
                    }
                },
                onBack = {
                    AppGraph.settings.onboardingDone = true
                    navController.navigate("home") {
                        popUpTo("guide_first") { inclusive = true }
                    }
                }
            )
        }
        composable("guide") {
            // 从设置页进来的指引：本来就站在设置里，「去设置」没有意义，隐藏掉；
            // 「开始使用」要真的回到首页，而不是简单返回上一级。
            GuideScreen(
                onDone = {
                    navController.navigate("home") {
                        popUpTo("settings") { inclusive = true }
                    }
                },
                onOpenSettings = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
                showSettingsButton = false
            )
        }
        composable("home") {
            HomeScreen(
                viewModel = scheduleViewModel,
                onOpenConfirm = { navController.navigate("confirm") },
                onOpenSettings = { navController.navigate("settings") },
                onOpenXuexitong = { navController.navigate("xuexitong") }
            )
        }
        composable("confirm") {
            ConfirmScreen(
                viewModel = scheduleViewModel,
                onDone = { navController.popBackStack() }
            )
        }
        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenGuide = { navController.navigate("guide") }
            )
        }
        composable("xuexitong") {
            XuexitongScreen(
                viewModel = scheduleViewModel,
                onOpenLogin = { navController.navigate("xuexitong_login") },
                onOpenConfirm = { navController.navigate("confirm") },
                onBack = { navController.popBackStack() }
            )
        }
        composable("xuexitong_login") {
            XuexitongLoginScreen(
                viewModel = scheduleViewModel,
                onDone = { navController.popBackStack() }
            )
        }
    }
}
