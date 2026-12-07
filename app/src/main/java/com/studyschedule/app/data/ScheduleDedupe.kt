package com.studyschedule.app.data

/**
 * 重复日程判定。
 *
 * 原来的去重键是 `title + startTime + source` 完全相等，实际几乎不会命中：
 * 同一张图重发一次，OCR 只要有一个字不同（繁简、误识、多了个括号）就会插一条新记录。
 *
 * 新规则：**同一起始时间 + 标题相似** 即视为重复。
 *  - 起始时间必须完全一致（全天事件按当天 00:00 比较，天然对齐）；
 *  - 标题先归一化（去空格/标点/繁简差异由上游处理），再做三种判定：
 *      1. 完全相等；
 *      2. 一方包含另一方（短的一方至少 4 个字）；
 *      3. 编辑距离相似度 ≥ 0.75。
 *
 * 判重不看 source：学习通同步进来的作业和 QQ 群里转发的同一条作业，
 * 对用户来说就是同一个任务，不该在首页出现两次。
 */
object ScheduleDedupe {

    private const val MIN_CONTAIN_LENGTH = 4
    private const val SIMILARITY_THRESHOLD = 0.75

    suspend fun existsDuplicate(dao: ScheduleDao, candidate: ScheduleItemEntity): Boolean {
        val sameStart = dao.getByStartTime(candidate.startTime)
        if (sameStart.isEmpty()) return false
        return sameStart.any { existing ->
            existing.id != candidate.id && isSimilarTitle(existing.title, candidate.title)
        }
    }

    fun isSimilarTitle(a: String, b: String): Boolean {
        val left = normalize(a)
        val right = normalize(b)
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true
        if (left.length <= right.length) {
            if (left.length >= MIN_CONTAIN_LENGTH && right.contains(left)) return true
        } else {
            if (right.length >= MIN_CONTAIN_LENGTH && left.contains(right)) return true
        }
        return similarity(left, right) >= SIMILARITY_THRESHOLD
    }

    /** 去掉空白与标点，转小写，便于比较 */
    private fun normalize(raw: String): String =
        raw.lowercase()
            .filter { it.isLetterOrDigit() }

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
