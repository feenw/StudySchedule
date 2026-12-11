package com.studyschedule.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(
    onDone: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    /** 从设置页进入时已经在设置里，隐藏「去设置」避免一个点了没变化的按钮 */
    showSettingsButton: Boolean = true
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("使用指引") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Text(
                "开箱即用的功能",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            GuideItem("手动添加日程", "无需任何配置")
            GuideItem("剪贴板导入", "复制 QQ 合并转发后打开 App 自动解析（需日历权限）")

            Spacer(Modifier.height(16.dp))
            Text(
                "可选配置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            GuideItem(
                "QQ 机器人（推荐）",
                "需自建：在 QQ 开放平台创建机器人（约 3 分钟），把 AppID 与 AppSecret 填入设置并验证。" +
                    "每人独立一个机器人，互不干扰；之后私聊它并发送文字、图片或合并转发即可导入"
            )
            GuideItem(
                "机器人三步走",
                "① 启动机器人 → ② 复制号码并在 QQ 中搜索私聊 → ③ 发送文字、图片或合并转发。空闲 3 分钟会自动停止"
            )
            GuideItem("学习通", "扫码登录一次，之后自动同步作业与考试")
            GuideItem("通知使用权", "抓取 QQ 通知里的关键消息")
            GuideItem("AI Key（推荐）", "配置后可用大模型更准确地解析复杂消息；不配置则用本地规则，不消耗 Token")
            GuideItem("关闭电池优化（推荐）", "避免后台被系统冻结导致机器人掉线")

            Spacer(Modifier.height(16.dp))
            Text(
                "提示：不配置可选项目也能正常使用手动添加和剪贴板导入。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onDone, modifier = Modifier.weight(1f)) {
                    Text("开始使用")
                }
                if (showSettingsButton) {
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) {
                        Text("去设置")
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideItem(title: String, desc: String) {
    Column(modifier = Modifier.padding(top = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        Text(
            desc,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
