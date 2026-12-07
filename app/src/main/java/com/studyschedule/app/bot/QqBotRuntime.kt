package com.studyschedule.app.bot

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 机器人运行状态，供设置页实时展示 */
object QqBotRuntime {
    private val _status = MutableStateFlow("未启动")
    val status: StateFlow<String> = _status

    /** 当前 access_token，供回复消息接口使用 */
    @Volatile
    var accessToken: String = ""

    /** 最近一次私聊用户 openid，用于空闲关闭时通知 */
    @Volatile
    var lastUserOpenId: String = ""

    fun setStatus(value: String) {
        _status.value = value
    }
}
