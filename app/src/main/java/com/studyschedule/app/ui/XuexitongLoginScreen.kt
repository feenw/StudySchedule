package com.studyschedule.app.ui

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XuexitongLoginScreen(viewModel: ScheduleViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loginDetected by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    fun currentCookie(): String {
        val manager = CookieManager.getInstance()
        return listOf(
            manager.getCookie("https://i.chaoxing.com").orEmpty(),
            manager.getCookie("https://mooc1-1.chaoxing.com").orEmpty()
        ).filter { it.isNotBlank() }.joinToString("; ")
    }

    fun isLoggedIn(cookie: String): Boolean =
        cookie.contains("_uid=") || cookie.contains("UID=")

    fun captureAndFinish() {
        val merged = currentCookie()
        if (isLoggedIn(merged)) {
            viewModel.saveXuexitongCookie(merged)
            onDone()
        } else {
            Toast.makeText(
                context,
                "未检测到登录状态，请先完成扫码或账号密码登录",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    BackHandler {
        val view = webView
        if (view?.canGoBack() == true) view.goBack() else onDone()
    }

    DisposableEffect(Unit) {
        onDispose { webView?.destroy() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("登录学习通") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                },
                actions = {
                    TextButton(onClick = { captureAndFinish() }) {
                        Text("完成")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (loginDetected) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        text = "已登录，登录态已自动保存，返回后点「立即同步」",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    )
                }
            }
            AndroidView(
                modifier = Modifier.weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val cookies = CookieManager.getInstance()
                                    .getCookie(url.orEmpty()).orEmpty()
                                if (!saved && isLoggedIn(cookies)) {
                                    val merged = currentCookie()
                                    if (isLoggedIn(merged)) {
                                        viewModel.saveXuexitongCookie(merged)
                                        saved = true
                                        loginDetected = true
                                    }
                                }
                            }
                        }
                        loadUrl("https://i.chaoxing.com")
                    }.also { webView = it }
                }
            )
        }
    }
}
