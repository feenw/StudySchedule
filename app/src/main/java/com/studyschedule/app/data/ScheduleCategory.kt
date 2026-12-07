package com.studyschedule.app.data

/**
 * 日程分类：固定枚举，AI 与规则解析共用。
 *
 * 新增分类时只需在这里加常量 + 标签 + 关键词；
 * 首页筛选条、确认页分类选择、详情页标签都遍历 [ALL] 与 [label]，会自动跟上。
 * 注意：写进数据库的是这些字符串，改名会让历史数据变成“其他”，因此只能新增、不能重命名。
 */
object ScheduleCategory {
    const val LEARNING = "learning"
    const val EXAM = "exam"
    const val SPORTS = "sports"
    const val ACTIVITY = "activity"
    const val SURVEY = "survey"
    const val LOST_FOUND = "lost_found"
    const val OTHER = "other"

    val ALL = listOf(LEARNING, EXAM, SPORTS, ACTIVITY, SURVEY, LOST_FOUND, OTHER)

    fun normalize(raw: String?): String = if (raw != null && raw in ALL) raw else OTHER

    fun label(key: String?): String = when (key) {
        LEARNING -> "学习"
        EXAM -> "考试"
        SPORTS -> "运动"
        ACTIVITY -> "活动"
        SURVEY -> "小调查"
        LOST_FOUND -> "失物招领"
        else -> "其他"
    }

    /**
     * 关键词表。命中即返回，所以**顺序即优先级**：
     * 失物 → 考试 → 小调查 → 学习 → 运动 → 活动。
     * 例如「考试报名」归考试、「填写问卷」归小调查、「期末考试」不会被学习抢走。
     */
    private val rules = listOf(
        LOST_FOUND to listOf(
            "失物", "丢失", "遗失", "捡到", "拾到", "招领", "认领", "寻物", "寻物启事",
            "钱包", "一卡通丢", "校园卡丢"
        ),
        EXAM to listOf(
            "考试", "期末考试", "期末考", "期末测试", "期中考试", "期中考", "期中测试",
            "结课考试", "课程考试", "结课考",
            "测验", "小测", "随堂测", "补考", "重修", "缓考", "免修",
            "监考", "考场", "准考证", "考号", "座位号", "答题卡", "开卷", "闭卷", "机考",
            "笔试", "口试", "四六级", "四级", "六级", "CET", "专四", "专八", "雅思",
            "托福", "GRE", "考研", "初试", "复试", "调剂", "公务员", "教资", "计算机等级",
            "普通话测试", "联考", "统考", "选拔"
        ),
        SURVEY to listOf(
            "调研", "调查", "问卷", "填写", "填表", "填报", "扫码", "扫二维码", "投票",
            "征集", "反馈", "意见征集", "接龙", "登记", "统计", "信息采集", "测评", "评教",
            "满意度", "报名表", "申请表", "承诺书", "签字确认"
        ),
        LEARNING to listOf(
            "作业", "上交", "提交", "截止", "ddl", "DDL", "论文", "实验", "答辩",
            // 不单列“报告”，否则会把“报告会”抢走；用带动词/限定的组合词
            "交报告", "写报告", "报告要求", "结题报告", "中期报告",
            "复习", "预习", "上课", "课堂", "选课", "退课", "成绩", "学分", "课程",
            "大作业", "小组作业", "课程设计", "毕业设计", "开题", "中期检查", "文献综述",
            "读书报告", "实习报告", "调研报告", "实验报告", "编程", "代码", "习题",
            "练习", "章节", "教材", "课本", "笔记", "ppt", "PPT", "汇报", "演示",
            "慕课", "网课", "线上课", "学术", "科研", "专利"
        ),
        SPORTS to listOf(
            "运动", "比赛", "跑步", "晨跑", "早操", "体测", "体能测试", "训练", "集训",
            "篮球", "足球", "排球", "羽毛球", "乒乓球", "网球", "游泳", "健身", "拔河",
            "马拉松", "运动会", "校运会", "体育课", "健身房", "球场"
        ),
        ACTIVITY to listOf(
            "活动", "晚会", "演出", "表演", "聚会", "聚餐", "团建", "志愿", "义工",
            "社团", "招新", "报名", "会议", "开会", "班会", "年级会", "例会", "讲座",
            "报告会", "宣讲", "招聘", "双选会", "面试", "培训", "参观", "展览", "电影",
            "直播", "抢票", "迎新", "校庆", "升旗", "军训", "消防演练", "体检", "献血",
            "值班", "签到", "动员会", "座谈", "沙龙", "开幕式"
        )
    )

    /**
     * 学术类强词：出现即判为学习。
     * 必须排在「小调查」之前——「中期检查」「毕业论文」这类通知里常夹着「调研/统计」等词，
     * 若先命中 survey 会把整条论文任务错分到「小调查」。
     */
    private val academicStrong = listOf(
        "论文", "毕业论文", "毕业设计", "中期检查", "开题", "文献综述", "结题报告", "查重"
    )

    fun infer(text: String): String {
        if (academicStrong.any { text.contains(it, ignoreCase = true) }) return LEARNING
        for ((category, words) in rules) {
            if (words.any { text.contains(it, ignoreCase = true) }) return category
        }
        return OTHER
    }
}
