package com.island.quiz.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 判分引擎单元测试（Today 评审要求：核心逻辑必须可验证）。
 * 覆盖 CORRECT / NEAR / PARTIAL / WRONG / NO_ANSWER 五档 + 解析抽取 + 多解拆分。
 */
class AnswerGraderTest {

    // ---------- CORRECT ----------

    @Test
    fun `短答案完全一致判正确`() {
        val r = AnswerGrader.grade("光合作用", listOf("光合作用"), strict = false)
        assertEquals(AnswerGrader.Verdict.CORRECT, r.verdict)
        assertTrue(r.isRight)
    }

    @Test
    fun `宽松档忽略大小写空格与标点`() {
        val r = AnswerGrader.grade("  Hello, World!  ", listOf("helloworld"), strict = false)
        assertEquals(AnswerGrader.Verdict.CORRECT, r.verdict)
    }

    @Test
    fun `严格档要求标点一致`() {
        val same = AnswerGrader.grade("A，B", listOf("A，B"), strict = true)
        assertEquals(AnswerGrader.Verdict.CORRECT, same.verdict)

        val diff = AnswerGrader.grade("A B", listOf("A，B"), strict = true)
        assertEquals(AnswerGrader.Verdict.WRONG, diff.verdict)
    }

    @Test
    fun `多解任一命中即正确`() {
        val r = AnswerGrader.grade("乙", AnswerGrader.variants(listOf("甲 或 乙")), strict = false)
        assertEquals(AnswerGrader.Verdict.CORRECT, r.verdict)
    }

    // ---------- NEAR ----------

    @Test
    fun `短答案差一个字符按宽松规则判对`() {
        val r = AnswerGrader.grade("四氧化三钛", listOf("四氧化三铁"), strict = false)
        assertEquals(AnswerGrader.Verdict.NEAR, r.verdict)
        assertTrue(r.isRight)
    }

    @Test
    fun `严格档不做拼写宽容`() {
        val r = AnswerGrader.grade("四氧化三钛", listOf("四氧化三铁"), strict = true)
        assertEquals(AnswerGrader.Verdict.WRONG, r.verdict)
    }

    // ---------- PARTIAL ----------

    @Test
    fun `长答案命中多数要点判部分正确并列出缺失`() {
        val ref = "第一要点内容完整。第二要点内容完整。第三要点内容完整。"
        val user = "第一要点内容完整。第二要点内容完整。"
        val r = AnswerGrader.grade(user, listOf(ref), strict = false)
        assertEquals(AnswerGrader.Verdict.PARTIAL, r.verdict)
        assertTrue("缺失要点应至少一条", r.missing.isNotEmpty())
        assertTrue("覆盖率应≥60%", r.coverage >= 0.6f)
    }

    @Test
    fun `命中率不足不返回 PARTIAL`() {
        val ref = "甲要点内容完整。乙要点内容完整。丙要点内容完整。"
        val user = "甲要点内容完整。"
        val r = AnswerGrader.grade(user, listOf(ref), strict = false)
        assertTrue(r.verdict != AnswerGrader.Verdict.PARTIAL)
    }

    // ---------- WRONG / NO_ANSWER ----------

    @Test
    fun `空输入判错并提示未填写`() {
        val r = AnswerGrader.grade("", listOf("参考答案"), strict = false)
        assertEquals(AnswerGrader.Verdict.WRONG, r.verdict)
    }

    @Test
    fun `没有参考答案返回 NO_ANSWER`() {
        val r = AnswerGrader.grade("随便写点", emptyList(), strict = false)
        assertEquals(AnswerGrader.Verdict.NO_ANSWER, r.verdict)
    }

    // ---------- 解析抽取 ----------

    @Test
    fun `从解析里抽出参考答案并保留其余解析`() {
        val (kept, ref) = AnswerGrader.extractReference("考点：力学。\n参考答案：牛顿第一定律\n补充说明")
        assertEquals("牛顿第一定律", ref)
        assertTrue("解析正文不应包含答案行", !kept.contains("参考答案"))
        assertTrue("解析正文应保留其他内容", kept.contains("考点"))
    }

    @Test
    fun `无答案行时解析原样返回`() {
        val (kept, ref) = AnswerGrader.extractReference("只有解析没有答案")
        assertEquals("只有解析没有答案", kept)
        assertEquals(null, ref)
    }

    // ---------- 多解拆分 ----------

    @Test
    fun `多解按分号或双竖线拆分`() {
        val v1 = AnswerGrader.variants(listOf("甲；乙"))
        assertTrue(v1.containsAll(listOf("甲", "乙")))

        val v2 = AnswerGrader.variants(listOf("丙||丁"))
        assertTrue(v2.containsAll(listOf("丙", "丁")))
    }

    @Test
    fun `answersOf 优先级 answers 高于 answer 高于解析`() {
        val fromAnswers = AnswerGrader.answersOf("X", listOf("Y"), "参考答案：Z")
        assertEquals(listOf("Y"), fromAnswers)

        val fromAnswer = AnswerGrader.answersOf("X", emptyList(), "参考答案：Z")
        assertEquals(listOf("X"), fromAnswer)

        val fromAnalysis = AnswerGrader.answersOf(null, emptyList(), "参考答案：Z")
        assertEquals(listOf("Z"), fromAnalysis)
    }
}
