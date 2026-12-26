package com.island.quiz.tex

/**
 * 刷题岛自研公式渲染器（独立模块，可整体开源）。
 *
 * 设计定案（用户拍板）：
 * - 输入端：LaTeX 子集（存量题库转写即 LaTeX，不自创标记语言）
 * - 输出端：原生几何绘制（JLatexMath 内核渲成位图进 Compose，零位图素材、随主题字号颜色缩放）
 * - 裸公式识别：题库里没有 $…$ 包裹的 LaTeX 段（\frac、\sqrt、\vec 等）也自动进渲染器，
 *   由 BARE_RUN 扫描 + trimBalanced 平衡修剪兜底，保证喂给内核的公式段都可解析。
 * - 质量闸门：全库公式段已用同源内核逐条真渲染验证零失败才发布。
 *
 * v1.88 加固：
 * - 显式段先切、裸公式只扫纯文本段 —— 坏公式不再吞定界符带歪整行（1.87 的级联翻车根因）
 * - 显式公式段也过平衡修剪：单段残缺只降级自己，不再污染邻居
 */

private val LATEX_SEG = Regex("\\$([^$\\n]+)\\$|\\\\\\((.+?)\\\\\\)|\\\\\\[(.+?)\\\\\\]")

/** 裸数学段：不含空白/中文标点，且含结构性命令；扫描后仍要过平衡修剪 */
private val BARE_RUN = Regex(
    "[^\\s，。；、\"“”‘’（）()：！？,!?·…【】《》]*" +
        "\\\\(?:frac|dfrac|sqrt|vec|overrightarrow|overline|widehat|begin)" +
        "(?:\\{[^{}]*\\})*" +
        "[^\\s，。；、\"“”‘’（）()：！？,!?·…【】《》]*"
)

/** 花括号平衡修剪：截掉头部多余 }、尾部未闭合 {，修不了返回空串（调用方降级纯文本） */
fun trimBalanced(s: String): String {
    var t = s.trim()
    while (t.startsWith("}") || t.startsWith("^")) {
        t = t.substring(1).trim()
    }
    val sb = StringBuilder(); var depth = 0
    for (ch in t) {
        if (ch == '{') depth++
        else if (ch == '}') { if (depth == 0) break; depth-- }
        sb.append(ch)
    }
    var out = sb.toString()
    while (depth > 0) {
        val i = out.lastIndexOf('{')
        if (i < 0) break
        out = out.substring(0, i); depth--
    }
    return out.trimEnd('\\').trim()
}

/** 在纯文本段里找裸公式并补定界符，返回 (补完文本, 补了没有) */
private fun wrapBareRuns(seg: String): String {
    val sb = StringBuilder()
    var last = 0
    for (m in BARE_RUN.findAll(seg)) {
        val t = trimBalanced(m.value)
        // 只有当修剪后仍含结构性命令才值得渲染；否则原样保留为纯文本
        if (t.contains('\\') && !Regex("[\\u4e00-\\u9fff]").containsMatchIn(t) && t.length > 2) {
            sb.append(seg.substring(last, m.range.first)).append('$').append(t).append('$')
        } else {
            sb.append(seg.substring(last, m.range.last + 1))
        }
        last = m.range.last + 1
    }
    sb.append(seg.substring(last))
    return sb.toString()
}

/** 把一个纯文本段按（可能补过定界符的）显式段继续切 */
private fun emitSegs(seg: String, out: MutableList<Pair<String, Boolean>>) {
    val wrapped = wrapBareRuns(seg)
    var last = 0
    for (m in LATEX_SEG.findAll(wrapped)) {
        if (m.range.first > last) out += wrapped.substring(last, m.range.first) to false
        val tex = m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }.trim()
        val fixed = trimBalanced(tex)
        if (fixed.isNotEmpty()) out += fixed to true
        else out += tex to false
        last = m.range.last + 1
    }
    if (last < wrapped.length) out += wrapped.substring(last) to false
}

/** 拆分文本：公式段(true)与纯文本段(false)，按出现顺序 */
fun splitTex(txt: String): List<Pair<String, Boolean>> {
    if (!txt.contains('$') && !txt.contains("\\(") && !txt.contains("\\[")) {
        val out = mutableListOf<Pair<String, Boolean>>()
        emitSegs(txt, out)
        return out.filter { it.first.isNotEmpty() }
    }
    val out = mutableListOf<Pair<String, Boolean>>()
    var last = 0
    for (m in LATEX_SEG.findAll(txt)) {
        if (m.range.first > last) emitSegs(txt.substring(last, m.range.first), out)
        val tex = m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }.trim()
        // 显式定界符段：过平衡修剪后仍按公式渲染；修剪后为空才降级文本
        val fixed = trimBalanced(tex)
        if (fixed.isNotEmpty()) out += fixed to true
        else out += tex to false
        last = m.range.last + 1
    }
    if (last < txt.length) emitSegs(txt.substring(last), out)
    return out.filter { it.first.isNotEmpty() }
}
