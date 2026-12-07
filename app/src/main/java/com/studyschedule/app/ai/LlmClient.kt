package com.studyschedule.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

@Serializable
data class ChatMessagePayload(val role: String, val content: String)

@Serializable
data class ResponseFormatPayload(val type: String = "json_object")

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessagePayload>,
    val temperature: Double = 0.0,
    @SerialName("response_format") val responseFormat: ResponseFormatPayload? = null,
    @SerialName("max_tokens") val maxTokens: Int = 2500
)

@Serializable
data class ChatCompletionResponse(
    val choices: List<Choice> = emptyList(),
    val usage: Usage? = null
) {
    @Serializable
    data class Choice(
        val message: ChatMessagePayload? = null,
        @SerialName("finish_reason") val finishReason: String? = null
    )

    @Serializable
    data class Usage(
        @SerialName("prompt_tokens") val promptTokens: Int = 0,
        @SerialName("completion_tokens") val completionTokens: Int = 0
    )
}

/**
 * OpenAI 兼容 Chat Completions 客户端。
 * 用用户自填的 Key 直连，不经过任何自建服务器。
 */
class LlmClient(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true // 确保 temperature=0、response_format=json_object 被发送
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun extractSchedules(chatText: String, today: LocalDate): ExtractionResult =
        call(chatText, systemPrompt(today))

    /**
     * B2：本地 OCR 文本 → 结构化。
     * 与 extractSchedules 的区别是 prompt 明确要求“只做结构化、不许改写/编造”，
     * 且容忍开头混入软件工具栏等噪声行。
     */
    suspend fun extractFromOcr(ocrText: String, today: LocalDate): ExtractionResult =
        call(ocrText, ocrPrompt(today))

    /**
     * B1：图片直接走多模态模型。
     * [base64Jpeg] 为不带 data: 前缀的 base64。
     */
    suspend fun extractFromImage(base64Jpeg: String, today: LocalDate): ExtractionResult =
        callVision(base64Jpeg, visionPrompt(today))

    /** 学习通课程页面文本 → 作业/考试任务 */
    suspend fun extractXuexitongTasks(pageText: String, today: LocalDate): ExtractionResult =
        call(pageText, xuexitongPrompt(today))

    private suspend fun call(userContent: String, prompt: String): ExtractionResult =
        withContext(Dispatchers.IO) {
            val requestBody = ChatCompletionRequest(
                model = model,
                messages = listOf(
                    ChatMessagePayload("system", prompt),
                    ChatMessagePayload("user", userContent)
                ),
                responseFormat = ResponseFormatPayload()
            )
            val body = json.encodeToString(ChatCompletionRequest.serializer(), requestBody)
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(baseUrl.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(body)
                .build()

            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}: ${text.take(300)}")
                }
                parseResponse(text)
            }
        }

    private suspend fun callVision(base64Jpeg: String, prompt: String): ExtractionResult =
        withContext(Dispatchers.IO) {
            // 多模态走手工构造的 JSON：content 需要是数组，text 版 payload 不支持。
            // 不传 response_format —— 部分视觉模型不支持该参数会直接 400。
            val payload = buildJsonObject {
                put("model", model)
                put("temperature", 0.0)
                put("max_tokens", 2500)
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", "system")
                        put("content", prompt)
                    }
                    addJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            addJsonObject {
                                put("type", "text")
                                put(
                                    "text",
                                    "从这张图片中提取日程。图片可能是手机拍摄的投影、黑板或截图，" +
                                        "可能带有软件工具栏、其他人头部遮挡、拍摄倾斜。" +
                                        "请只提取真正的任务信息，不要把工具栏菜单、软件名当成任务标题。"
                                )
                            }
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", "data:image/jpeg;base64,$base64Jpeg")
                                }
                            }
                        }
                    }
                }
            }
            val body = payload.toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(baseUrl.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(body)
                .build()

            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}: ${text.take(300)}")
                }
                parseResponse(text)
            }
        }

    private fun parseResponse(responseBody: String): ExtractionResult {
        val decoded = json.decodeFromString(ChatCompletionResponse.serializer(), responseBody)
        decoded.usage?.let {
            UsageTracker.record(
                promptTokens = it.promptTokens.toLong(),
                completionTokens = it.completionTokens.toLong()
            )
        }
        val content = decoded.choices.firstOrNull()?.message?.content
            ?: throw IOException("响应中没有 message 内容")

        var cleaned = content.trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
            if (cleaned.endsWith("```")) cleaned = cleaned.removeSuffix("```")
        }
        val startIndex = cleaned.indexOf('{')
        val endIndex = cleaned.lastIndexOf('}')
        if (startIndex < 0 || endIndex <= startIndex) throw IOException("响应中没有 JSON 内容")
        val jsonText = cleaned.substring(startIndex, endIndex + 1)
        return json.decodeFromString(ExtractionResult.serializer(), jsonText)
    }

    companion object {

        fun systemPrompt(today: LocalDate): String {            val weekday = "一二三四五六日"[today.dayOfWeek.value - 1]
            return """
                你是中文群聊的日程提取助手。今天是 ${today.year} 年 ${today.monthValue} 月 ${today.dayOfMonth} 日（星期$weekday）。

                任务：从用户提供的群聊记录中提取可以加入日程的事项（作业提交、会议、考试、讲座、活动、聚会、报名截止等）。

                规则：
                1. 群聊记录没有消息时间戳，只能依据文本里的时间表述推断日期；"明天/后天/周X/下周X/本月X日"等相对时间都以"今天"为基准。
                2. 【重要-避免遗漏】优先提取有时间线索的事项；若消息包含 "@全体成员" 或"全体成员"，或包含明确行动项（填写问卷/调研/扫码/报名/缴费/提交/接龙等）但没写时间，也必须提取：start 填 null、time_unspecified 设为 true、confidence 0.3~0.5。不要因为缺时间就丢弃整条消息。
                3. 【时间精度】原文只有日期（如"11月5日交报告"）没有具体时刻时：start 写成日期 "YYYY-MM-DD"，并把 time_unspecified 设为 true。
                4. 【时间段】原文给出开始和结束（如"14:00-16:00"、"11月5日到7日运动会"）时，start 和 end 都要填，end 可以跨天；只有单个时间点则 end 填 null。
                5. title 用不超过 20 字的短句概括；location 填地点，没有则 null。
                6. source_quote 填聊天中支持该日程的原句（截取关键部分，不超过 50 字）。
                7. 【分类】category 只能取以下之一：learning（学习：作业/论文/实验/上课/复习等）、exam（考试：期末考试/测验/补考/四六级/考研/竞赛等）、sports（运动：运动会/比赛/健身房等）、activity（活动：讲座/晚会/报名/志愿/会议/招聘等）、survey（小调查：调研/问卷/投票/征集/反馈/扫码填写）、lost_found（失物招领：丢失/捡到/认领）、other（其他）。
                8. 【发件人】sender 填该条消息的发言人昵称（文本行 "昵称: 内容" 中冒号前的部分），无法判断则 null。
                9. [图片]、[表情]、[文件] 等占位符本身忽略；但如果文字部分要求扫码填写或报名，仍要按第 2 条提取。
                10. 忽略纯闲聊与已经过去超过 1 天的时间。
                11. 只输出 JSON，不要输出任何解释文字或 Markdown 代码块，格式为：
                {"schedules":[{"title":"","start":"YYYY-MM-DDTHH:mm 或 YYYY-MM-DD 或 null","end":"同左或 null","location":"或 null","source_quote":"","category":"learning|exam|sports|activity|survey|lost_found|other","sender":"昵称或 null","time_unspecified":false,"confidence":0.0}]}
            """.trimIndent()
        }

        /** B2：OCR 文本 → 结构化（只整理，不改写） */
        fun ocrPrompt(today: LocalDate): String {
            val weekday = "一二三四五六日"[today.dayOfWeek.value - 1]
            return """
                你是「图片 OCR 文本 → 日程」的结构化助手。今天是 ${today.year} 年 ${today.monthValue} 月 ${today.dayOfMonth} 日（星期$weekday）。

                输入是对一张图片做 OCR 得到的逐行文本。图片可能是手机拍摄的投影、黑板、纸质通知，也可能是截图，
                因此文本开头很可能混入软件界面元素：Office/WPS/PDF 阅读器的功能区与菜单（放映、审阅、视图、插入、
                设计、切换、动画、MathType、Acrobat、段落、绘图、对齐、文字方向、字体、字号等）、纯图标、页码、窗口标题。
                这些界面噪声不是任务内容。

                任务：剔除界面噪声，只提取真正的任务/事件信息，输出 JSON。

                规则：
                1. 不要改写、润色或扩写；title 必须是原文中出现过的词句组合。
                2. 不要拿「上交时间：…」「截止时间：…」这类元信息行当标题，要取它上方的任务标题或编号条目（一、/1.）。
                3. 原文有多个并列条目（一、二、…）却共用同一个上交时间时，只输出一条，title 取最靠近上交时间的那条。
                4. 【时间段】"18:30~19:00" 这类写法：start 填 18:30、end 填 19:00，不要只填一个。location 照抄（如"教3-203"）。
                5. 原文没有日期时 start 填 null、undated 设为 true，不要编造。
                6. category 只能取 learning / exam / sports / activity / survey / lost_found / other。
                7. 只输出 JSON，不要输出解释文字或 Markdown 代码块，格式为：
                {"schedules":[{"title":"","start":"YYYY-MM-DDTHH:mm 或 null","end":"同左或 null","location":"或 null","source_quote":"","category":"learning","sender":null,"time_unspecified":false,"undated":false,"confidence":0.0}]}
            """.trimIndent()
        }

        /** B1：图片直接交给多模态模型 */
        fun visionPrompt(today: LocalDate): String {
            val weekday = "一二三四五六日"[today.dayOfWeek.value - 1]
            return """
                你是日程提取助手。今天是 ${today.year} 年 ${today.monthValue} 月 ${today.dayOfMonth} 日（星期$weekday）。

                用户会发来一张图片，通常是手机拍摄的投影幕、黑板、纸质通知，或聊天/网页截图。
                拍摄条件可能很差：倾斜、反光、有人头部遮挡、只拍到局部。

                任务：从画面中真正的任务内容里提取日程，输出 JSON。

                规则：
                1. 【最重要】只读页面正文。画面上方的软件功能区、菜单栏、工具栏（如 放映/审阅/视图/插入/设计/MathType/Acrobat/对齐/字体/字号 等）
                   以及纯图标，都不是任务内容，绝不能当标题。
                2. title 取正文里的任务标题或编号条目（一、/1.），20 字以内，不要拿「上交时间：…」当标题。
                3. 多条目共用一个上交/截止时间时，只输出一条。
                4. 时间段 "18:30~19:00"：start=18:30、end=19:00。地点照抄，如 "教3-203"。
                5. 被遮挡或看不清的内容不要猜；没有日期就 start=null 且 undated=true。
                6. category 只能取 learning / exam / sports / activity / survey / lost_found / other。
                7. 只输出 JSON，格式为：
                {"schedules":[{"title":"","start":"YYYY-MM-DDTHH:mm 或 null","end":"同左或 null","location":"或 null","source_quote":"","category":"learning","sender":null,"time_unspecified":false,"undated":false,"confidence":0.0}]}
            """.trimIndent()
        }

        fun xuexitongPrompt(today: LocalDate): String {            val weekday = "一二三四五六日"[today.dayOfWeek.value - 1]
            return """
                你是学习通任务提取助手。今天是 ${today.year} 年 ${today.monthValue} 月 ${today.dayOfMonth} 日（星期$weekday）。

                用户会提供从学习通课程页面抓取的可见文本，可能包含多门课程的作业、考试与任务列表。
                任务：提取所有需要完成/参加的事项（作业、考试、测验、任务、讨论、签到等），输出 JSON。

                规则：
                1. 【开始与截止】"开始时间"填入 start，"截止时间"填入 end，绝不能把截止时间填到 start。
                2. 只有日期没有具体时刻时，start 写 "yyyy-MM-dd"，time_unspecified 设为 true。
                3. 既没有开始时间也没有截止时间时：start 填 null、end 填 null、time_unspecified 设为 true，不要编造日期。
                4. title 用作业/考试名（不超过 20 字）；source_quote 填页面原文片段（不超过 50 字）。
                5. category：作业/测验/讨论类填 learning，期末考试/补考类填 exam。
                6. sender 填课程名（页面中"课程：XXX"）。
                7. 只提取未完成的任务：跳过标注"已完成/已交/已批阅/已结束"的条目，只保留"未交/待做/未完成/未开始/进行中"或没有状态说明的任务。
                8. 同一任务在原文与解析小节重复出现时，只输出一条，并采用带开始/截止时间的那条。
                9. 【忽略标题行】不要提取 "【作业时间（解析）】" "【考试时间（解析）】" "课程：XXX" 这类小节标题；也不要把 "作业原文/考试原文/作业列表/考试列表" 之类的标签当作任务标题。title 必须是真实的作业/考试名称。
                10. 只输出 JSON，不要输出解释文字或 Markdown 代码块，格式为：
                {"schedules":[{"title":"","start":"YYYY-MM-DDTHH:mm 或 YYYY-MM-DD 或 null","end":"同左或 null","location":null,"source_quote":"","category":"learning","sender":"课程名","time_unspecified":false,"confidence":0.0}]}
            """.trimIndent()
        }
    }
}
