package com.island.quiz.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt
import com.island.quiz.CloudSync
import com.island.quiz.PairingManager
import com.island.quiz.WrongExporter
import com.island.quiz.data.DocxParser
import com.island.quiz.data.PaperDto
import com.island.quiz.data.QuestionDto
import com.island.quiz.data.QuestionParser
import com.island.quiz.data.Store
import com.island.quiz.data.cleanFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

// ================= 通用空状态（简约插画 + 引导文案，玻璃卡片包裹） =================

// ================= 分析 Tab（统计 + 搜索 + 报告入口在发现/我的） =================
@Composable
fun StatsTab() {
    var seg by remember { mutableStateOf(0) }
    var searchOn by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // v1.23：每次进入本页重新计算（旧版 remember 缓存导致刷题后进度不刷新）
    var st by remember { mutableStateOf(Store.stats()) }
    var today by remember { mutableStateOf(Store.recentDays(1).lastOrNull()) }
    LaunchedEffect(Unit) {
        st = Store.stats()
        today = Store.recentDays(1).lastOrNull()
    }
    // v1.16 骨架屏修复：只在确有掌握度数据时展示骨架屏；
    // 无数据时直接走空状态，不再出现「灰卡永久停留」
    val hasMastery = remember { Store.categoryStats().isNotEmpty() || Store.paperStats().isNotEmpty() }
    var loading by remember { mutableStateOf(hasMastery) }
    LaunchedEffect(Unit) {
        if (hasMastery) {
            delay(600)
            loading = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        BoxWithConstraints {
            // 只让搜索框宽度动，标题字号和行高保持恒定 —— 否则会同时触发布局重排，展开就卡
            val fieldW = (maxWidth - 116.dp).coerceAtLeast(112.dp)
            val fieldWidth by animateDpAsState(
                targetValue = if (searchOn) fieldW else 0.dp,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "searchWidth"
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("分析", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                // 搜索展开时收起副标题：不再被挤压换行/截断（用户反馈）
                AnimatedVisibility(
                    visible = !searchOn,
                    enter = fadeIn(tween(160)) + expandVertically(tween(160)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(160))
                ) {
                    Text("答题与错题的完整回顾", color = TextSecondary, fontSize = 13.sp, maxLines = 1)
                }
            }
            // 点图标 → 就地向右展开成长条搜索框（不换页、不常驻）
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .width(fieldWidth)
                    .height(44.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                if (fieldWidth > 8.dp) {
                    GlassSearchField(query, { query = it }, "搜题干 / 选项…")
                }
            }
            Spacer(Modifier.width(8.dp))
            GlassCard(
                corner = 16.dp, innerPadding = 10.dp,
                baseAlpha = if (searchOn) 0.14f else 0.08f,
                onClick = {
                    searchOn = !searchOn
                    if (!searchOn) query = ""
                }
            ) {
                TabIcon("search", active = searchOn, size = 18.dp)
            }
            }
        }
        Spacer(Modifier.height(18.dp))
        SectionTitle("整体掌握")

        // v1.14：正确率作为核心指标，答对/答错去掉；右侧配 iPhone 运动圆环式进度
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("累计答题", color = TextSecondary, fontSize = 12.sp)
                    Text(
                        "${st.attempts}",
                        color = TextPrimary, fontSize = 36.sp, fontWeight = FontWeight.Bold,
                        style = Taste.Tabular
                    )
                    Spacer(Modifier.height(18.dp))
                    Text("正确率", color = TextSecondary, fontSize = 12.sp)
                    // v1.16：空数据显示 0% 而不是 —（"—" 用等宽数字渲染像加载失败的横条）
                    Text(
                        "${(st.accuracy * 100).toInt()}%",
                        color = if (st.attempts == 0) TextSecondary else rateColor(st.accuracy),
                        fontSize = 36.sp, fontWeight = FontWeight.Bold,
                        style = Taste.Tabular
                    )
                }
                // v1.23：圆环语义改为「今日刷题进度」（今日题数 / 每日目标 20 条），正确率保持左侧数字
                // ——旧版圆环画正确率，和"刷了多少条"的直觉对不上（用户反馈）
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center) {
                        AccuracyRing(
                            fraction = if (today == null || (today?.total ?: 0) == 0) 0f
                                       else ((today?.total ?: 0).toFloat() / 20f).coerceAtMost(1f),
                            muted = (today?.total ?: 0) == 0,
                            label = "${today?.total ?: 0}"
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("今日 / 目标 20 条", color = TextSecondary, fontSize = 10.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SectionTitle("掌握度分析")

        // 果冻切换（与登录页/底部导航同体系，滑块用宽度增长，无长方形阴影）
        JellySegmented(listOf("按知识点", "按题库"), seg) { seg = it }
        Spacer(Modifier.height(14.dp))

        if (loading) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { SkeletonCard(height = 84.dp, corner = 20.dp) }
            }
        } else {
            when (seg) {
                0 -> StatBars(Store.categoryStats())
                1 -> StatBars(Store.paperStats())
            }
        }

        // 搜索结果（搜索框已内联到标题栏右侧）
        if (searchOn) {
            Spacer(Modifier.height(16.dp))
            val hits = remember(query) {
                if (query.isBlank()) emptyList()
                else Store.searchQuestions(query).take(30)
            }
            if (query.isNotBlank()) {
                Text("找到 ${hits.size} 道相关题目", color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
            }
            hits.forEach { q ->
                val r = Store.record(q.uid)
                QuestionResultCard(q, r.attempts, r.correct)
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(140.dp))
    }
}

// ================= 分析页内部组件 =================

/** 正确率颜色档位（与 StatBars 同规则）：≥80% 绿 / 60-80% 蓝 / <60% 红 */
private fun rateColor(rate: Float): Color = when {
    rate >= 0.8f -> AccentGreen
    rate >= 0.6f -> AccentBlue
    else -> Color(0xFFE06A6A)
}

/**
 * iPhone 运动圆环式正确率进度环：底环 + 按正确率着色的进度弧（圆头，
 * 首次进入从 0 动画到目标值），中心为 pie 图标。
 */
@Composable
private fun AccuracyRing(fraction: Float, muted: Boolean = false, modifier: Modifier = Modifier, label: String? = null) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(fraction) {
        progress.snapTo(0f)
        progress.animateTo(fraction, tween(900, easing = FastOutSlowInEasing))
    }
    val ringColor = if (muted) TextSecondary else rateColor(fraction)
    Canvas(modifier.size(104.dp)) {
        val stroke = 11.dp.toPx()
        val inset = stroke / 2f + 3.dp.toPx()
        val d = size.minDimension - inset * 2f
        // 底环
        drawArc(
            color = GlassFill.copy(alpha = 0.12f),
            startAngle = 0f, sweepAngle = 360f, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(d, d),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        // 进度弧：从正上方起笔
        if (fraction > 0f) {
            drawArc(
                color = ringColor,
                startAngle = -90f, sweepAngle = 360f * progress.value, useCenter = false,
                topLeft = Offset(inset, inset), size = Size(d, d),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        // v1.23：中心显示数字（今日题数），比图标更直白
        if (label != null) {
            drawContext.canvas.nativeCanvas.drawText(
                label,
                center.x,
                center.y + 8.dp.toPx() * 0.35f,
                android.graphics.Paint().apply {
                    textSize = 26.dp.toPx()
                    isAntiAlias = true
                    textAlign = android.graphics.Paint.Align.CENTER
                    color = (if (muted) TextSecondary else ringColor).toArgb()
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
            )
        }
    }
}

