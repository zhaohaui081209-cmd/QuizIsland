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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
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

// ================= 天报 / 周报 =================
@Composable
fun ReportScreen(onBack: () -> Unit) {
    var seg by remember { mutableStateOf(0) } // 0=天报 1=周报
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("学情报告", onBack)
        Spacer(Modifier.height(14.dp))
        GlassSegmented(listOf("今日报告", "本周报告"), seg) { seg = it }
        Spacer(Modifier.height(14.dp))

        // Store.recentDays 返回「今天在前」（新→旧）；周报柱状图/正确率走势需旧→新时间轴，消费端统一反转
        val days = remember(seg) {
            if (seg == 0) Store.recentDays(1) else Store.recentDays(7).reversed()
        }
        val total = days.sumOf { it.total }
        val right = days.sumOf { it.right }
        val recite = days.sumOf { it.recite }
        val accuracy = if (total == 0) 0 else right * 100 / total

        if (seg == 0) {
            val d = days.first()
            // v1.15：连续学习天数（从今天往前数连续有记录的天数）
            val history = remember { Store.recentDays(365) } // 今天在前
            var streak = 0
            for (r in history) {
                if (r.total > 0 || r.recite > 0) streak++
                else if (streak == 0) continue // 今天还没练不打断，从昨天接着数
                else break
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatItem("${d.total}", "作答", Modifier.weight(1f))
                    StatItem("${d.right}", "答对", Modifier.weight(1f))
                    StatItem("${d.wrong}", "答错", Modifier.weight(1f))
                    StatItem("${d.recite}", "背题", Modifier.weight(1f))
                }
                if (streak > 0) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(AccentGreen.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                "连续学习 $streak 天",
                                color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (streak >= 7) "习惯已成，继续保持！" else "满 7 天就是习惯了",
                            color = TextSecondary, fontSize = 12.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f) {
                Text(
                    when {
                        d.total == 0 -> "今天还没有练习。哪怕做 5 道题，也能保持手感！"
                        accuracy >= 80 -> "今日正确率 $accuracy%，状态很好！错题记得去错题本消灭掉。"
                        accuracy >= 60 -> "今日正确率 $accuracy%，基本盘稳了，薄弱知识点再刷一轮。"
                        else -> "今日正确率 $accuracy%，正确率偏低，建议用背题模式过一遍相关知识点。"
                    },
                    color = TextSecondary, fontSize = 14.sp, lineHeight = 22.sp
                )
            }
        } else {
            GlassCard(Modifier.fillMaxWidth()) {
                Row {
                    StatItem("$total", "本周作答", Modifier.weight(1f))
                    StatItem("$right", "答对", Modifier.weight(1f))
                    StatItem("$recite", "背题浏览", Modifier.weight(1f))
                    StatItem("${if (total == 0) "—" else "$accuracy%"}", "正确率", Modifier.weight(1f), muted = total == 0)
                }
            }
            Spacer(Modifier.height(14.dp))
            // 7 天柱状图
            GlassCard(Modifier.fillMaxWidth()) {
                Text("每日答题量", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                val max = days.maxOf { it.total }.coerceAtLeast(1)
                // 高度预算：数值 12 + 间隙 4 + 柱体最高 94 + 间隙 6 + 日期 12 ≈ 128dp，
                // 容器给 152dp，柱体再高也不会被顶部裁掉，数值标签始终可见。
                Row(
                    Modifier.fillMaxWidth().height(152.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    days.forEach { d ->
                        val ratio = d.total.toFloat() / max
                        val barH = if (d.total == 0) 6.dp else 8.dp + (86f * ratio).dp
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                if (d.total > 0) "${d.total}" else "—",
                                color = if (d.total > 0) TextPrimary else TextSecondary.copy(alpha = 0.45f),
                                fontSize = 10.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                Modifier
                                    .width(20.dp)
                                    .height(barH)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (d.total == 0) Brush.verticalGradient(
                                            listOf(GlassFill.copy(alpha = 0.10f), GlassFill.copy(alpha = 0.05f))
                                        ) else Brush.verticalGradient(listOf(AccentBlue, AccentPurple))
                                    )
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(d.date.substring(5), color = TextSecondary, fontSize = 10.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            // v1.15：7 日正确率走势折线
            GlassCard(Modifier.fillMaxWidth()) {
                Text("正确率走势", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                val pts = days.mapNotNull { d ->
                    if (d.total > 0) d.right * 100f / d.total else null
                }
                if (pts.size >= 2) {
                    Canvas(
                        Modifier.fillMaxWidth().height(110.dp)
                    ) {
                        val lo = 0f; val hi = 100f
                        val stepX = size.width / (pts.size - 1).coerceAtLeast(1)
                        val yOf = { v: Float -> size.height * (1f - (v - lo) / (hi - lo)) }
                        // 折线
                        val path = androidx.compose.ui.graphics.Path()
                        pts.forEachIndexed { i, v ->
                            val x = stepX * i; val y = yOf(v)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        // 面积淡填充
                        val area = androidx.compose.ui.graphics.Path().apply {
                            addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close()
                        }
                        drawPath(area, Brush.verticalGradient(
                            listOf(AccentBlue.copy(alpha = 0.22f), AccentBlue.copy(alpha = 0.02f))
                        ))
                        drawPath(path, AccentBlue, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                        // 端点
                        pts.forEachIndexed { i, v ->
                            drawCircle(
                                if (i == pts.lastIndex) AccentPurple else AccentBlue,
                                radius = if (i == pts.lastIndex) 4.dp.toPx() else 2.5.dp.toPx(),
                                center = Offset(stepX * i, yOf(v))
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "最近 ${pts.size} 天有作答，最新正确率 ${pts.last().toInt()}%",
                        color = TextSecondary, fontSize = 11.sp
                    )
                } else {
                    Text("作答天数还太少，连上两天就能看到走势啦", color = TextSecondary, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            val activeDays = days.count { it.total > 0 || it.recite > 0 }
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f) {
                Text(
                    if (total == 0) "本周还没有练习记录，从今天开始吧！"
                    else "本周练习 $activeDays 天，共作答 $total 题${if (recite > 0) "，背题 $recite 道次" else ""}。" +
                            if (accuracy >= 80) "继续保持！" else "坚持下去，正确率会稳步提升。",
                    color = TextSecondary, fontSize = 14.sp, lineHeight = 22.sp
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ================= 我的 Tab =================
/** 头像 Bitmap → data URL（压到 512 以内，控制云端体积） */

