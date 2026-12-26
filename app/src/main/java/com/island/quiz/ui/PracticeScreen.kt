package com.island.quiz.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.quiz.AtomicIsland
import com.island.quiz.data.AnswerGrader
import com.island.quiz.data.OptionDto
import com.island.quiz.data.QuestionDto
import kotlin.math.roundToInt
import com.island.quiz.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONObject

private enum class OptState { Normal, Selected, Correct, Wrong }
private enum class PMode { RECITE, INSTANT, EXAM }

/**
 * 刷题进展：按「题库|分类|模式」记住做到第几题；考试模式顺带记住作答表。
 * 写入节流（滑动停 300ms 才落盘），退出页面时兜底再写一次。
 */
object PracticeProgress {
    private const val P = "practice_progress"
    private val MODES = listOf("all", "recite", "exam")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)
    private fun key(paperId: String, category: String, mode: String) = "$paperId|$category|$mode"

    fun index(ctx: Context, paperId: String, category: String, mode: String): Int =
        prefs(ctx).getInt(key(paperId, category, mode) + "/idx", -1)

    fun saveIndex(ctx: Context, paperId: String, category: String, mode: String, idx: Int) {
        prefs(ctx).edit().putInt(key(paperId, category, mode) + "/idx", idx).apply()
    }

    /** 考试模式的中断作答：题序号 -> 选项 / 主观题文本。
     *  附带记录作答时的题序（uid 串），题序变了（题库更新/过滤变化）续做会错位判分，直接作废。 */
    private fun orderKey(uids: List<String>) = uids.joinToString("\u0001")

    fun examData(ctx: Context, paperId: String, category: String, uidOrder: List<String> = emptyList()): Pair<Map<Int, String>, Map<Int, String>> {
        fun parse(raw: String?): Map<Int, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val o = JSONObject(raw)
                buildMap {
                    o.keys().forEach { k -> k.toIntOrNull()?.let { put(it, o.optString(k)) } }
                }
            }.getOrDefault(emptyMap())
        }
        val k = key(paperId, category, "exam")
        val p = prefs(ctx)
        if (uidOrder.isNotEmpty() && p.getString("$k/order", null) != orderKey(uidOrder)) {
            return emptyMap<Int, String>() to emptyMap()
        }
        return parse(p.getString("$k/picks", null)) to parse(p.getString("$k/texts", null))
    }

    fun saveExam(ctx: Context, paperId: String, category: String, picks: Map<Int, String>, texts: Map<Int, String>, uidOrder: List<String> = emptyList()) {
        val k = key(paperId, category, "exam")
        val po = JSONObject(); picks.forEach { (i, v) -> po.put(i.toString(), v) }
        val to = JSONObject(); texts.forEach { (i, v) -> to.put(i.toString(), v) }
        prefs(ctx).edit()
            .putString("$k/picks", po.toString())
            .putString("$k/texts", to.toString())
            .putString("$k/order", orderKey(uidOrder))
            .apply()
    }

    /** 交卷后清理单个模式的进展（不算中断，不该留着） */
    fun clearMode(ctx: Context, paperId: String, category: String, mode: String) {
        val k = key(paperId, category, mode)
        val e = prefs(ctx).edit().remove("$k/idx")
        if (mode == "exam") e.remove("$k/picks").remove("$k/texts").remove("$k/order")
        e.apply()
    }

    /** 清掉该题库该分类下所有模式的中断记录 */
    fun clear(ctx: Context, paperId: String, category: String) {
        MODES.forEach { clearMode(ctx, paperId, category, it) }
    }

    fun has(ctx: Context, paperId: String, category: String): Boolean {
        val p = prefs(ctx)
        return MODES.any { p.contains(key(paperId, category, it) + "/idx") }
    }

    /** 模式卡片上的「续做」提示文案；无进展返回空串 */
    fun hint(ctx: Context, paperId: String, category: String, mode: String): String {
        val i = index(ctx, paperId, category, mode)
        if (i < 0) return ""
        return if (mode == "exam") {
            val (picks, _) = examData(ctx, paperId, category)
            "上次做到第 ${i + 1} 题 · 已答 ${picks.size} 题"
        } else {
            "上次做到第 ${i + 1} 题"
        }
    }
}

/**
 * 练习页三模式：
 * - RECITE  背题：直接显示答案+解析，可切 INSTANT
 * - INSTANT 答题：答一题立刻判分给解析（背题中右上角切换进入）
 * - EXAM    考试：全部作答后交卷统一判分+逐题解析
 */
@Composable
fun PracticeScreen(
    paperId: String,
    category: String,
    mode: String,          // "all" | "wrong" | "recite" | "instant" | "exam"
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    val context = LocalContext.current
    val questions = remember(paperId, category, mode) {
        when (mode) {
            "wrong" -> Store.wrongUids().mapNotNull { Store.findQuestion(it) }
            else -> Store.paperById(paperId)?.questions?.let { list ->
                if (category == "全部") list else list.filter { it.category == category }
            } ?: emptyList()
        }
    }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val paperTitle = remember(paperId) { Store.paperById(paperId)?.title ?: "错题重练" }

    var pmode by remember { mutableStateOf(when (mode) { "exam" -> PMode.EXAM; "recite" -> PMode.RECITE; else -> PMode.INSTANT }) }
    // 续做：上次中断时的题号（错题重练是临时队列，不续）
    val resumeIdx = remember(paperId, category, mode) {
        if (mode == "wrong") 0
        else PracticeProgress.index(context, paperId, category, mode).takeIf { it in questions.indices } ?: 0
    }
    var idx by remember { mutableStateOf(resumeIdx) }
    // 有中断记录时直接恢复到上次进度，并提示一句
    LaunchedEffect(paperId, category, mode) {
        if (mode != "wrong" && resumeIdx > 0) {
            AppToast.show("已恢复上次进度：第 ${resumeIdx + 1} 题")
        }
    }
    var picked by remember { mutableStateOf<String?>(null) }
    var revealed by remember { mutableStateOf(pmode == PMode.RECITE) }
    var wasCorrect by remember { mutableStateOf(false) }
    var subjText by remember { mutableStateOf("") }
    var subjResult by remember { mutableStateOf<AnswerGrader.Result?>(null) }
    // 当前题的判分严格度（LazyColumn 的 DSL 里不能 remember，状态提到页面级）
    var strictMode by remember {
        mutableStateOf(questions.getOrNull(resumeIdx)?.let { Store.isStrict(it.uid) } ?: false)
    }
    var selfGraded by remember { mutableStateOf<Boolean?>(null) }
    var finished by remember { mutableStateOf(false) }
    var sessionTotal by remember { mutableStateOf(0) }
    var sessionRight by remember { mutableStateOf(0) }
    // 考试模式作答表：题序号 -> 选项 / 填空文本 / 主观题判分结果
    val examPicks = remember(questions) {
        mutableStateMapOf<Int, String>().apply {
            if (mode == "exam") putAll(PracticeProgress.examData(context, paperId, category, questions.map { it.uid }).first)
        }
    }
    val examTexts = remember(questions) {
        mutableStateMapOf<Int, String>().apply {
            if (mode == "exam") putAll(PracticeProgress.examData(context, paperId, category, questions.map { it.uid }).second)
        }
    }
    val examGrades = remember { mutableStateMapOf<Int, AnswerGrader.Result>() }
    var examSubmitted by remember { mutableStateOf(false) }
    var examTotal by remember { mutableStateOf(0) }
    var examRight by remember { mutableStateOf(0) }

    // 进展落盘：题号变了停 300ms 写一次；考试作答变了停 400ms 写一次；退出页面兜底再写
    LaunchedEffect(paperId, category, mode) {
        if (mode == "wrong") return@LaunchedEffect
        snapshotFlow { idx }.collectLatest { i ->
            delay(300)
            if (!finished && !(pmode == PMode.EXAM && examSubmitted))
                PracticeProgress.saveIndex(context, paperId, category, mode, i)
        }
    }
    if (mode == "exam") {
        LaunchedEffect(Unit) {
            snapshotFlow { examPicks.toMap() to examTexts.toMap() }.collectLatest { (p2, t2) ->
                delay(400)
                // 交卷后不再写回，避免把已判分的答卷当成"中断"续做记录
                if (!examSubmitted) PracticeProgress.saveExam(context, paperId, category, p2, t2, questions.map { it.uid })
            }
        }
    }
    DisposableEffect(paperId, category, mode) {
        onDispose {
            // 交卷/完成后不再写回（否则清掉的中断记录又被复活，重新进入会跳回最后一题）
            if (mode != "wrong" && !finished && !examSubmitted) PracticeProgress.saveIndex(context, paperId, category, mode, idx)
            if (mode == "exam" && !examSubmitted) PracticeProgress.saveExam(context, paperId, category, examPicks, examTexts, questions.map { it.uid })
        }
    }
    // 切后台（ON_PAUSE/ON_STOP）也落盘一次，杀进程后可恢复到当前题
    DisposableEffect(paperId, category, mode) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE || e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                if (mode != "wrong" && !finished && !(pmode == PMode.EXAM && examSubmitted))
                    PracticeProgress.saveIndex(context, paperId, category, mode, idx)
                if (mode == "exam" && !examSubmitted)
                    PracticeProgress.saveExam(context, paperId, category, examPicks, examTexts, questions.map { it.uid })
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // vivo 原子岛
    DisposableEffect(paperId, category, mode) {
        if (questions.isNotEmpty()) AtomicIsland.start(context, questions.size, paperTitle)
        onDispose { AtomicIsland.end(context, "本次练习结束") }
    }

    fun reset(i: Int) {
        idx = i; picked = null; wasCorrect = false
        revealed = pmode == PMode.RECITE
        subjText = ""; subjResult = null; selfGraded = null
        strictMode = Store.isStrict(questions[i].uid)
        if (pmode == PMode.RECITE) {
            AtomicIsland.update(context, i + 1, questions.size, paperTitle)
            Store.reciteView(questions[i].uid)
        }
    }

    fun commit(correct: Boolean) {
        sessionTotal += 1
        if (correct) sessionRight += 1
        Store.commit(questions[idx].uid, correct, paperId)
        AtomicIsland.update(context, sessionTotal, questions.size, paperTitle)
    }

    if (questions.isEmpty()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(20.dp))
            TopBar("练习", onBack)
            Spacer(Modifier.height(40.dp))
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f) {
                Text("这里没有可练习的题目", color = TextSecondary, fontSize = 15.sp)
            }
        }
        return
    }

    // ============ 考试交卷结果页 ============
    if (pmode == PMode.EXAM && examSubmitted) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(20.dp))
            TopBar("成绩单", onBack)
            Spacer(Modifier.height(12.dp))
            val score = if (examTotal > 0) examRight * 100 / examTotal else 0
            ResultHero(
                percent = score,
                headline = "考试完成",
                detail = if (examTotal == 0) "本次没有可自动判分的题目"
                else "答对 $examRight / $examTotal 题 · 共 ${questions.size} 题",
                ringLabel = "得分"
            )
            Spacer(Modifier.height(14.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(questions) { i, q ->
                    val pick = examPicks[i]
                    val subjRes = examGrades[i]
                    val correct: Boolean? = when {
                        q.type == "subject" -> subjRes?.isRight
                        else -> q.answer?.let { pick == it }
                    }
                    val refs = if (q.type == "subject")
                        AnswerGrader.answersOf(q.answer, q.answers, q.analysis) else emptyList()
                    GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, baseAlpha = 0.05f) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(
                                when {
                                    subjRes?.verdict == AnswerGrader.Verdict.PARTIAL -> "◐ 部分"
                                    correct == true -> "✓ 对"
                                    correct == false -> "✗ 错"
                                    else -> "未判"
                                },
                                when {
                                    subjRes?.verdict == AnswerGrader.Verdict.PARTIAL -> AccentGold
                                    correct == true -> AccentGreen
                                    correct == false -> AccentRed
                                    else -> AccentPurple
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Pill(q.category, AccentBlue)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(q.stem.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "（含图）"), color = TextPrimary, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 2)
                        if (q.type == "subject") {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "你的答案：${examTexts[i]?.ifBlank { "未作答" } ?: "未作答"}",
                                color = TextSecondary, fontSize = 13.sp
                            )
                            if (refs.isNotEmpty()) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "参考答案：${refs.joinToString(" ／ ")}",
                                    color = TextSecondary, fontSize = 13.sp
                                )
                            }
                            if (subjRes != null && subjRes.verdict != AnswerGrader.Verdict.CORRECT) {
                                Spacer(Modifier.height(3.dp))
                                Text(subjRes.reason, color = AccentGold, fontSize = 12.sp, lineHeight = 18.sp)
                            }
                        } else if (!q.answer.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "你的答案：${pick ?: "未作答"} · 正确：${q.answer}",
                                color = TextSecondary, fontSize = 13.sp
                            )
                        }
                        if (!q.analysis.isNullOrBlank() && stripThinkTags(q.analysis).isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(stripThinkTags(q.analysis!!).replace(Regex("\\\\[a-zA-Z]+"), " "), color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 4)
                        }
                    }
                }
            }
        }
        return
    }

    // ============ 普通完成页 ============
    if (finished) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(20.dp))
            TopBar("完成", onBack)
            Spacer(Modifier.height(28.dp))
            if (pmode == PMode.RECITE) {
                GlassCard(Modifier.fillMaxWidth(), innerPadding = 24.dp) {
                    Text(
                        "背题模式 · 已过完 ${questions.size} 题",
                        color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "全程显示答案与详解，未计入统计",
                        color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp
                    )
                }
            } else {
                ResultHero(
                    percent = if (sessionTotal > 0) sessionRight * 100 / sessionTotal else 0,
                    headline = "本组练习完成",
                    detail = "共作答 $sessionTotal 题 · 答对 $sessionRight 题",
                    ringLabel = "正确率"
                )
            }
            Spacer(Modifier.height(22.dp))
            // 两个动作等高、文案居中，和错题本的 ActionTile 保持同一套尺寸语言
            GlassCard(
                Modifier.fillMaxWidth().height(52.dp), corner = 18.dp, innerPadding = 0.dp,
                onClick = {
                    sessionTotal = 0; sessionRight = 0; finished = false
                    examPicks.clear(); examTexts.clear(); examGrades.clear()
                    examTotal = 0; examRight = 0; examSubmitted = false
                    reset(0)
                    AtomicIsland.start(context, questions.size, paperTitle)
                }
            ) {
                Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (pmode == PMode.RECITE) "再过一遍" else "再练一遍",
                        color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(
                Modifier.fillMaxWidth().height(52.dp), corner = 18.dp,
                baseAlpha = 0.05f, innerPadding = 0.dp, onClick = onHome
            ) {
                Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
                    Text("返回主页", color = TextSecondary, fontSize = 15.sp)
                }
            }
        }
        return
    }

    val q = questions[idx]
    // 当前题暴露给悬浮球「讲讲这道题」
    LaunchedEffect(q.uid) { AssistantContext.question = q }
    DisposableEffect(Unit) { onDispose { AssistantContext.question = null } }
    val canAuto = q.type == "single" && !q.answer.isNullOrBlank()
    val isExam = pmode == PMode.EXAM

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassCard(corner = 16.dp, innerPadding = 10.dp, onClick = onBack) {
                Text("‹", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            GlassCard(corner = 16.dp, innerPadding = 10.dp, onClick = onHome) {
                Text("⌂", color = TextSecondary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                when {
                    isExam -> "第 ${idx + 1} / ${questions.size} 题"
                    else -> "第 ${idx + 1} / ${questions.size} 题"
                },
                color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            // 收藏
            var fav by remember(q.uid) { mutableStateOf(Store.isFav(q.uid)) }
            GlassCard(corner = 16.dp, innerPadding = 8.dp, onClick = { Store.toggleFav(q.uid); fav = !fav }) {
                TabIcon(
                    if (fav) "starFill" else "star",
                    active = true, size = 15.dp,
                    tint = if (fav) Color(0xFFFCD34D) else TextSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
            // 模式胶囊
            when {
                isExam -> Pill("考试模式", AccentRed)
                pmode == PMode.RECITE -> GlassCard(corner = 16.dp, innerPadding = 8.dp, onClick = {
                    // 背题 → 答题：从当前题开始逐题判分
                    pmode = PMode.INSTANT; revealed = false; picked = null
                }) { Pill("背题 ›答题", AccentGreen) }
                mode == "recite" -> GlassCard(corner = 16.dp, innerPadding = 8.dp, onClick = {
                    // 答题 → 背题
                    pmode = PMode.RECITE; revealed = true
                }) { Pill("答题 ›背题", AccentGreen) }
                else -> Pill(q.category, AccentPurple)
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(GlassFill.copy(alpha = 0.08f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(
                        when {
                            isExam -> (examPicks.size.toFloat() / questions.size).coerceIn(0.02f, 1f)
                            else -> (idx + 1f) / questions.size
                        }
                    )
                    .height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(AccentBlue, AccentPurple)))
            )
        }
        Spacer(Modifier.height(16.dp))

        AnimatedContent(
            modifier = Modifier.weight(1f),
            targetState = idx,
            transitionSpec = {
                val fwd = targetState >= initialState
                (
                    slideInHorizontally(tween(300, easing = EaseNav)) { f -> if (fwd) f / 3 else -f / 3 } +
                        fadeIn(tween(300, easing = EaseNav))
                    ) togetherWith (
                    slideOutHorizontally(tween(240, easing = EaseNav)) { f -> if (fwd) -f / 3 else f / 3 } +
                        fadeOut(tween(150))
                    )
            },
            label = "question"
        ) { page ->
            val q = questions[page]
            val canAuto = q.type == "single" && !q.answer.isNullOrBlank()
            val isExam = pmode == PMode.EXAM
            val recite = pmode == PMode.RECITE
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row {
                            Pill("第${q.num}题", AccentBlue)
                            if (q.type == "subject") {
                                Spacer(Modifier.width(8.dp))
                                Pill("主观题", AccentGreen)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        SelectionContainer {
                            QuestionRichText(q.stem)
                        }
                    }
                }
                if (canAuto) {
                    itemsIndexed(q.options, key = { _, o -> o.k }) { _, o ->
                        val state = when {
                            isExam -> if (examPicks[page] == o.k) OptState.Selected else OptState.Normal
                            revealed && o.k == q.answer -> OptState.Correct
                            revealed && o.k == picked -> OptState.Wrong
                            picked == o.k -> OptState.Selected
                            else -> OptState.Normal
                        }
                        OptionRow(o, state) {
                            when {
                                isExam -> examPicks[page] = o.k
                                !revealed -> {
                                    picked = o.k
                                    revealed = true
                                    wasCorrect = o.k == q.answer
                                    commit(wasCorrect)
                                }
                            }
                        }
                    }
                    // 考试模式：取消选择
                    if (isExam && examPicks[page] != null) {
                        item {
                            GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, baseAlpha = 0.05f, onClick = { examPicks.remove(page) }) {
                                Text("清除本题选择", color = TextSecondary, fontSize = 14.sp)
                            }
                        }
                    }
                } else {
                    // ===== 主观题 / 无答案题 =====
                    val refs = AnswerGrader.answersOf(q.answer, q.answers, q.analysis)
                    val strict = strictMode
                    val res = subjResult
                    if (!recite) {
                        if (q.type == "subject") {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Pill(
                                        if (strict) "严格判分" else "宽松判分",
                                        if (strict) AccentPurple else AccentBlue
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (strict) "大小写与标点都要一致" else "忽略大小写、空格与首尾标点",
                                        color = TextSecondary, fontSize = 11.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    GlassCard(
                                        corner = 50.dp, innerPadding = 9.dp, baseAlpha = 0.04f,
                                        onClick = {
                                            strictMode = !strictMode
                                            Store.setStrict(q.uid, strictMode)
                                        }
                                    ) {
                                        Text(
                                            if (strict) "改宽松" else "改严格",
                                            color = AccentBlue, fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                            item {
                                OutlinedTextField(
                                    value = if (isExam) (examTexts[page] ?: "") else subjText,
                                    onValueChange = {
                                        if (isExam) examTexts[page] = it
                                        else if (res == null) subjText = it
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = {
                                        Text(
                                            if (isExam) "填写答案，交卷时统一判分…" else "在此填写你的答案…",
                                            color = TextSecondary, fontSize = 15.sp
                                        )
                                    },
                                    textStyle = TextStyle(color = TextPrimary, fontSize = 16.sp, lineHeight = 24.sp),
                                    shape = RoundedCornerShape(20.dp),
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = GlassFill.copy(alpha = 0.06f),
                                        unfocusedContainerColor = GlassFill.copy(alpha = 0.04f),
                                        focusedIndicatorColor = AccentBlue.copy(alpha = 0.5f),
                                        unfocusedIndicatorColor = Color.Transparent,
                                        cursorColor = AccentBlue
                                    ),
                                    minLines = if (refs.any { it.length > 12 }) 3 else 1
                                )
                            }
                        }
                        if (!isExam && res == null) {
                            item {
                                GlassCard(
                                    Modifier.fillMaxWidth(), corner = 20.dp,
                                    onClick = {
                                        val r = AnswerGrader.grade(subjText, refs, strict)
                                        subjResult = r
                                        if (r.verdict != AnswerGrader.Verdict.NO_ANSWER) {
                                            revealed = true
                                            wasCorrect = r.isRight
                                            commit(r.isRight)
                                        }
                                    }
                                ) {
                                    Text(
                                        when {
                                            q.type != "subject" -> "核对答案与解析"
                                            refs.isEmpty() -> "查看参考答案"
                                            else -> "提交判分"
                                        },
                                        color = AccentBlue, fontSize = 16.sp, fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                    if (res != null) {
                        item { GradeResultCard(res) }
                    }
                    if (revealed && !isExam) {
                        item {
                            GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, baseAlpha = 0.05f) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Pill("参考答案", AccentGreen)
                                    if (refs.isEmpty()) {
                                        Spacer(Modifier.width(8.dp))
                                        Pill("本题未提供答案", AccentRed)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    when {
                                        refs.isNotEmpty() -> refs.joinToString(" ／ ")
                                        q.type == "single" -> "请对照解析自行核对"
                                        else -> "暂无参考标准答案，请对照解析自行核对"
                                    },
                                    color = TextPrimary, fontSize = 15.sp, lineHeight = 24.sp
                                )
                                if (!q.analysis.isNullOrBlank() && stripThinkTags(q.analysis).isNotBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    Pill("解析", AccentPurple)
                                    Spacer(Modifier.height(6.dp))
                                    QuestionRichText(stripThinkTags(q.analysis!!), baseFontSize = 14, lineH = 23, color = TextSecondary)
                                }
                            }
                        }
                        // 无标准答案（或判不了）时，保留自评
                        if (selfGraded == null && !recite && (res == null || res.verdict == AnswerGrader.Verdict.NO_ANSWER)) {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    GlassCard(
                                        Modifier.weight(1f), corner = 18.dp, baseAlpha = 0.10f,
                                        onClick = { selfGraded = true; commit(true) }
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TabIcon("check", active = true, size = 15.dp, tint = AccentGreen)
                                            Spacer(Modifier.width(6.dp))
                                            Text("我答对了", color = AccentGreen, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    GlassCard(
                                        Modifier.weight(1f), corner = 18.dp, baseAlpha = 0.10f,
                                        onClick = { selfGraded = false; commit(false) }
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TabIcon("cross", active = true, size = 15.dp, tint = AccentRed)
                                            Spacer(Modifier.width(6.dp))
                                            Text("我答错了", color = AccentRed, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isExam) {
                        item {
                            GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, baseAlpha = 0.05f) {
                                Text(
                                    if (q.type == "subject" && refs.isNotEmpty())
                                        "交卷后按当前判分档统一判分，结论和解析会出现在成绩单"
                                    else "交卷后显示参考答案与解析",
                                    color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp
                                )
                            }
                        }
                    }
                }
                // 自动判分解析（答题模式答后出现；背题直接显示；考试不显示）
                if (canAuto && revealed && !isExam) {
                    item {
                        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, baseAlpha = 0.05f) {
                            Pill(
                                when {
                                    recite -> "答案 ${q.answer}"
                                    wasCorrect -> "回答正确"
                                    else -> "回答错误"
                                },
                                if (recite) AccentBlue else if (wasCorrect) AccentGreen else AccentRed
                            )
                            Spacer(Modifier.height(8.dp))
                            if (!q.analysis.isNullOrBlank() && stripThinkTags(q.analysis).isNotBlank()) {
                                QuestionRichText(stripThinkTags(q.analysis!!), baseFontSize = 14, lineH = 23, color = TextSecondary)
                            } else {
                                Text("暂无解析", color = TextSecondary, fontSize = 14.sp)
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassBarButton("上一题", Modifier.weight(1f), enabled = idx > 0) { reset(idx - 1) }
            GlassBarButton(
                when {
                    isExam && idx == questions.size - 1 -> "交卷"
                    idx == questions.size - 1 -> "完成"
                    else -> "下一题"
                },
                Modifier.weight(1f)
            ) {
                when {
                    isExam && idx == questions.size - 1 -> {
                        // 交卷：客观题 + 主观题统一判分入库
                        var total = 0
                        var right = 0
                        questions.forEachIndexed { i, qq ->
                            if (qq.type == "single") {
                                if (!qq.answer.isNullOrBlank()) {
                                    total++
                                    val pick = examPicks[i]
                                    if (pick != null) {
                                        val ok = pick == qq.answer
                                        if (ok) right++
                                        Store.commit(qq.uid, ok, paperId)
                                    }
                                }
                            } else {
                                val refs2 = AnswerGrader.answersOf(qq.answer, qq.answers, qq.analysis)
                                if (refs2.isNotEmpty()) {
                                    total++
                                    val r = AnswerGrader.grade(
                                        examTexts[i].orEmpty(), refs2, Store.isStrict(qq.uid)
                                    )
                                    examGrades[i] = r
                                    if (r.isRight) right++
                                    Store.commit(qq.uid, r.isRight, paperId)
                                }
                            }
                        }
                        examTotal = total
                        examRight = right
                        AtomicIsland.end(context, "考试交卷完成")
                        examSubmitted = true
                        // 交卷 = 完整跑完，不是中断，清掉本模式的续做记录
                        PracticeProgress.clearMode(context, paperId, category, "exam")
                    }
                    idx == questions.size - 1 -> {
                        AtomicIsland.end(
                            context,
                            if (sessionTotal > 0) "完成！答对 $sessionRight / $sessionTotal 题" else "练习结束"
                        )
                        finished = true
                    }
                    else -> reset(idx + 1)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun OptionRow(o: OptionDto, state: OptState, onTap: () -> Unit) {
    val view = LocalView.current
    val (border, bg, textColor) = when (state) {
        OptState.Normal -> Triple(GlassFill.copy(0.16f), GlassFill.copy(0.05f), TextPrimary)
        OptState.Selected -> if (Pal.dark) Triple(
            GlassFill.copy(0.5f), GlassFill.copy(0.12f), TextPrimary
        ) else Triple(
            AccentBlue, AccentBlue.copy(0.12f), TextPrimary
        )
        OptState.Correct -> Triple(AccentGreen, AccentGreen.copy(0.16f), TextPrimary)
        OptState.Wrong -> Triple(AccentRed, AccentRed.copy(0.16f), TextPrimary)
    }
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .pointerInput(state) {
                detectTapGestures(
                    onPress = {
                        view.hapticTick()
                        tryAwaitRelease()
                    },
                    onTap = { onTap() }
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(34.dp)
                .height(34.dp)
                .clip(CircleShape)
                .background(border.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            Text(o.k, color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        SelectionContainer {
            QuestionRichText(o.t, baseFontSize = 15, lineH = 23, color = textColor)
        }
    }
}

/** 判分结果卡：结论 + 为什么 + 差异高亮 + 漏掉的要点 */
@Composable
private fun GradeResultCard(res: AnswerGrader.Result) {
    val (label, color) = when (res.verdict) {
        AnswerGrader.Verdict.CORRECT -> "✓ 正确" to AccentGreen
        AnswerGrader.Verdict.NEAR -> "≈ 近似正确" to AccentGold
        AnswerGrader.Verdict.PARTIAL -> "◐ 部分正确" to AccentGold
        AnswerGrader.Verdict.WRONG -> "✗ 错误" to AccentRed
        AnswerGrader.Verdict.NO_ANSWER -> "无标准答案" to AccentPurple
    }
    GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, baseAlpha = 0.06f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(label, color)
            Spacer(Modifier.width(8.dp))
            Pill(if (res.strict) "严格" else "宽松", TextSecondary)
        }
        Spacer(Modifier.height(8.dp))
        QuestionRichText(res.reason, baseFontSize = 14, lineH = 22, color = TextPrimary)
        if (res.verdict != AnswerGrader.Verdict.CORRECT) {
            if (res.userSpans.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("你写的", color = TextSecondary, fontSize = 11.sp)
                Spacer(Modifier.height(3.dp))
                Text(
                    spansStyled(res.userSpans, AccentRed),
                    color = TextPrimary, fontSize = 15.sp, lineHeight = 24.sp
                )
            }
            if (res.refSpans.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("参考答案", color = TextSecondary, fontSize = 11.sp)
                Spacer(Modifier.height(3.dp))
                Text(
                    spansStyled(res.refSpans, AccentGreen),
                    color = TextPrimary, fontSize = 15.sp, lineHeight = 24.sp
                )
            }
        }
        if (res.missing.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("还没写到的要点", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(3.dp))
            Text(res.missing.joinToString("；"), color = AccentGold, fontSize = 14.sp, lineHeight = 22.sp)
        }
    }
}

@Composable
private fun spansStyled(spans: List<AnswerGrader.Span>, missColor: Color): AnnotatedString =
    buildAnnotatedString {
        spans.forEach { s ->
            if (s.ok) append(s.text)
            else withStyle(SpanStyle(color = missColor, fontWeight = FontWeight.Medium)) { append(s.text) }
        }
    }

/**
 * 练习/考试结果头：环形进度 + 数字滚动 + 一句结论。
 * 两种结果页共用，保证「完成」和「成绩单」看起来是同一套系统。
 */
@Composable
private fun ResultHero(
    percent: Int,
    headline: String,
    detail: String,
    ringLabel: String
) {
    val target = (percent.coerceIn(0, 100)) / 100f
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        anim.animateTo(target, tween(880, easing = FastOutSlowInEasing))
    }
    // 进入时轻微上浮 + 淡入，替代原来直接「啪」一下出现
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(320)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 10 }
    ) {
        GlassCard(Modifier.fillMaxWidth(), innerPadding = 22.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 8.dp.toPx()
                        val r = size.minDimension / 2f - stroke / 2f
                        drawCircle(
                            color = GlassFill.copy(alpha = 0.10f),
                            radius = r,
                            style = Stroke(width = stroke)
                        )
                        if (anim.value > 0.001f) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    listOf(AccentBlue, AccentPurple, AccentBlue)
                                ),
                                startAngle = -90f,
                                sweepAngle = 360f * anim.value,
                                useCenter = false,
                                topLeft = Offset(stroke / 2f, stroke / 2f),
                                size = Size(size.width - stroke, size.height - stroke),
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${(anim.value * 100).roundToInt()}",
                            color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold
                        )
                        Text(ringLabel, color = TextSecondary, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(headline, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(detail, color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp)
                }
            }
        }
    }
}
