package com.island.quiz.data

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.zip.ZipInputStream

/** 从 .docx（ZIP 包）中提取 word/document.xml 的段落纯文本 */
object DocxParser {
    fun paragraphsFromDocx(input: InputStream): List<String> {
        var xml: String? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == "word/document.xml") {
                    xml = zip.readBytes().decodeToString()
                    break
                }
            }
        }
        val doc = xml ?: return emptyList()

        val parser = XmlPullParserFactory.newInstance().newPullParser() as XmlPullParser
        parser.setInput(doc.reader())
        val paras = mutableListOf<StringBuilder>()
        var cur: StringBuilder? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = parser.name.substringAfterLast(':')
                when (name) {
                    "p" -> { cur = StringBuilder(); paras.add(cur) }
                    "t" -> if (parser.next() == XmlPullParser.TEXT) cur?.append(parser.text)
                    "br" -> cur?.append('\n')
                }
            }
            event = parser.next()
        }
        return paras.map { it.toString() }.map { it.trim() }.filter { it.isNotBlank() }
    }
}

/**
 * 段落 → 题库。规则与 tools/docx_to_json.py 保持一致：
 * - “一、xxx” 分类头（含“选择”判为单选，否则为主观题）
 * - “N．” 开题号，“A．” 选项（一行多选项自动切分）
 * - “①②…” 续行并入题干
 * - “答案：/解析：” 行并入当前题
 */
object QuestionParser {
    private val CAT = Regex("^([一二三四五六七八九十]+)、\\s*(.+)$")
    private val Q = Regex("^(\\d+)\\s*[．.、]\\s*(.*)$")
    private val OPT = Regex("^([A-H])\\s*[．.]\\s*(.*)$")
    private val OPT_SPLIT = Regex("(?=[A-H]\\s*[．.])")
    private val OPT_HEAD = Regex("^[A-H]\\s*[．.]")
    private val CIRCLED = Regex("^[①②③④⑤⑥⑦⑧⑨⑩⑪⑫]")
    private val ANSWER_LINE = Regex("^答案\\s*[:：]?\\s*(.*)$")
    private val ANALYSIS_LINE = Regex("^解析\\s*[:：]?\\s*(.*)$")

    private class Qb {
        var num = 0
        val stem = StringBuilder()
        val opts = LinkedHashMap<String, String>()
        var answer: String? = null
        var analysis: StringBuilder? = null
    }

    fun parse(
        paragraphs: List<String>,
        paperId: String,
        title: String,
        source: String
    ): PaperDto {
        var category = ""
        var part = ""
        var type = "single"
        val qs = mutableListOf<Qb>()
        var cur: Qb? = null
        var lastOpt: String? = null

        fun flush() { cur?.let { qs.add(it) }; cur = null; lastOpt = null }

        for (raw in paragraphs) {
            val line = raw.trim()
            if (line.isEmpty()) continue

            val cat = CAT.matchEntire(line)
            if (cat != null) {
                flush(); category = cat.groupValues[2].trim(); part = line
                type = if (line.contains("选择")) "single" else "subject"
                continue
            }
            if (line == "填空" || line == "简答") {
                flush(); part = line; type = "subject"; continue
            }

            val an = ANALYSIS_LINE.matchEntire(line)
            if (an != null) {
                val c = cur ?: continue
                if (c.analysis == null) c.analysis = StringBuilder()
                c.analysis!!.append(an.groupValues[1]).append(' ')
                continue
            }
            val aw = ANSWER_LINE.matchEntire(line)
            if (aw != null) {
                cur?.answer = aw.groupValues[1].trim()
                continue
            }

            val q = Q.matchEntire(line)
            if (q != null) {
                flush()
                cur = Qb().apply {
                    num = q.groupValues[1].toIntOrNull() ?: (qs.size + 1)
                    stem.append(q.groupValues[2])
                }
                lastOpt = null
                continue
            }

            val c = cur ?: continue

            if (OPT_HEAD.containsMatchIn(line)) {
                val segs = line.split(OPT_SPLIT).filter { it.isNotBlank() }
                for (seg in segs) {
                    val o = OPT.matchEntire(seg.trim())
                    if (o != null) {
                        c.opts[o.groupValues[1]] = o.groupValues[2].trim()
                        lastOpt = o.groupValues[1]
                    } else if (lastOpt != null) {
                        c.opts[lastOpt!!] = c.opts[lastOpt!!]!! + seg
                    }
                }
                continue
            }

            val a = c.analysis
            if (a != null && !CIRCLED.containsMatchIn(line)) {
                a.append(line).append(' ')
                continue
            }
            c.stem.append(line)
        }
        flush()

        val questions = qs.mapIndexed { i, b ->
            val t = if (b.opts.size >= 2) "single" else "subject"
            val rawAnalysis = b.analysis?.toString()?.trim()?.ifEmpty { null }
            // 解析里常把「参考答案：xxx」写在末尾；抽出来单独存，解析只留讲解
            val (cleanAnalysis, ref) = if (t == "subject") {
                AnswerGrader.extractReference(rawAnalysis)
            } else "" to null
            QuestionDto(
                // uid 必须可重现：同一份文件重复导入时 uid 不变，记录/收藏/错题才不会断链
                // （代价：题目顺序大改后，题号会错位，以题号+题库稳定 id 对齐）
                uid = "$paperId-q${i + 1}",
                num = b.num,
                category = category.ifEmpty { "其他" },
                part = part,
                type = t,
                stem = b.stem.toString().trim(),
                options = b.opts.map { (k, v) -> OptionDto(k, v.trim()) },
                answer = b.answer?.takeIf { it.isNotBlank() },
                analysis = if (t == "subject") cleanAnalysis.ifEmpty { null } else rawAnalysis,
                answers = ref?.let { AnswerGrader.variants(listOf(it)) } ?: emptyList()
            )
        }.filter { it.stem.isNotBlank() }

        return PaperDto(
            id = paperId, title = title, source = source,
            questions = questions
        )
    }
}
