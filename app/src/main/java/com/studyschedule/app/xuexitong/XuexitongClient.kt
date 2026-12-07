package com.studyschedule.app.xuexitong

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class XuexitongCourse(
    val courseId: String,
    val classId: String,
    val cpi: String,
    val name: String
)

data class ExamWindow(
    val title: String,
    val start: String?,
    val end: String?
)

/**
 * 学习通网页端只读客户端：仅 GET，不提交任何内容。
 * 登录态来自 WebView 扫码/账密登录后捕获的 Cookie。
 */
class XuexitongClient(private val cookie: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    private val remainingRe = Regex(
        "剩余\\s*(?:(\\d+)\\s*天)?\\s*(?:(\\d+)\\s*小时)?\\s*(?:(\\d+)\\s*分钟)?"
    )

    /** “作答时间: 11-25 14:05 至 12-19 23:59” */
    private val workTimeRe = Regex(
        "作答时间[:：]\\s*(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})\\s*至\\s*" +
            "(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})"
    )

    /** “2026年12月13日00时00分” */
    private val cnDateRe = Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日\\s*(\\d{1,2})时(\\d{1,2})分")

    fun hasLoginCookie(): Boolean =
        cookie.contains("_uid=") || cookie.contains("UID=")

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Cookie", cookie)
            .header("User-Agent", userAgent)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }

    private fun isLoginPage(html: String): Boolean =
        html.contains("用户登录") || html.contains("loginByPhoneAndPwd")

    /** 课程列表（“我学的课”） */
    suspend fun fetchCourses(): List<XuexitongCourse> = withContext(Dispatchers.IO) {
        val html = get(
            "https://mooc1-1.chaoxing.com/mooc-ans/visit/courselistdata" +
                "?courseType=1&courseFolderId=0&baseEducation=0"
        )
        if (isLoginPage(html)) throw IOException("学习通登录已失效，请重新扫码登录")

        val doc = Jsoup.parse(html)
        val courses = doc.select("li.course").mapNotNull { item ->
            val courseId = item.attr("courseId").ifBlank { item.attr("courseid") }
            val classId = item.attr("clazzId").ifBlank { item.attr("clazzid") }
            if (courseId.isBlank() || classId.isBlank()) return@mapNotNull null
            val nameSpan = item.selectFirst("span.course-name")
            val name = nameSpan?.attr("title")?.takeIf { it.isNotBlank() }
                ?: nameSpan?.text()?.trim().orEmpty()
            XuexitongCourse(
                courseId = courseId,
                classId = classId,
                cpi = item.attr("personId").ifBlank { item.attr("personid") },
                name = name.ifBlank { "课程$courseId" }
            )
        }.toMutableList()

        if (courses.isEmpty()) {
            doc.select("a[href*=stucoursemiddle]").forEach { link ->
                val params = parseQuery(link.attr("href"))
                val courseId = params["courseid"] ?: return@forEach
                val classId = params["clazzid"] ?: return@forEach
                courses.add(
                    XuexitongCourse(
                        courseId = courseId,
                        classId = classId,
                        cpi = params["cpi"].orEmpty(),
                        name = link.text().trim().ifBlank { "课程$courseId" }
                    )
                )
            }
        }

        courses.distinctBy { it.courseId to it.classId }.take(12)
    }

    /** 全部考试的考试时间窗（开始 / 截止） */
    suspend fun fetchExamWindows(): Map<String, ExamWindow> = withContext(Dispatchers.IO) {
        val html = runCatching {
            get("https://mooc1.chaoxing.com/exam-ans/exam/test/examcode")
        }.getOrDefault("")
        if (html.isBlank()) return@withContext emptyMap()

        val doc = Jsoup.parse(html)
        val map = mutableMapOf<String, ExamWindow>()
        doc.select("td[aria-label^=考试名称]").forEach { nameTd ->
            val title = nameTd.attr("aria-label").substringAfter(":").trim()
            if (title.isBlank()) return@forEach
            val row = nameTd.parent() ?: return@forEach
            val timeTd = row.selectFirst("td[aria-label^=考试时间]") ?: return@forEach
            val label = timeTd.attr("aria-label").substringAfter(":")
            val parts = label.split("至")
            map[normalizeTitle(title)] = ExamWindow(
                title = title,
                start = normalizeCnDate(parts.getOrNull(0).orEmpty()),
                end = normalizeCnDate(parts.getOrNull(1).orEmpty())
            )
        }
        map
    }

    /** 拉取某门课的作业 + 考试信息（只读，请求间隔 1.2s）；debugDir 非空时保存原始 HTML */
    suspend fun fetchTasksText(
        course: XuexitongCourse,
        examWindows: Map<String, ExamWindow> = emptyMap(),
        debugDir: java.io.File? = null
    ): String = withContext(Dispatchers.IO) {
        val courseHtml = get(
            "https://mooc1-1.chaoxing.com/mooc-ans/visit/stucoursemiddle" +
                "?courseid=${course.courseId}&clazzid=${course.classId}" +
                "&cpi=${course.cpi}&vc=1&ismooc2=1&v=2"
        )
        if (isLoginPage(courseHtml)) throw IOException("学习通登录已失效，请重新扫码登录")
        val doc = Jsoup.parse(courseHtml)
        val workEnc = doc.selectFirst("input#workEnc")?.attr("value").orEmpty()
        val examEnc = doc.selectFirst("input#examEnc")?.attr("value").orEmpty()

        delay(1200)
        val workHtml = if (workEnc.isNotBlank()) {
            runCatching {
                get(
                    "https://mooc1.chaoxing.com/mooc2/work/list" +
                        "?courseId=${course.courseId}&classId=${course.classId}" +
                        "&cpi=${course.cpi}&enc=$workEnc&ut=s"
                )
            }.getOrDefault("")
        } else ""

        delay(1200)
        val examHtml = if (examEnc.isNotBlank()) {
            runCatching {
                get(
                    "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list" +
                        "?courseid=${course.courseId}&clazzid=${course.classId}" +
                        "&cpi=${course.cpi}&enc=$examEnc&ut=s"
                )
            }.getOrDefault("")
        } else ""

        val workText = Jsoup.parse(workHtml).text()
        val examText = Jsoup.parse(examHtml).text()
        val workEntries = collectWorkEntries(workHtml)
        val examEntries = collectExamEntries(examHtml, examWindows)

        if (debugDir != null) {
            runCatching {
                java.io.File(debugDir, "raw_${course.courseId}_work.html").writeText(workHtml)
                java.io.File(debugDir, "raw_${course.courseId}_exam.html").writeText(examHtml)
            }
        }

        buildString {
            appendLine("课程：${course.name}")
            if (workEntries.isNotBlank()) {
                appendLine("【作业时间（解析）】")
                appendLine(workEntries)
            }
            if (examEntries.isNotBlank()) {
                appendLine("【考试时间（解析）】")
                appendLine(examEntries)
            }
        }
    }

    /** 作业条目：进入详情页读取“作答时间”窗口（开始 → 截止） */
    private suspend fun collectWorkEntries(workHtml: String): String {
        if (workHtml.isBlank()) return ""
        val doc = Jsoup.parse(workHtml)
        val builder = StringBuilder()
        var fetched = 0
        doc.select("li[onclick^=goTask]").forEach { item ->
            if (fetched >= 6) return@forEach
            val title = item.selectFirst("p.overHidden2")?.text()?.trim().orEmpty()
            if (title.isBlank()) return@forEach
            val status = item.selectFirst("p.status")?.text()?.trim().orEmpty()
            val pending = status.isBlank() ||
                status.contains("未交") || status.contains("待做") || status.contains("未完成")
            if (!pending) return@forEach
            val dataUrl = item.attr("data")
            if (dataUrl.isBlank()) return@forEach
            val detail = runCatching { get(dataUrl) }.getOrDefault("")
            fetched++
            delay(1200)
            val times = parseWorkWindow(detail)
            builder.append("作业：").append(title)
            if (status.isNotBlank()) builder.append(" 状态：").append(status)
            if (times != null) {
                builder.append(" 开始时间：").append(times.first)
                builder.append(" 截止时间：").append(times.second)
            }
            builder.append('\n')
        }
        return builder.toString().trim()
    }

    private fun parseWorkWindow(detailHtml: String): Pair<String, String>? {
        if (detailHtml.isBlank()) return null
        val text = Jsoup.parse(detailHtml).text()
        val match = workTimeRe.find(text) ?: return null
        val g = match.groupValues
        val start = buildFullDate(g[1], g[2], g[3], g[4]) ?: return null
        val end = buildFullDate(g[5], g[6], g[7], g[8]) ?: return null
        return start to end
    }

    private fun buildFullDate(month: String, day: String, hour: String, minute: String): String? {
        return runCatching {
            val today = LocalDate.now()
            var date = LocalDate.of(today.year, month.toInt(), day.toInt())
            if (date.isBefore(today.minusDays(180))) date = date.plusYears(1)
            String.format("%04d-%02d-%02d %02d:%02d", date.year, date.monthValue, date.dayOfMonth,
                hour.toInt(), minute.toInt())
        }.getOrNull()
    }

    /** 考试条目：列表里的名称/状态 + 全局考试时间窗 */
    private fun collectExamEntries(
        examHtml: String,
        windows: Map<String, ExamWindow>
    ): String {
        if (examHtml.isBlank()) return ""
        val doc = Jsoup.parse(examHtml)
        val builder = StringBuilder()
        doc.select("[onclick^=goTest]").forEach { element ->
            val title = element.selectFirst("p.overHidden2")?.text()?.trim().orEmpty()
            if (title.isBlank()) return@forEach
            val status = element.selectFirst("p.status")?.text()?.trim().orEmpty()
            val window = windows[normalizeTitle(title)]
                ?: windows.entries.firstOrNull { entry ->
                    normalizeTitle(entry.key).contains(normalizeTitle(title)) ||
                        normalizeTitle(title).contains(normalizeTitle(entry.key))
                }?.value
            builder.append("考试：").append(title)
            if (status.isNotBlank()) builder.append(" 状态：").append(status)
            if (window?.start != null) builder.append(" 开始时间：").append(window.start)
            if (window?.end != null) builder.append(" 截止时间：").append(window.end)
            builder.append('\n')
        }
        return builder.toString().trim()
    }

    private fun normalizeTitle(raw: String): String =
        raw.replace(Regex("[\\s“”\"'《》]"), "")

    private fun normalizeCnDate(raw: String): String? {
        val match = cnDateRe.find(raw) ?: return null
        val g = match.groupValues
        return String.format(
            "%04d-%02d-%02d %02d:%02d",
            g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt()
        )
    }

    /** 把“剩余 3 天 4 小时”转换为绝对截止时间 */
    private fun resolveDeadlines(text: String): String {
        val now = LocalDateTime.now()
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        return remainingRe.replace(text) { match ->
            val days = match.groupValues[1].toLongOrNull() ?: 0L
            val hours = match.groupValues[2].toLongOrNull() ?: 0L
            val minutes = match.groupValues[3].toLongOrNull() ?: 0L
            if (days == 0L && hours == 0L && minutes == 0L) {
                match.value
            } else {
                val deadline = now.plusDays(days).plusHours(hours).plusMinutes(minutes)
                "截止时间：${deadline.format(formatter)}"
            }
        }
    }

    private fun parseQuery(url: String): Map<String, String> {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) null else part.substring(0, index) to part.substring(index + 1)
        }.toMap()
    }
}
