package com.studyschedule.app.data

import com.studyschedule.app.textimport.TraditionalChinese

/**
 * 重复日程判定。
 *
 * 原来的去重键是 `title + startTime + source` 完全相等，实际几乎不会命中：
 * 同一张图重发一次，OCR 只要有一个字不同（繁简、误识、多了个括号）就会插一条新记录。
 *
 * 判断分两层：
 *  1. **起始时间必须完全一致**（全天事件按当天 00:00 比较，天然对齐）；
 *  2. **标题核心相似**，见 [isSimilarTitle]。
 *
 * 判重不看 source：学习通同步进来的作业和 QQ 群里转发的同一条作业，
 * 对用户来说就是同一个任务，不该在首页出现两次。
 */
object ScheduleDedupe {

    private const val MIN_CONTAIN_LENGTH = 3
    private const val SIMILARITY_THRESHOLD = 0.75

    /**
     * 校园口语里高频的简称。通知原文常写成「高数考试」，而库里已有的条目可能叫「高等数学」，
     * 字面差异很大但其实是同一件事，先把简称展开再比。
     */
    private val abbreviations = mapOf(
        "高数" to "高等数学",
        "线代" to "线性代数",
        "概统" to "概率论",
        "概率论" to "概率论与数理统计",
        "大物" to "大学物理",
        "马原" to "马克思主义基本原理",
        "毛概" to "毛泽东思想概论",
        "思修" to "思想道德与法治",
        "近代史" to "中国近现代史纲要",
        "大英" to "大学英语",
        "计网" to "计算机网络",
        "数电" to "数字电子技术",
        "模电" to "模拟电子技术",
        "离散" to "离散数学"
    )

    /** 时间词：比较标题时应当剔除，否则「1月6号上午9点有高等数学的考试」和「高等数学考试」永远对不上 */
    private val timeWords = Regex(
        "\\d+|零|一|二|三|四|五|六|七|八|九|十|今天|明天|后天|大后天|本周|下周|" +
            "周[一二三四五六日天]|星期[一二三四五六日天]|礼拜[一二三四五六日天]|" +
            "上午|下午|中午|晚上|早上|凌晨|月|号|日|点|分|半|截止|时间"
    )

    /** 虚词与标点 */
    private val fillers = Regex("[的了着有啊吧呢或，。、；：！？()（）\\[\\]【】\"'‘’“”\\-—~～]+")

    suspend fun existsDuplicate(dao: ScheduleDao, candidate: ScheduleItemEntity): Boolean {
        val sameStart = dao.getByStartTime(candidate.startTime)
        if (sameStart.isEmpty()) return false
        return sameStart.any { existing ->
            existing.id != candidate.id && isSimilarTitle(existing.title, candidate.title)
        }
    }

    fun isSimilarTitle(a: String, b: String): Boolean {
        // 繁简统一：OCR 与手工输入可能一边繁一边简
        val left = coreTitle(TraditionalChinese.toSimplified(a))
        val right = coreTitle(TraditionalChinese.toSimplified(b))
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true

        val short = if (left.length <= right.length) left else right
        val long = if (left.length <= right.length) right else left
        if (short.length >= MIN_CONTAIN_LENGTH && long.contains(short)) return true

        return similarity(left, right) >= SIMILARITY_THRESHOLD
    }

    /**
     * 取标题核心：展开简称 → 去掉时间词 → 去掉虚词标点。
     * 结果为空时退回「只保留字母数字」，避免把纯时间标题判成空串而漏判。
     */
    private fun coreTitle(raw: String): String {
        var text = raw.lowercase()
        abbreviations.forEach { (short, full) -> text = text.replace(short, full) }
        text = timeWords.replace(text, "")
        text = fillers.replace(text, "")
        text = text.filter { it.isLetterOrDigit() }
        if (text.isNotEmpty()) return text
        return raw.lowercase().filter { it.isLetterOrDigit() }
    }

    /** 归一化相似度 = 1 - 编辑距离 / 较长串长度 */
    private fun similarity(a: String, b: String): Double {
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1.0
        return 1.0 - distance(a, b).toDouble() / maxLen
    }

    /** Levenshtein 距离，滚动数组实现，避免长标题时分配过多内存 */
    private fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
