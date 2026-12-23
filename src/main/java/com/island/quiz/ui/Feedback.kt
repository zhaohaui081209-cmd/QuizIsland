package com.island.quiz.ui

import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ================= 触觉反馈（总开关可控） =================

/**
 * 全局触觉反馈：所有点击/长按统一走 [hapticTick] / [hapticLong]，
 * 设置页可通过 [setEnabled] 一键全局关闭（持久化到 quiz_settings）。
 */
object Haptics {
    var enabled by mutableStateOf(true)
        private set

    fun init(ctx: Context) {
        enabled = ctx.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE)
            .getBoolean("hapticsEnabled", true)
    }

    fun setEnabled(ctx: Context, v: Boolean) {
        enabled = v
        ctx.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE)
            .edit().putBoolean("hapticsEnabled", v).apply()
    }
}

/** 短促、干脆的轻震（Tab 切换 / 普通点击） */
fun View.hapticTick() {
    if (Haptics.enabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}

/** 深触觉（长按 / 删除确认等破坏性操作） */
fun View.hapticLong() {
    if (Haptics.enabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

// ================= 全局液态玻璃 Toast =================

object AppToast {
    var msg by mutableStateOf<String?>(null)
        private set
    var seq by mutableStateOf(0)
        private set

    fun show(text: String) {
        msg = text
        seq++
    }
}

/** 顶部悬浮玻璃 Toast：200ms 淡入淡出 + 轻微 Y 轴位移，2.3s 自动消失 */
@Composable
fun GlassToastHost() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(AppToast.seq) {
        if (AppToast.msg.isNullOrBlank()) return@LaunchedEffect
        visible = true
        delay(2300)
        visible = false
        delay(260)
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "toastAlpha")
    val y by animateDpAsState(if (visible) 0.dp else (-16).dp, tween(200), label = "toastY")
    val message = AppToast.msg
    if (alpha > 0.01f && message != null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Row(
                Modifier
                    .statusBarsPadding()
                    .padding(top = 16.dp)
                    .graphicsLayer { this.alpha = alpha; translationY = y.toPx() }
                    .shadow(
                        20.dp, RoundedCornerShape(999.dp),
                        spotColor = if (Pal.dark) Color(0x88000000) else Color(0x2E0F172A)
                    )
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.verticalGradient(listOf(Pal.overlayTop, Pal.overlayBottom))
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(
                            listOf(GlassFill.copy(0.35f), GlassFill.copy(0.08f))
                        ),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text(message, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3)
            }
        }
    }
}

// ================= 全局 Loading（解析中等） =================

object GlobalBusy {
    var text by mutableStateOf<String?>(null)
        private set

    fun show(t: String) { text = t }
    fun hide() { text = null }
}

@Composable
fun BusyIndicatorHost() {
    val t = GlobalBusy.text ?: return
    Box(
        Modifier
            .fillMaxSize()
            .background(if (Pal.dark) Color(0x52000000) else Color(0x140F172A)),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier
                .shadow(
                    24.dp, RoundedCornerShape(24.dp),
                    spotColor = if (Pal.dark) Color(0x88000000) else Color(0x2E0F172A)
                )
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Pal.overlayTop, Pal.overlayBottom)))
                .border(
                    1.dp,
                    Brush.verticalGradient(listOf(GlassFill.copy(0.32f), GlassFill.copy(0.08f))),
                    RoundedCornerShape(24.dp)
                )
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spinner(20.dp)
            Spacer(Modifier.size(12.dp))
            Text(t, color = TextPrimary, fontSize = 14.sp)
        }
    }
}

/** 玻璃质感旋转指示器 */
@Composable
fun Spinner(size: Dp = 18.dp, color: Color = AccentBlue) {
    val angle by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "angle"
    )
    Canvas(Modifier.size(size)) {
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = this.size.width * 0.11f, cap = StrokeCap.Round)
        )
    }
}

// ================= 液态玻璃弹窗 Overlay =================

/**
 * 应用内弹窗总线：替代系统 Dialog。
 * - 唤起时底层内容整体重度虚化（blur 30px）+ 亮度遮罩（非纯黑）
 * - 弹窗位于 GlassOverlayHost，随键盘弹出自动上移避让（imePadding）
 */
typealias OverlayContent = @Composable (dismiss: () -> Unit) -> Unit

object OverlayBus {
    val stack = mutableStateListOf<OverlayContent>()

    fun show(content: OverlayContent) { stack.add(content) }

    fun dismissTop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }
}

@Composable
fun GlassOverlayHost(content: @Composable () -> Unit) {
    val hasOverlay = OverlayBus.stack.isNotEmpty() || GlobalBusy.text != null
    val blurAmount by animateDpAsState(if (hasOverlay) 30.dp else 0.dp, tween(280), label = "ovBlur")
    val blurMod =
        if (Build.VERSION.SDK_INT >= 31 && blurAmount > 0.5.dp) Modifier.blur(blurAmount) else Modifier

    Box(Modifier.fillMaxSize()) {
        // 底层内容：弹窗出现时重度虚化
        Box(Modifier.fillMaxSize().then(blurMod)) { content() }

        // 遮罩：中等亮度，防死黑；吞掉穿透点击
        AnimatedVisibility(
            visible = hasOverlay,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(200))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x59000000))
                    .pointerInput(Unit) { detectTapGestures { } }
            )
        }

        // 弹窗主体：键盘弹出时整体上移避让
        if (OverlayBus.stack.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.Center
            ) {
                OverlayBus.stack.last().invoke { OverlayBus.dismissTop() }
            }
        }

        BusyIndicatorHost()
    }
}

/** 标准玻璃确认弹窗（配 OverlayBus.show 使用） */
@Composable
fun GlassConfirmCard(
    title: String,
    message: String,
    confirmText: String = "删除",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(Modifier.padding(horizontal = 20.dp)) {
        GlassCard(Modifier.fillMaxWidth(), corner = 26.dp, innerPadding = 22.dp) {
            Text(title, color = TextPrimary, fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(message, color = TextSecondary, fontSize = 14.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp,
                    baseAlpha = 0.05f, innerPadding = 0.dp, onClick = onDismiss
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text("取消", color = TextSecondary, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp,
                    innerPadding = 0.dp, onClick = { onConfirm(); onDismiss() }
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text(confirmText, color = AccentRed, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                    }
                }
            }
        }
    }
}

// ================= 骨架屏 =================

/** 微光扫过式骨架卡片，数据加载时占位 */
@Composable
fun SkeletonCard(height: Dp = 76.dp, corner: Dp = 24.dp) {
    val t by rememberInfiniteTransition(label = "sk").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "shimmer"
    )
    val x = t * 1400f - 400f
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    listOf(
                        GlassFill.copy(0.05f),
                        GlassFill.copy(0.13f),
                        GlassFill.copy(0.05f)
                    ),
                    start = Offset(x, 0f),
                    end = Offset(x + 500f, 300f)
                )
            )
            .border(1.dp, GlassFill.copy(0.06f), RoundedCornerShape(corner))
    )
}

// ================= iOS 边缘右滑返回 =================

/**
 * iOS 式边缘右滑返回：从屏幕右缘 32dp 内横向拖动，
 * 跟手位移，松手超过 1/3 宽度或快速滑出则返回，否则弹回。
 */
@Composable
fun SwipeBackBox(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = rememberCoroutineScope()
    var containerW by remember { mutableStateOf(1) }
    var offset by remember { mutableStateOf(0f) }
    var valid by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    fun settle(target: Float, pop: Boolean) {
        val start = offset
        if (start <= 0f) return
        scope.launch {
            val a = Animatable(start)
            a.animateTo(
                target,
                if (pop) tween(170, easing = EaseNav)
                else spring(dampingRatio = 0.75f, stiffness = 380f)
            )
            offset = 0f
            if (pop) {
                view.hapticTick()
                onBack()
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { containerW = it.width }
            .graphicsLayer { translationX = offset.coerceAtLeast(0f) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        val edge = containerW - with(density) { 32.dp.toPx() }
                        valid = start.x >= edge
                        if (valid) offset = 0f
                    },
                    onDragEnd = {
                        if (valid) {
                            if (offset > containerW * 0.34f) settle(containerW.toFloat(), pop = true)
                            else settle(0f, pop = false)
                        }
                        valid = false
                    },
                    onDragCancel = {
                        if (valid) settle(0f, pop = false)
                        valid = false
                    }
                ) { change, dragAmount ->
                    if (valid) {
                        change.consume()
                        offset = (offset + dragAmount).coerceAtLeast(0f)
                    }
                }
            }
    ) { content() }
}
