package com.studyschedule.app.bot

/**
 * A2：OCR 版面软过滤。
 *
 * 设计原则（按需求约束）：**不裁剪原图、不删除任何一行**。
 * 这里只给每一行打一个「更像界面元素」的标记，用于：
 *   1. 挑标题时跳过这些行；
 *   2. 在拼给解析器的全文里把它们放到末尾，让 `source_quote` 前 80 字是真正的正文。
 *
 * 所有行的原始文字都会完整保留，只是顺序与用途不同，因此不存在信息丢失。
 */
object OcrLayout {

    /** 投影/截图里常见的软件功能区、菜单、工具栏词 */
    private val uiKeywords = listOf(
        "放映", "审阅", "视图", "插入", "设计", "切换", "动画", "幻灯片",
        "MathType", "Acrobat", "SmartArt", "段落", "绘图", "字体", "字号",
        "对齐", "文字方向", "行距", "形状填充", "主题", "版式", "母版",
        "开始", "文件", "编辑", "格式", "引用", "邮件", "开发工具", "加载项",
        "批注", "修订", "缩放", "全屏", "播放", "备注", "工具栏", "菜单栏"
    )

    /** 含汉字之外的“内容字符”（字母）才算有语义；纯符号/数字行基本是图标 */
    private val semanticChar = Regex("[\\p{IsHan}a-zA-Z]")

    /**
     * 顶部功能区的判定比例。投影照片的功能区一般占画面顶部 10%~15%，
     * 截图的标题栏/状态栏也在这个范围。
     */
    private const val TOP_BAND_RATIO = 0.12f

    fun isUiChrome(line: OcrLine, imageHeight: Int): Boolean {
        val text = line.text.trim()
        if (text.isEmpty()) return false

        val inTopBand = imageHeight > 0 && line.bottom <= imageHeight * TOP_BAND_RATIO
        val hasSemanticChar = semanticChar.containsMatchIn(text)
        val keywordHit = uiKeywords.any { text.contains(it, ignoreCase = true) }

        // 1. 顶部条带：功能区最典型的位置。短行或含功能区词，判定为界面
        if (inTopBand && (keywordHit || text.length <= 24 || !hasSemanticChar)) return true

        // 2. 任意位置命中功能区/菜单词，且不是长正文
        if (keywordHit && text.length <= 30) return true

        // 3. 纯符号/纯数字行：几乎都是图标、页码、编号
        if (!hasSemanticChar) return true

        // 4. 置信度很低又很短的碎片
        if (line.confidence in 0.01f..0.30f && text.length <= 4) return true

        return false
    }

    /** 给单行文本做同样的判断（用于校验最终标题是否像界面文字） */
    fun looksLikeUiText(text: String): Boolean {
        if (text.isBlank()) return true
        if (!semanticChar.containsMatchIn(text)) return true
        val hit = uiKeywords.count { text.contains(it, ignoreCase = true) }
        return hit >= 1 && text.length <= 30
    }

    data class Split(
        /** 正文行，保持原始阅读顺序 */
        val content: List<String>,
        /** 界面行，同样保留原文，只是不参与标题选择 */
        val chrome: List<String>
    ) {
        val isEmpty: Boolean get() = content.isEmpty() && chrome.isEmpty()
    }

    fun split(result: OcrResult): Split {
        val content = mutableListOf<String>()
        val chrome = mutableListOf<String>()
        for (line in result.lines) {
            val text = line.text.trim()
            if (text.isEmpty()) continue
            if (isUiChrome(line, result.height)) chrome += text else content += text
        }
        return Split(content, chrome)
    }

    /**
     * 拼给解析器的全文：正文在前、界面行在后。
     * 位置信息（日期/时间/地点）在全文上检索，因此界面行放到末尾不影响识别；
     * 而 `source_quote` 取前 80 字时会落在正文上，便于人工核对。
     */
    fun joinForParsing(split: Split): String {
        val all = split.content + split.chrome
        return all.joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }
}
