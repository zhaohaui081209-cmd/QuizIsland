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
import androidx.compose.runtime.mutableIntStateOf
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

@Composable
fun EmptyState(icon: String, title: String, hint: String, tint: Color = AccentBlue) {
    GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f, innerPadding = 28.dp) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.radialGradient(
                            listOf(tint.copy(alpha = 0.28f), tint.copy(alpha = 0.04f))
                        )
                    )
                    .border(1.dp, tint.copy(alpha = 0.30f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                TabIcon(icon, active = true, size = 34.dp, tint = tint)
            }
            Spacer(Modifier.height(14.dp))
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                hint, color = TextSecondary, fontSize = 13.sp,
                lineHeight = 20.sp, textAlign = TextAlign.Center
            )
        }
    }
}

/** 题库页顶部的小筛选胶囊（卷型 / 科目共用） */

@Composable
internal fun KindChip(label: String, active: Boolean, onClick: () -> Unit) {
    GlassCard(
        corner = 14.dp,
        innerPadding = 0.dp,
        baseAlpha = if (active) 0.20f else 0.07f,
        onClick = onClick
    ) {
        Text(
            label,
            color = if (active) AccentBlue else TextSecondary,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

// ================= 做题 Tab（题库） =================

/** 题库来源筛选（联网搜索暂未接入，先占位） */
internal enum class PaperSource(val label: String) {
    ALL("全部"), BUILTIN("系统内置"), IMPORTED("我导入的"), ONLINE("联网搜索")
}

internal enum class PaperSort(val label: String) {
    FAV("收藏优先"), SIZE("题量多→少"), NAME("名称")
}

@Composable
internal fun StatBars(rows: List<Triple<String, Int, Int>>) {
    if (rows.isEmpty()) {
        EmptyState(
            "chart",
            "还没有练习记录",
            "去「做题」页开始第一组练习吧，\n完成后这里会生成知识点掌握度分析。",
            tint = AccentBlue
        )
        return
    }
    rows.forEach { (name, attempts, correct) ->
        val frac = if (attempts == 0) 0f else correct.toFloat() / attempts
        // taste: colour spent on data——正确率决定颜色（≥80% 绿 / 60-80% 蓝 / <60% 红）
        val rateColor = when {
            frac >= 0.8f -> AccentGreen
            frac < 0.6f -> Color(0xFFE06A6A)
            else -> AccentBlue
        }
        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, innerPadding = 16.dp) {
            // v1.15：进度条从 0 生长到目标值（首帧进入时），数值文字保持静态
            val grow = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(frac) {
                grow.snapTo(0f)
                grow.animateTo(frac, androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), color = TextPrimary, fontSize = 15.sp, maxLines = 1)
                Text(
                    "$correct/$attempts",
                    color = TextSecondary, fontSize = 13.sp,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "${(frac * 100).toInt()}%",
                    color = rateColor, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(GlassFill.copy(alpha = 0.08f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(grow.value)
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(rateColor)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun QuestionResultCard(q: QuestionDto, attempts: Int, correct: Int) {
    var fav by remember(q.uid) { mutableStateOf(Store.isFav(q.uid)) }
    GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, innerPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(q.category, AccentPurple)
            Spacer(Modifier.width(8.dp))
            if (attempts > 0) {
                Pill("答对 $correct / $attempts", if (correct == attempts) AccentGreen else AccentRed)
            } else {
                Pill("未做过", TextSecondary)
            }
            Spacer(Modifier.weight(1f))
            GlassCard(corner = 14.dp, innerPadding = 6.dp, onClick = {
                Store.toggleFav(q.uid); fav = !fav
            }) {
                TabIcon(
                    if (fav) "starFill" else "star",
                    active = true, size = 14.dp,
                    tint = if (fav) AccentGold else TextSecondary
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        com.island.quiz.tex.MathPreview(q.stem, maxH = 63, baseFontSize = 14, lineH = 21, color = TextPrimary)
    }
}

@Composable
internal fun StatItem(value: String, label: String, modifier: Modifier = Modifier, muted: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // 统一字号 + 强制单行：放不下自动整体缩字号，绝不裁字（% 不会再被吞）
        var fs by androidx.compose.runtime.remember(value) {
            androidx.compose.runtime.mutableIntStateOf(22)
        }
        Text(
            value,
            color = if (muted) TextSecondary else TextPrimary,
            fontSize = fs.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            onTextLayout = { r ->
                if (r.hasVisualOverflow && fs > 12) {
                    fs -= 2
                }
            },
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(Taste.xs))
        // 标签也强制单行，超出缩字号（「待消灭错题」不再折行）
        var lfs by androidx.compose.runtime.remember(label) {
            androidx.compose.runtime.mutableIntStateOf(11)
        }
        Text(
            label,
            color = TextSecondary,
            fontSize = lfs.sp,
            letterSpacing = 0.5.sp,
            maxLines = 1,
            softWrap = false,
            onTextLayout = { r ->
                if (r.hasVisualOverflow && lfs > 8) {
                    lfs -= 1
                }
            }
        )
    }
}

internal fun bitmapToDataUrl(bmp: Bitmap, max: Int = 512, quality: Int = 82): String {
    val scale = minOf(1f, max.toFloat() / maxOf(bmp.width, bmp.height).toFloat())
    val w = (bmp.width * scale).toInt().coerceAtLeast(1)
    val h = (bmp.height * scale).toInt().coerceAtLeast(1)
    val out = java.io.ByteArrayOutputStream()
    Bitmap.createScaledBitmap(bmp, w, h, true)
        .compress(Bitmap.CompressFormat.JPEG, quality, out)
    return "data:image/jpeg;base64," +
            android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
}

/** data URL → Bitmap（云端资料回填用） */

internal fun dataUrlToBitmap(s: String): Bitmap? = runCatching {
    val b64 = s.substringAfter("base64,", s)
    val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()

@Composable
internal fun DisclaimerCard(onAgree: () -> Unit, onDismiss: () -> Unit) {
    Box(Modifier.padding(horizontal = 20.dp)) {
        GlassCard(Modifier.fillMaxWidth(), corner = 26.dp, innerPadding = 22.dp) {
            Text("免责协议", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(
                "1. API 接入功能允许连接外部服务（如在线题库、AI 解析等），数据发送行为将以明示方式告知。\n" +
                        "2. API Key 仅保存在本机（应用私有存储），不会写入代码或日志；请勿在他人设备上配置你的 Key。\n" +
                        "3. 开启即表示你已知悉并同意：因使用外部 API 产生的数据流量与内容风险由你自行承担。\n" +
                        "4. 你可以随时关闭该功能；关闭后不再向上游发起任何请求。",
                color = TextSecondary, fontSize = 13.sp, lineHeight = 21.sp
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp,
                    baseAlpha = 0.05f, innerPadding = 0.dp, onClick = onDismiss
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text("不同意", color = TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp,
                    innerPadding = 0.dp, onClick = onAgree
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text("已阅读并同意", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** 液态玻璃开关（thumb 弹簧滑动 + 轨道颜色渐变 + 触觉） */

@Composable
fun TopBar(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlassCard(corner = 16.dp, innerPadding = 10.dp, onClick = onBack) {
            Text("‹", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Text(title, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * 题库筛选浮层（Popover 内容）：紧凑垂直排列 + 2 列网格，宽度固定 250dp。
 * 不铺遮罩、不虚化，由承载它的 Popup 负责点击外部关闭。
 */



/** 主题感知的高不透明度浮层卡片：深色模式自动换深底（供弹窗/面板用，别再给 GlassCard 传高 alpha） */
@Composable
internal fun OverlayCard(
    modifier: Modifier = Modifier,
    corner: androidx.compose.ui.unit.Dp = 20.dp,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val dark = Pal.dark
    val bgc = if (dark) Color(0xFF1B212C).copy(alpha = 0.96f) else Color(0xFFFCFCFE).copy(alpha = 0.96f)
    val bd = if (dark) Color(0xFF39414F) else Color(0xFFE2E5EB)
    Column(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(bgc)
            .border(1.dp, bd, RoundedCornerShape(corner)),
        content = content
    )
}
