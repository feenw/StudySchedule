package com.studyschedule.app

import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.data.ScheduleCategory
import com.studyschedule.app.textimport.QqMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 标题概括 / 分类的回归测试。
 *
 * 这里锁的都是真实踩过的坑：
 *  - 长通知被截成「考试通知 为检验阶段性学习成果，进一步规范考…」
 *  - 海报把页眉「ELECTRONIC INFORMATION」当成标题
 *  - 「毕业论文中期检查」被分到「小调查」
 * 改动打分规则后跑一遍，避免按下葫芦起了瓢。
 */
class TitleSummaryTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 1)

    private fun parse(text: String, lines: List<String> = emptyList()): List<ScheduleItemView> =
        RuleBasedParser.parse(listOf(QqMessage("群友", text, lines = lines)), today, keepLongUndated = true)
            .map { ScheduleItemView(it.title, it.category, it.location) }

    private data class ScheduleItemView(
        val title: String,
        val category: String,
        val location: String? = null
    )

    @Test
    fun `长通知取公文标题主干而不是首句截断`() {
        val text = "考试通知 为检验阶段性学习成果，进一步规范考试管理，现就本次考试有关事项通知如下：" +
            "一、考试科目及范围以各专业教学安排和复习提纲为准，请考生认真复习、充分准备。"
        val title = parse(text).first().title
        assertEquals("考试通知", title)
    }

    @Test
    fun `海报不把英文页眉当标题`() {
        val lines = listOf(
            "ELECTRONIC INFORMATION",
            "电子与信息工程学院",
            "学术报告",
            "人工智能前沿进展",
            "时间：12月13日 10:00",
            "地点：报告厅",
            "欢迎广大师生参加"
        )
        val item = parse(lines.joinToString("\n"), lines).first()
        assertEquals("学术报告", item.title)
    }

    @Test
    fun `毕业论文通知取关于句并归到学习`() {
        val text = "为切实做好2027年毕业论文过程管理工作，确保毕业论文撰写按计划有序推进，" +
            "现就中期检查有关事项通知如下：请各位同学高度重视，认真梳理论文进展，" +
            "于12月26日前提交中期检查表，地点教3-201。"
        val item = parse(text).first()
        // 只要抓住"这件事是关于论文/中期检查的"即可，不锁死具体措辞
        assertTrue(
            "标题应指向论文/中期检查，实际=${item.title}",
            item.title.contains("论文") || item.title.contains("中期检查") || item.title.contains("检查表")
        )
        assertFalse("不应把祈使句当标题，实际=${item.title}", item.title.startsWith("认真"))
        assertFalse("标题不应带日期前缀，实际=${item.title}", item.title.startsWith("于"))
        assertEquals(ScheduleCategory.LEARNING, item.category)
    }

    @Test
    fun `标题剥离日期时间前缀`() {
        val item = parse("12月22日 下午3点 交物理实验报告 教3-201").first()
        assertTrue("实际=${item.title}", item.title.contains("物理实验报告"))
        assertFalse("标题不应带时间前缀，实际=${item.title}", item.title.startsWith("12月22日"))
    }

    @Test
    fun `聊天提问不会被当成日程`() {
        val text = "论文的格式有没有严格的要求？摘要要写多少字？"
        assertTrue("提问不应入库", parse(text).isEmpty())
    }

    @Test
    fun `引述他人发言不会被当成日程`() {
        val text = "助教 曾睿劼: 论文由题目、摘要、关键词、正文等部分组成"
        assertTrue("对话引用不应入库", parse(text).isEmpty())
    }

    @Test
    fun `公告内容仍然正常入库`() {
        val text = "各位同学好！拟定于12月10日（周四）下午16:30在信息学部1教301教室" +
            "召开电子信息学院2026级本科生年级大会，会上将布置期末考试相关事宜，请大家准时到场参会。"
        val item = parse(text).first()
        assertTrue("应识别出标题", item.title.isNotBlank())
    }

    @Test
    fun `班级编号不会被当成地点`() {
        val text = "12月10日 下午16:30 在信息学部1教301教室（26创新、2601-2605班）" +
            "召开年级大会，会上布置期末考试相关事宜。"
        val item = parse(text).first()
        val location = item.location.orEmpty()
        assertFalse("班级编号不应作为地点，实际=$location", location.contains("班"))
        assertFalse("班级编号不应作为地点，实际=$location", location.contains("创新"))
    }

    @Test
    fun `短标题不被过度概括`() {
        assertEquals("线性代数考试", parse("线性代数考试 12月31日 全天").first().title)
    }
}
