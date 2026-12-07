package com.studyschedule.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XuexitongScreen(
    viewModel: ScheduleViewModel,
    onOpenLogin: () -> Unit,
    onOpenConfirm: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.xuexitongState.collectAsState()
    val loggedIn by viewModel.xuexitongLoggedIn.collectAsState()

    LaunchedEffect(state) {
        val current = state
        if (current is XuexitongState.Done && current.count > 0) onOpenConfirm()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("学习通") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "账号状态",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (loggedIn) "已登录学习通" else "未登录",
                        color = if (loggedIn) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    Text(
                        text = "支持扫码或账号密码登录，登录态仅保存在本机；同步只读，不会修改学习通数据。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenLogin, modifier = Modifier.fillMaxWidth()) {
                        Text(if (loggedIn) "重新登录" else "登录学习通（扫码或账号密码）")
                    }
                }
            }

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "同步作业 / 考试",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    when (val current = state) {
                        is XuexitongState.Syncing -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(current.progress, style = MaterialTheme.typography.bodySmall)
                        }

                        is XuexitongState.Error -> Text(
                            text = current.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )

                        is XuexitongState.Done -> Text(
                            text = "同步完成，共 ${current.count} 条任务",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )

                        XuexitongState.NeedsLogin -> Text(
                            text = "请先完成扫码登录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        XuexitongState.Idle -> Text(
                            text = "将读取课程作业与考试，生成日程草稿供你确认",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { viewModel.syncXuexitong() },
                        enabled = loggedIn && state !is XuexitongState.Syncing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("立即同步")
                    }
                    if (state is XuexitongState.Done) {
                        Button(onClick = onOpenConfirm, modifier = Modifier.fillMaxWidth()) {
                            Text("去确认日程")
                        }
                    }
                }
            }

            Text(
                text = "说明：\n" +
                    "- 只读取课程列表、作业与考试列表页，不提交任何内容\n" +
                    "- 请求间隔 1.2 秒，最多同步 8 门课程\n" +
                    "- 登录失效时会提示重新扫码",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
