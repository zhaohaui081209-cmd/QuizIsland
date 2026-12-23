package com.island.quiz.data

/**
 * 主观题判分引擎（纯本地、无网络）。
 *
 * 两档严格度：
 * - 宽松（默认）：短答案（≤12 字）忽略大小写 / 空白 / 全部标点；长答案忽略空白与首尾标点，
 *   但中间标点保留（标点类题目的答案本身就是标点）。
 * - 严格：保留大小写与中间标点，仅忽略空白和首尾标点。
 *
 * 结论只有三种自动判定：
 * - CORRECT：与任一参考答案在对应档位下完全一致（多解任一命中即对）
 * - NEAR：短答案拼写差 1 个字符（仅宽松档），按对处理并标注
 * - PARTIAL：长答案按句拆要点后命中率达标，给出漏掉的要点，交由用户确认
 * 命中率路径永远不会直接判 CORRECT，避免"大概写对"被算成满分。
 */
object AnswerGrader {

    enum class Verdict { CORRECT, NEAR, PARTIAL, WRONG, NO_ANSWER }

    /** 差异片段：ok=true 表示与对方一致 */
    data class Span(val text: String, val ok: Boolean)

    data class Result(
        val verdict: Verdict,
        val reason: String,
        val reference: String,
        val matched: String? = null,
        val missing: List<String> = emptyList(),
        val coverage: Float = 0f,
        val userSpans: List<Span> = emptyList(),
        val refSpans: List<Span> = emptyList(),
        val strict: Boolean = false
    ) {
        val isRight: Boolean get() = verdict == Verdict.CORRECT || verdict == Verdict.NEAR
    }

    private val REF_LINE = Regex("(?:参考)?答案\\s*[:：]\\s*(.+)$")
    /** 多解分隔：拆分时把前一段的句号留下，否则严格档会出现"少个句号"的不对称 */
    private fun splitVariants(base: String): List<String> =
        base.replace(Regex("。\\s*[；;]"), "。\u0001")
            .replace(Regex("；\\s*；"), "；\u0001")
            .replace("||", "\u0001")
            .replace(Regex("\\s或\\s"), "\u0001")
            .split('\u0001')
    private const val SHORT_LIMIT = 12
    private const val LONG_LIMIT = 25

    /**
     * 从解析文本里抽出「参考答案：xxx」，返回（净化后的解析，参考答案）。
     * 内置题库与历史导入题库的答案都埋在这里，判分前必须先拆出来。
     */
    fun extractReference(analysis: String?): Pair<String, String?> {
        val raw = analysis?.trim().orEmpty()
        if (raw.isEmpty()) return "" to null
        val refs = mutableListOf<String>()
        val kept = mutableListOf<String>()
        for (line in raw.split('\n')) {
            val m = REF_LINE.find(line)
            if (m == null) {
                kept.add(line)
                continue
            }
            refs.add(m.groupValues[1].trim())
            val head = line.substring(0, m.range.first).trim()
            if (head.isNotEmpty()) kept.add(head)
        }
        val ref = refs.filter { it.isNotBlank() }.joinToString("。；").ifBlank { null }
        return kept.joinToString("\n").trim() to ref
    }

    /** 参考答案 → 可接受写法列表（支持「。；」「；；」「||」「或」分隔的多解） */
    fun variants(answers: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (a in answers) {
            val base = a.trim()
            if (base.isEmpty()) continue
            for (chunk in splitVariants(base)) {
                val t = chunk.trim().trim(' ', '\u3000')
                if (t.isEmpty()) continue
                // 短答案里的「；」也可能是多解分隔（如「A；B」）
                val parts = t.split('；', ';').map { it.trim() }.filter { it.isNotEmpty() }
                if (parts.size > 1 && parts.all { it.length <= 8 }) out.addAll(parts) else out.add(t)
            }
        }
        return out.distinct()
    }

    /** 题目的可接受答案：answers 字段优先，其次 answer，最后从解析里抽 */
    fun answersOf(answer: String?, answers: List<String>, analysis: String?): List<String> {
        if (answers.isNotEmpty()) return answers
        if (!answer.isNullOrBlank()) return listOf(answer)
        return extractReference(analysis).second?.let { listOf(it) } ?: emptyList()
    }

    fun grade(input: String, references: List<String>, strict: Boolean): Result {
        val user = input.trim()
        val vars = variants(references)
        val refText = vars.joinToString("  ／  ")
        if (vars.isEmpty()) {
            return Result(
                Verdict.NO_ANSWER, "这道题没有标准答案，请对照解析自行核对", "", strict = strict
            )
        }
        if (user.isEmpty()) {
            return Result(
                Verdict.WRONG, "没有填写答案", refText,
                matched = vars.first(), strict = strict
            )
        }

        // 1) 严格档：保留大小写与中间标点
        if (strict) {
            for (v in vars) {
                // 填空题（短答案）不计首尾标点，句子类答案连句末标点都要对上
                val same = if (v.length <= SHORT_LIMIT) {
                    strictNorm(user).trimEnd { it in EDGE_PUNCT } ==
                            strictNorm(v).trimEnd { it in EDGE_PUNCT }
                } else strictNorm(user) == strictNorm(v)
                if (same) return ok(user, v, refText, strictMode = true)
            }
        } else {
            // 2) 宽松档：短答案忽略标点，长答案保留中间标点
            for (v in vars) {
                val same = if (v.length <= SHORT_LIMIT) wordNorm(user) == wordNorm(v)
                else textNorm(user) == textNorm(v)
                if (same) return ok(user, v, refText, strictMode = false)
            }
        }

        // 3) 长答案：按句拆要点算命中率（只判 PARTIAL，绝不直接判对）
        val longRef = vars.maxOf { it.length } >= LONG_LIMIT || clauses(vars.first()).size >= 2
        if (longRef) {
            val refClauses = vars.flatMap { clauses(it) }.distinct()
            val userClauses = clauses(user)
            val hit = refClauses.filter { rc ->
                userClauses.any { uc -> similarity(wordNorm(uc), wordNorm(rc)) >= 0.9f }
            }
            val coverage = if (refClauses.isEmpty()) 0f else hit.size.toFloat() / refClauses.size
            val missing = refClauses.filter { it !in hit }
            if (coverage >= 0.6f) {
                val (u, r) = diff(user, vars.first())
                return Result(
                    Verdict.PARTIAL,
                    "命中 ${hit.size}/${refClauses.size} 个要点（${(coverage * 100).toInt()}%）" +
                            if (missing.isEmpty()) "" else "，还缺：" + missing.take(2).joinToString("；"),
                    refText, matched = vars.first(), missing = missing, coverage = coverage,
                    userSpans = u, refSpans = r, strict = strict
                )
            }
        }

        // 4) 短答案拼写近似（宽松档才宽容）
        if (!strict) {
            for (v in vars) {
                if (v.length <= 20) {
                    val a = wordNorm(user); val b = wordNorm(v)
                    val d = editDistance(a, b)
                    if (d <= 1 && minOf(a.length, b.length) >= 4) {
                        val (u, r) = diff(user, v)
                        return Result(
                            Verdict.NEAR,
                            "与参考答案拼写差 $d 个字符，按宽松规则判为正确",
                            refText, matched = v, userSpans = u, refSpans = r, strict = false
                        )
                    }
                }
            }
        }

        // 5) 判错：给出最接近的一条做差异高亮
        val closest = vars.minByOrNull { editDistance(wordNorm(user), wordNorm(it)) } ?: vars.first()
        val (u, r) = diff(user, closest)
        val why = if (strict)
            "严格模式：大小写或标点与参考答案不一致（你写的是「$user」）"
        else
            "忽略大小写/空格后仍与参考答案不同（你写的是「$user」）"
        return Result(Verdict.WRONG, why, refText, matched = closest, userSpans = u, refSpans = r, strict = strict)
    }

    private fun ok(user: String, v: String, refText: String, strictMode: Boolean): Result {
        val (u, r) = diff(user, v)
        val why = if (strictMode)
            "严格模式：大小写与标点全部一致"
        else if (v.length <= SHORT_LIMIT)
            "忽略大小写、空格与标点后与参考答案一致"
        else
            "忽略空格与首尾标点后与参考答案一致"
        return Result(
            Verdict.CORRECT, why, refText, matched = v,
            userSpans = u, refSpans = r, strict = strictMode
        )
    }

    // ================= 归一化 =================

    private fun halfWidth(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when {
                    c == '\u3000' -> ' '
                    c in '\uFF01'..'\uFF5E' -> (c.code - 0xFEE0).toChar()
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private val EDGE_PUNCT = " \u3000，。、；：！？,.;:!?\"'“”‘’（）()【】[]《》<>-—…·".toCharArray().toSet()

    /** 严格：保留大小写与全部标点（含句末），只忽略空白与全角半角差异 */
    fun strictNorm(s: String): String =
        halfWidth(s).trim().replace(Regex("\\s+"), " ")

    /** 文本档（宽松）：忽略大小写与首尾标点，中间标点保留 */
    fun textNorm(s: String): String = strictNorm(s).trim { it in EDGE_PUNCT }.lowercase()

    /** 词档：短答案用，去掉全部空白与标点，忽略大小写 */
    fun wordNorm(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in halfWidth(s).lowercase()) {
            if (c.isWhitespace()) continue
            if (c in EDGE_PUNCT) continue
            sb.append(c)
        }
        return sb.toString()
    }

    private fun clauses(text: String): List<String> =
        text.split('。', '；', ';', '\n')
            .map { it.trim().trim { c -> c in EDGE_PUNCT } }
            .filter { it.length >= 3 }

    // ================= 相似度 / 编辑距离 =================

    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val m = a.length; val n = b.length
        var prev = IntArray(n + 1) { it }
        var cur = IntArray(n + 1)
        for (i in 1..m) {
            cur[0] = i
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[n]
    }

    private fun similarity(a: String, b: String): Float {
        if (a.isEmpty() && b.isEmpty()) return 1f
        val max = maxOf(a.length, b.length)
        if (max == 0) return 1f
        return 1f - editDistance(a, b).toFloat() / max
    }

    /** 逐字差异（LCS），用于结果卡高亮：用户答案多写的标红，参考答案未命中的标绿 */
    fun diff(user: String, ref: String): Pair<List<Span>, List<Span>> {
        val a = user.take(200)
        val b = ref.take(200)
        val n = a.length; val m = b.length
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val us = mutableListOf<Span>()
        val rs = mutableListOf<Span>()
        fun push(list: MutableList<Span>, text: String, ok: Boolean) {
            if (text.isEmpty()) return
            val last = list.lastOrNull()
            if (last != null && last.ok == ok) list[list.lastIndex] = Span(last.text + text, ok)
            else list.add(Span(text, ok))
        }
        var i = 0; var j = 0
        while (i < n && j < m) {
            if (a[i] == b[j]) {
                push(us, a[i].toString(), true); push(rs, b[j].toString(), true); i++; j++
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                push(us, a[i].toString(), false); i++
            } else {
                push(rs, b[j].toString(), false); j++
            }
        }
        while (i < n) { push(us, a[i].toString(), false); i++ }
        while (j < m) { push(rs, b[j].toString(), false); j++ }
        return us to rs
    }
}
