package com.studyschedule.app.plugin

import android.content.Context
import com.studyschedule.app.AppGraph
import com.studyschedule.app.bot.QqBotRuntime

/** 剪贴板导入：复制 QQ 合并转发后打开 App 自动解析 */
object ClipboardImportPlugin : ImportPlugin {
    override val id = "clipboard"
    override val name = "剪贴板导入"
    override val description = "复制合并转发后打开 App 自动解析"

    override fun isEnabled(context: Context) = AppGraph.settings.autoImportClipboard
    override fun statusText(context: Context) =
        if (isEnabled(context)) "已启用" else "已关闭"
}

/** 通知监听：抓取 QQ 通知里的关键消息 */
object NotificationImportPlugin : ImportPlugin {
    override val id = "notification"
    override val name = "QQ 通知监听"
    override val description = "抓取 @全体/@我 等产生通知的消息"

    override fun isEnabled(context: Context) = AppGraph.settings.qqNotifyCapture
    override fun statusText(context: Context) =
        if (isEnabled(context)) "已启用" else "已关闭"
}

/** App 内置 QQ 官方机器人客户端 */
object QqBotImportPlugin : ImportPlugin {
    override val id = "qqbot"
    override val name = "QQ 机器人（App 内直连）"
    override val description = "私聊机器人即可导入，图片本地 OCR，不依赖电脑"

    override fun isEnabled(context: Context) = AppGraph.settings.botEnabled
    override fun statusText(context: Context) = QqBotRuntime.status.value
}

/** 电脑端 OCR 服务拉取（可选，需要电脑常开） */
object OcrServerImportPlugin : ImportPlugin {
    override val id = "ocr_server"
    override val name = "电脑 OCR 服务"
    override val description = "定时从电脑端拉取机器人消息（可选）"

    override fun isEnabled(context: Context) =
        AppGraph.settings.ocrPullEnabled && AppGraph.settings.ocrServerConfigured

    override fun statusText(context: Context) =
        if (isEnabled(context)) AppGraph.settings.ocrServerUrl else "未配置"
}

/** 内置插件注册表：新增来源时在这里加一行 */
object ImportPlugins {
    val all: List<ImportPlugin> = listOf(
        ClipboardImportPlugin,
        NotificationImportPlugin,
        QqBotImportPlugin,
        OcrServerImportPlugin
    )
}
