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

// ================= 发现 Tab（错题本 + 收藏） =================
@Composable
fun DiscoverTab(
    onOpenWrong: () -> Unit
) {
    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { refresh++ }
        Store.addListener(l)
        onDispose { Store.removeListener(l) }
    }
    val wrongCount = remember(refresh) { Store.wrongUids().size }
    val favCount = remember(refresh) { Store.favQuestions().size }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Text("发现", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("薄弱点都在这里", color = TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))

        // 错题本：左侧同色系微光玻璃 Icon + 右侧箭头
        GlassMenuButton(
            "错题本",
            if (wrongCount > 0) "还有 $wrongCount 道错题待消灭 · 支持筛选/搜索/导出" else "暂无错题，保持！",
            Modifier.fillMaxWidth(),
            icon = "book",
            tint = AccentRed,
            onClick = onOpenWrong
        )
        Spacer(Modifier.height(14.dp))

        // 收藏的题库（做题页 ☆ 收藏的题库在此集中展示，修复"收藏不显示"）
        val favPapers = remember(refresh) { Store.papers.filter { Store.isFavPaper(it.id) } }
        SectionTitle("收藏的题库（${favPapers.size}）")
        if (favPapers.isEmpty()) {
            EmptyState("star", "暂无收藏的题库", "做题页点右侧 ☆ 收藏题库，\n收藏的会置顶并出现在这里。", tint = AccentGold)
        } else {
            favPapers.forEach { p ->
                GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, innerPadding = 16.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill(if (Store.isBuiltin(p.id)) "内置" else "导入", AccentBlue)
                        Spacer(Modifier.weight(1f))
                        TabIcon("starFill", active = true, size = 14.dp, tint = AccentGold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(p.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    Text("总题量 ${p.questions.size} 题", color = TextSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        SectionTitle("收藏的题目（$favCount）")
        val favs = remember(refresh) { Store.favQuestions() }
        if (favs.isEmpty()) {
            EmptyState("star", "暂无收藏", "做题时点 ☆ 收藏题目，\n这里帮你集中复习。", tint = AccentGold)
        } else {
            favs.take(20).forEach { q ->
                GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, innerPadding = 16.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill(q.category, AccentPurple)
                        Spacer(Modifier.weight(1f))
                        TabIcon("starFill", active = true, size = 12.dp, tint = AccentGold)
                    }
                    Spacer(Modifier.height(6.dp))
                    com.island.quiz.tex.MathPreview(q.stem, maxH = 42, baseFontSize = 14, lineH = 21, color = TextPrimary)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(140.dp))
    }
}

