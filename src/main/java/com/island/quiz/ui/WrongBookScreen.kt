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

// ================= 错题本（筛选 + 搜索 + 导出） =================
@Composable
fun WrongBookScreen(onBack: () -> Unit, onRedoAll: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { refresh++ }
        Store.addListener(l)
        onDispose { Store.removeListener(l) }
    }
    val wrong = remember(refresh) { Store.wrongUids().mapNotNull { Store.findQuestion(it) } }
    var query by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("全部") }

    val cats = remember(wrong) { listOf("全部") + wrong.map { it.category }.distinct() }
    val filtered = remember(wrong, query, cat) {
        wrong.filter { q ->
            (cat == "全部" || q.category == cat) &&
                    (query.isBlank() || q.stem.contains(query.trim()) || q.options.any { it.t.contains(query.trim()) })
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("错题本", onBack)
        Spacer(Modifier.height(14.dp))

        if (wrong.isEmpty()) {
            Spacer(Modifier.height(30.dp))
            EmptyState(
                "sparkle",
                "太棒了，暂无错题！",
                "去做几道题检验一下吧，\n错题会自动收录到这里。",
                tint = AccentGreen
            )
        } else {
            GlassSearchField(query, { query = it }, "搜索错题文字…")
            Spacer(Modifier.height(10.dp))
            FilterChips(cats, cat) { cat = it }
            Spacer(Modifier.height(12.dp))
            // 三个操作统一：等高（56dp）、等宽（weight 1f）、两层文案（主标题 + 副说明）
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionTile(
                    title = "重做错题",
                    // L16：重做走的是全量错题（Store.wrongUids），计数与实际范围保持一致，不按当前筛选显示
                    hint = "共 ${wrong.size} 题",
                    tint = AccentBlue,
                    modifier = Modifier.weight(1f),
                    onClick = onRedoAll
                )
                ActionTile(
                    title = "导出图片",
                    hint = "长图分享",
                    tint = AccentGreen,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        runCatching {
                            val uri = WrongExporter.exportImage(context, filtered)
                            if (uri != null) AppToast.show("已导出长图 → 下载/刷题岛")
                            else AppToast.show("导出失败")
                        }.onFailure { AppToast.show("导出失败：${it.message}") }
                    }
                )
                ActionTile(
                    title = "导出 Word",
                    hint = ".docx 文档",
                    tint = AccentPurple,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        runCatching {
                            val uri = WrongExporter.exportDocx(context, filtered)
                            if (uri != null) AppToast.show("已导出 Word → 下载/刷题岛")
                            else AppToast.show("导出失败")
                        }.onFailure { AppToast.show("导出失败：${it.message}") }
                    }
                )
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 40.dp)
            ) {
                items(filtered, key = { it.uid }) { q ->
                    GlassCard(
                        Modifier.fillMaxWidth(), corner = 20.dp,
                        onClick = { onRedoAll() },
                        onLongClick = {
                            Store.clearWrong(q.uid)
                            AppToast.show("已移出错题本")
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(q.category, AccentPurple)
                            Spacer(Modifier.width(8.dp))
                            Text(Store.paperTitleOf(q.uid), color = TextSecondary, fontSize = 11.sp, maxLines = 1)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            q.stem, color = TextPrimary, fontSize = 14.sp,
                            lineHeight = 21.sp, maxLines = 3
                        )
                    }
                }
            }
        }
    }
}

