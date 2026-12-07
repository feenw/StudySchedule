package com.studyschedule.app.textimport

import android.content.ClipboardManager
import android.content.Context

/**
 * 读取剪贴板中的文本。
 *
 * 注意：Android 10+ 要求在应用处于前台且有焦点时读取剪贴板，
 * 因此本方法只在用户点击按钮（本应用窗口已聚焦）时调用，不做后台轮询。
 */
class ClipboardSource(private val context: Context) {

    fun read(): String? {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        val text = clip.getItemAt(0).coerceToText(context)?.toString()?.trim()
        if (text.isNullOrEmpty() || text.length < 8) return null
        return text
    }
}
