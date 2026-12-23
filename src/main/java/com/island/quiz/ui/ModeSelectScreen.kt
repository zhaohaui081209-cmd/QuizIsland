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

// ================= 模式选择（背题 / 考试） =================
@Composable
fun ModeSelectScreen(
    paperId: String,
    category: String,
    onBack: () -> Unit,
    onPick: (mode: String) -> Unit // recite | exam
) {
    val context = LocalContext.current
    val paper = remember(paperId) { Store.paperById(paperId) }
    val count = remember(paperId, category) {
        paper?.questions?.let { if (category == "全部") it.size else it.count { q -> q.category == category } } ?: 0
    }
    val title = if (category == "全部") paper?.title ?: "练习" else category

    // 中断记录状态：清除后立刻隐藏按钮文案
    var hasProgress by remember(paperId, category) { mutableStateOf(PracticeProgress.has(context, paperId, category)) }
    var clearConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(clearConfirm) {
        if (clearConfirm) {
            kotlinx.coroutines.delay(2500)
            clearConfirm = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassCard(corner = 16.dp, innerPadding = 10.dp, onClick = onBack) {
                Text("‹", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Text(
                title, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), maxLines = 1
            )
            // 清除中断记录（上次做到哪一题的续做进度）：点两次确认，防误触
            GlassCard(
                corner = 50.dp, innerPadding = 0.dp,
                baseAlpha = if (clearConfirm) 0.16f else 0.05f,
                onClick = {
                    if (!hasProgress) {
                        AppToast.show("当前没有中断记录")
                    } else if (!clearConfirm) {
                        clearConfirm = true
                        AppToast.show("再点一次确认清除")
                    } else {
                        PracticeProgress.clear(context, paperId, category)
                        hasProgress = false
                        clearConfirm = false
                        AppToast.show("已清除续做记录")
                    }
                }
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TabIcon(
                        "trash", active = true, size = 13.dp,
                        tint = if (clearConfirm) AccentRed else TextSecondary
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (clearConfirm) "确认清除" else "清除记录",
                        color = if (clearConfirm) AccentRed else TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("共 $count 题 · 选择练习模式", color = TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))

        GlassCard(Modifier.fillMaxWidth(), corner = 24.dp, innerPadding = 22.dp, onClick = { onPick("recite") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📖", fontSize = 30.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("背题模式", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "直接显示答案与详细解析，右上角可随时\n切换为答题模式（答一题给一题答案）",
                        color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp
                    )
                    val reciteHint = PracticeProgress.hint(context, paperId, category, "recite")
                    if (reciteHint.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("续做 · $reciteHint", color = AccentGreen, fontSize = 11.5.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth(), corner = 24.dp, innerPadding = 22.dp, onClick = { onPick("exam") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📝", fontSize = 30.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("考试模式", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "先作答全部题目，交卷后统一判分\n并逐题给出答案与解析",
                        color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp
                    )
                    val examHint = PracticeProgress.hint(context, paperId, category, "exam")
                    if (examHint.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("续做 · $examHint", color = AccentGreen, fontSize = 11.5.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(120.dp))
    }
}

