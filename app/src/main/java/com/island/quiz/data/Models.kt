package com.island.quiz.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class OptionDto(val k: String, val t: String)

@Serializable
data class QuestionDto(
    val uid: String,
    val num: Int,
    val category: String,
    val part: String = "",
    val type: String = "single", // single | subject
    val stem: String,
    val options: List<OptionDto> = emptyList(),
    val answer: String? = null,
    val analysis: String? = null,
    /** 主观题可接受答案（多解并列）；为空时从 analysis 里的「参考答案：」抽取 */
    val answers: List<String> = emptyList(),
    /** 该题是否严格要求大小写与标点（默认宽松，按题可切） */
    val strict: Boolean = false
)

@Serializable
data class PaperDto(
    val id: String,
    val title: String,
    val source: String = "",
    /** 导入时选择的科目归属；为空时按标题包含匹配科目筛选 */
    val subject: String = "",
    val questions: List<QuestionDto>
) {
    /** 清洗后的来源显示名：去掉上传平台附加的 UUID 前缀 */
    val displaySource: String
        get() {
            val s = source.trim()
            if (s.isEmpty()) return ""
            val cut = s.substringAfterLast('_')
            return if (cut.length >= 2) cut else s
        }
}

@Serializable
data class RecordDto(
    val uid: String,
    val attempts: Int = 0,
    val correct: Int = 0,
    val wrong: Int = 0,
    val lastCorrect: Boolean? = null,
    val lastTime: Long = 0L,
    /** 最近一次本地修改时间（毫秒），云同步按条目 LWW 合并用；默认 0 兼容旧数据 */
    val updatedAt: Long = 0L
)

/** 单日练习记录（天报/周报数据源） */
@Serializable
data class DayRecordDto(
    val date: String,          // yyyy-MM-dd
    val total: Int = 0,        // 作答次数
    val right: Int = 0,
    val wrong: Int = 0,
    val recite: Int = 0,       // 背题模式浏览题数
    val papers: MutableMap<String, Int> = LinkedHashMap(), // paperId -> 次数
    /** 最近一次本地修改时间（毫秒），云同步按天 LWW 合并用；默认 0 兼容旧数据 */
    val updatedAt: Long = 0L
)

object Jsons {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
}

/** 文件名清洗：去掉上传 UUID 前缀（"a1b2..._【带解析】专项练习(2).docx" → "【带解析】专项练习(2).docx"） */
fun cleanFileName(raw: String): String {
    var n = raw.trim()
    // 上传平台格式：多段 UUID/哈希以下划线拼接，最后一段是原始文件名
    val parts = n.split('_')
    if (parts.size > 1) {
        val last = parts.last()
        // 原始文件名通常含中文或括号；纯十六进制段视为垃圾前缀
        if (last.length > 3) return last
    }
    return n
}
