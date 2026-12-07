package com.studyschedule.app.plugin

import android.content.Context

/**
 * 导入插件：每一种“日程来源”实现一个插件。
 * 新增来源时只需实现本接口并注册到 [ImportPlugins.all]。
 */
interface ImportPlugin {
    val id: String
    val name: String
    val description: String

    fun isEnabled(context: Context): Boolean

    /** 供设置页展示的状态文案 */
    fun statusText(context: Context): String
}
