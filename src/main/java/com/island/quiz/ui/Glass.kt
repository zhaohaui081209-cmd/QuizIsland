package com.island.quiz.ui

import androidx.compose.animation.core.Animatable
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ================= 全局设计 Tokens =================

/**
 * 可切换调色板：深色（X/Grok 高级黑）/ 浅色 两套。
 * 顶层颜色常量（TextPrimary 等）名字不变、内部代理到这里，
 * 因此全部现有调用点零改动，主题切换时 Compose 依靠 mutableStateOf 自动重组。
 */
object Pal {
    var textPrimary by mutableStateOf(Color(0xFFE7E9ED))
    var textSecondary by mutableStateOf(Color(0xFF9AA1AC))
    var accentBlue by mutableStateOf(Color(0xFF7DD3FC))
    var accentPurple by mutableStateOf(Color(0xFFA78BFA))
    var accentGreen by mutableStateOf(Color(0xFF4ADE80))
    var accentRed by mutableStateOf(Color(0xFFF87171))
    var accentGold by mutableStateOf(Color(0xFFFCD34D))

    /** 玻璃填充基色：深色主题在黑底上叠白色微光；浅色主题在白底上叠黑色微光 */
    var glassFill by mutableStateOf(Color.White)
    var glassShadow by mutableStateOf(Color(0x4D000000))

    /** 页面背景三段渐变 + 两团极光 */
    var bgTop by mutableStateOf(Color(0xFF0A0A0B))
    var bgMid by mutableStateOf(Color(0xFF111318))
    var glow1 by mutableStateOf(Color(0x1F7DD3FC))
    var glow2 by mutableStateOf(Color(0x1AA78BFA))
    var dockTop by mutableStateOf(Color(0x5916181D))
    var dockBottom by mutableStateOf(Color(0x52101216))
    /** 主按钮配色（X 风格实底按钮）：深色亮底黑字 / 浅色黑底白字 */
    var primaryBtnBg by mutableStateOf(Color(0xFFE7E9ED))
    var primaryBtnText by mutableStateOf(Color(0xFF0A0A0B))
    /** Toast / Loading 等浮层底色（深色=深玻璃，浅色=白玻璃） */
    var overlayTop by mutableStateOf(Color(0xE62A3757))
    var overlayBottom by mutableStateOf(Color(0xD81C2642))

    /** 切换调色板（深色 = X/Grok 高级黑，浅色 = 干净灰蓝白） */
    var dark by mutableStateOf(true)

    fun apply(darkTheme: Boolean) {
        dark = darkTheme
        if (darkTheme) {
            textPrimary = Color(0xFFE7E9ED)
            textSecondary = Color(0xFF9AA1AC)
            accentBlue = Color(0xFF7DD3FC)
            accentPurple = Color(0xFFA78BFA)
            accentGreen = Color(0xFF4ADE80)
            accentRed = Color(0xFFF87171)
            accentGold = Color(0xFFFCD34D)
            glassFill = Color.White
            glassShadow = Color(0x4D000000)
            // 底色不再贴纯黑：留一点承载面，柔影和高光才有落点，也少一层色带
            bgTop = Color(0xFF0E1116)
            bgMid = Color(0xFF151A21)
            glow1 = Color(0x1F7DD3FC)
            glow2 = Color(0x1AA78BFA)
            // v1.26 清透玻璃：透明度 30~35%（用户指定）
            dockTop = Color(0x5916181D)
            dockBottom = Color(0x52101216)
            overlayTop = Color(0xE62A3757)
            overlayBottom = Color(0xD81C2642)
            primaryBtnBg = Color(0xFFE7E9ED)
            primaryBtnText = Color(0xFF0A0A0B)
        } else {
            // 浅色＝"纸感"：中性冷灰底 + 纯白玻璃卡 + 发丝级描边，不用紫调
            textPrimary = Color(0xFF0F1729)
            textSecondary = Color(0xFF5B6472)
            accentBlue = Color(0xFF2563EB)
            accentPurple = Color(0xFF7C3AED)
            accentGreen = Color(0xFF0F8A5F)
            accentRed = Color(0xFFD92D20)
            accentGold = Color(0xFFB45309)
            glassFill = Color(0xFF0B1220)
            glassShadow = Color(0x1A0F172A)
            bgTop = Color(0xFFF5F6F8)
            bgMid = Color(0xFFF0F2F5)
            glow1 = Color.Transparent
            glow2 = Color.Transparent
            // v1.26 清透玻璃：浅色 30~35%
            dockTop = Color(0x5CFCFDFE)
            dockBottom = Color(0x56F7F8FA)
            overlayTop = Color(0xFBFFFFFF)
            overlayBottom = Color(0xF4F7FAFD)
            primaryBtnBg = Color(0xFF10203A)
            primaryBtnText = Color(0xFFFFFFFF)
        }
    }
}

val TextPrimary: Color get() = Pal.textPrimary
val TextSecondary: Color get() = Pal.textSecondary
val AccentBlue: Color get() = Pal.accentBlue
val AccentPurple: Color get() = Pal.accentPurple
val AccentGreen: Color get() = Pal.accentGreen
val AccentRed: Color get() = Pal.accentRed
val AccentGold: Color get() = Pal.accentGold
/** 玻璃填充基色：替代散落各处的 GlassFill.copy(alpha) */
val GlassFill: Color get() = Pal.glassFill

// 圆角规范：卡片 24 / 小按钮 16 / 胶囊 999
val CornerCard = 24.dp
val CornerButton = 16.dp
val CornerPill = 999.dp

// 玻璃描边 / 高光 / 阴影规范
val GlassBorderColor: Color get() = Pal.glassFill.copy(alpha = 0.15f)
val GlassShadow: Color get() = Pal.glassShadow

/** 全局导航缓动曲线（类 iOS EaseOutQuint，更丝滑） */
val EaseNav = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 主题模式存储：浅色 / 深色 / 跟随系统（默认），持久化在 quiz_settings。
 * ThemeStore.mode 为 Compose 可观察状态，设置页切换即时生效。
 */
object ThemeStore {
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_SYSTEM = "system"

    var mode by mutableStateOf(MODE_SYSTEM)
        private set

    fun init(ctx: android.content.Context) {
        val p = ctx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
        mode = p.getString("themeMode", MODE_SYSTEM) ?: MODE_SYSTEM
    }

    fun setMode(ctx: android.content.Context, m: String) {
        mode = m
        ctx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
            .edit().putString("themeMode", m).apply()
    }

    /** 解析实际主题：跟随系统时由系统深浅决定 */
    fun isDark(systemDark: Boolean): Boolean = when (mode) {
        MODE_DARK -> true
        MODE_LIGHT -> false
        else -> systemDark
    }
}

/** 主题入口：根据 ThemeStore + 系统深浅切换调色板，并联动状态栏图标颜色 */
@Composable
fun QuizTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val systemDark = (configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    val dark = ThemeStore.isDark(systemDark)
    androidx.compose.runtime.DisposableEffect(dark) {
        Pal.apply(dark)
        val window = (view.context as? android.app.Activity)?.window
        window?.let {
            val controller = androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
            controller.isAppearanceLightStatusBars = !dark
        }
        onDispose { }
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AccentBlue,
            secondary = AccentPurple,
            background = Pal.bgTop,
            surface = Pal.bgMid
        ),
        content = content
    )
}

/**
 * 抖色噪点层（dither）：
 * 深色低对比渐变在 8bit 面板上会出现一圈圈色带断层，观感像"杂色/乱码"。
 * 叠一层约 3% 的随机明暗噪点，把断层打散成肉眼不可见的颗粒，渐变立刻变顺。
 * 用 128×128 的 BitmapShader 平铺（1:1 像素），只生成一次，开销可忽略。
 */
@Composable
fun DitherNoise(alpha: Float = 0.035f, modifier: Modifier = Modifier.fillMaxSize()) {
    val brush = remember(alpha) {
        val n = 128
        val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(20261105L)
        val a = (255 * alpha).toInt().coerceIn(1, 255)
        val light = android.graphics.Color.argb(a, 255, 255, 255)
        val dark = android.graphics.Color.argb((a * 1.3f).toInt().coerceIn(1, 255), 0, 0, 0)
        for (y in 0 until n) {
            for (x in 0 until n) {
                val v = rnd.nextInt(100)
                bmp.setPixel(x, y, when {
                    v < 5 -> light
                    v < 10 -> dark
                    else -> 0
                })
            }
        }
        androidx.compose.ui.graphics.ShaderBrush(
            android.graphics.BitmapShader(
                bmp,
                android.graphics.Shader.TileMode.REPEAT,
                android.graphics.Shader.TileMode.REPEAT
            )
        )
    }
    Box(modifier.background(brush))
}

/** 渐变背景：深色为高级黑极光；浅色为干净灰蓝，两团微光弱化 */
@Composable
fun AuroraBackground(content: @Composable () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val c1 = with(density) { Offset((-60).dp.toPx(), (-80).dp.toPx()) }
    val r1 = with(density) { 340.dp.toPx() }
    val c2 = with(density) { Offset(380.dp.toPx(), 720.dp.toPx()) }
    val r2 = with(density) { 380.dp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Pal.bgTop, Pal.bgMid, Pal.bgTop)
                )
            )
    ) {
        // 用户自定义背景：铺在渐变之上、玻璃之下，压一层半透明底色保证文字可读
        val bgCtx = androidx.compose.ui.platform.LocalContext.current
        val bgVer = Personalize.version
        val hasCustom = remember(bgVer) { Personalize.customBgEnabled(bgCtx) }
        if (hasCustom) {
            CustomBackgroundLayer()
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Pal.bgTop.copy(alpha = if (Pal.dark) 0.72f else 0.62f))
            )
        }
        // 深色保留克制的极光；浅色使用接近纯色的纸面，避免白雾状光斑包住内容。
        if (Pal.dark) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(Pal.glow1, Color.Transparent), c1, r1
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(Pal.glow2, Color.Transparent), c2, r2
                        )
                    )
            )
        }
        // 抗色带：浅色降低噪点，避免纸面看起来脏。
        DitherNoise(if (Pal.dark) 0.038f else 0.008f)
        content()
    }
}

/**
 * 液态玻璃卡片（全局通用）：
 * - 按下 scale 0.97 + 高光微调，松手 spring 平滑恢复
 * - 内高光渐变模拟玻璃厚度（顶部受光、底部反光）
 * - 点击/长按带触觉反馈（受设置页 Haptic 总开关控制）
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = CornerCard,
    baseAlpha: Float = 0.07f,
    innerPadding: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val view = LocalView.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
        label = "glassScale"
    )
    val shape = RoundedCornerShape(corner)
    val dark = Pal.dark
    // 深色：白色薄膜叠在暗底上；浅色：纯白玻璃面 + 深色发丝边（白边在白底上根本看不见）
    val faceBrush = if (dark) {
        Brush.linearGradient(
            listOf(
                GlassFill.copy(alpha = baseAlpha + 0.045f),
                GlassFill.copy(alpha = baseAlpha * 0.45f)
            )
        )
    } else {
        // 浅色卡片使用近乎实底的纸面，不再叠加半透明白雾。
        Brush.linearGradient(
            listOf(Color(0xFFFCFDFE), Color(0xFFF8FAFC))
        )
    }
    val edgeBrush = if (dark) {
        Brush.linearGradient(
            listOf(GlassFill.copy(alpha = 0.28f), GlassFill.copy(alpha = 0.05f))
        )
    } else {
        Brush.linearGradient(
            listOf(Color(0x1C0F172A), Color(0x0A0F172A))
        )
    }
    val shadowColor = if (dark) GlassShadow else Color(0x0D0F172A)
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(
                if (dark) 16.dp else 0.dp, shape,
                spotColor = shadowColor, ambientColor = shadowColor
            )
            .clip(shape)
            .background(faceBrush)
            .border(1.dp, edgeBrush, shape)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.pointerInput(onClick, onLongClick) {
                        detectTapGestures(
                            onPress = {
                                pressed = true
                                view.hapticTick()
                                try { tryAwaitRelease() } finally { pressed = false }
                            },
                            onTap = { onClick?.invoke() },
                            onLongPress = {
                                view.hapticLong()
                                onLongClick?.invoke()
                            }
                        )
                    }
                } else Modifier
                )
    ) {
        // 玻璃厚度内高光：顶部受光、底部反光（浅色下不要底部压黑，否则卡片发脏）
        Box(
            Modifier
                .matchParentSize()
                .background(
                    if (dark) {
                        Brush.verticalGradient(
                            listOf(
                                GlassFill.copy(alpha = 0.07f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.08f)
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.18f),
                                Color.Transparent,
                                Color.Transparent
                            )
                        )
                    }
                )
        )
        // 按下高光微调（背景亮度增加）
        if (pressed) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(GlassFill.copy(0.08f), GlassFill.copy(0.03f))
                        )
                    )
            )
        }
        Column(Modifier.padding(innerPadding), content = content)
    }
}

/**
 * 浮层容器（Popover / 下拉面板专用）：
 * 比 GlassCard 更实——深色 94%+、浅色 97%+ 不透明度 + 顶部受光 + 噪点，
 * 目的是压住底下的列表文字，不再透出重影。玻璃质感仍保留（发丝边、内高光、柔和投影）。
 */
@Composable
fun GlassPopoverCard(
    modifier: Modifier = Modifier,
    corner: Dp = 20.dp,
    innerPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = Pal.dark
    val shape = RoundedCornerShape(corner)
    val shadow = if (dark) Color(0xD9000000) else Color(0x260F172A)
    Box(
        modifier
            .shadow(
                if (dark) 20.dp else 12.dp, shape,
                spotColor = shadow, ambientColor = shadow
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (dark) listOf(Color(0xF5161A22), Color(0xF011151A))
                    else listOf(Color(0xFBFFFFFF), Color(0xF8F7FAFD))
                )
            )
            .border(
                1.dp,
                if (dark) Brush.verticalGradient(
                    listOf(GlassFill.copy(alpha = 0.24f), GlassFill.copy(alpha = 0.07f))
                ) else Brush.verticalGradient(
                    listOf(Color(0x220F172A), Color(0x0C0F172A))
                ),
                shape
            )
    ) {
        // 顶部受光 + 底部极轻压暗，制造玻璃厚度（不透明度已很高，不会透字）
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        if (dark) listOf(
                            Color.White.copy(alpha = 0.07f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.10f)
                        )
                        else listOf(
                            Color.White.copy(alpha = 0.92f),
                            Color.Transparent,
                            Color.Transparent
                        )
                    )
                )
        )
        DitherNoise(if (dark) 0.018f else 0.010f, Modifier.matchParentSize())
        Column(Modifier.padding(innerPadding), content = content)
    }
}

/** 菜单大按钮：左侧微光玻璃 Icon + 右侧箭头；dimmed = 未上线置灰 */
@Composable
fun GlassMenuButton(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    tint: Color = AccentBlue,
    dimmed: Boolean = false,
    onClick: () -> Unit
) {
    val view = LocalView.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
        label = "menuScale"
    )
    val shape = RoundedCornerShape(CornerCard)
    val dark = Pal.dark
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (dimmed) 0.45f else 1f }
            .shadow(
                if (dark) 16.dp else 0.dp, shape,
                spotColor = if (dark) GlassShadow else Color(0x0D0F172A),
                ambientColor = if (dark) GlassShadow else Color(0x0D0F172A)
            )
            .clip(shape)
            .background(
                if (dark) Brush.linearGradient(
                    listOf(GlassFill.copy(alpha = 0.115f), GlassFill.copy(alpha = 0.035f))
                ) else Brush.linearGradient(
                    listOf(Color(0xFFFCFDFE), Color(0xFFF8FAFC))
                )
            )
            .border(
                1.dp,
                if (dark) Brush.linearGradient(
                    listOf(GlassFill.copy(alpha = 0.28f), GlassFill.copy(alpha = 0.05f))
                ) else Brush.linearGradient(
                    listOf(Color(0x1C0F172A), Color(0x0A0F172A))
                ),
                shape
            )
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        if (!dimmed) {
                            pressed = true
                            view.hapticTick()
                        }
                        try { tryAwaitRelease() } finally { pressed = false }
                    },
                    onTap = {
                        view.hapticTick()
                        onClick()
                    }
                )
            }
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(18.dp))
                .background(
                    if (dark) Brush.verticalGradient(
                        listOf(
                            GlassFill.copy(alpha = 0.07f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.08f)
                        )
                    ) else Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.18f),
                            Color.Transparent,
                            Color.Transparent
                        )
                    )
                )
        )
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                GlassGlowIcon(icon, tint)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title, color = TextPrimary, fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
            }
            TabIcon(
                "chevronRight", active = true, size = 18.dp,
                tint = TextSecondary.copy(alpha = 0.6f)
            )
        }
    }
}

/** 同色系微光玻璃 Icon 底座 */
@Composable
fun GlassGlowIcon(icon: String, tint: Color, size: Dp = 44.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(CornerButton))
            .background(
                Brush.linearGradient(listOf(tint.copy(alpha = 0.30f), tint.copy(alpha = 0.08f)))
            )
            .border(1.dp, tint.copy(alpha = 0.38f), RoundedCornerShape(CornerButton)),
        contentAlignment = Alignment.Center
    ) {
        TabIcon(icon, active = true, size = size * 0.5f, tint = tint)
    }
}

/** 小胶囊标签 */
@Composable
fun Pill(text: String, color: Color = AccentBlue) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(
            text, color = color, fontSize = 12.sp,
            style = LocalTextStyle.current
        )
    }
}

/** 底部操作按钮（供 Row 内使用） */
@Composable
fun RowScope.GlassBarButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val alpha = if (enabled) 1f else 0.4f
    GlassCard(
        modifier = modifier.graphicsLayer { this.alpha = alpha },
        corner = CornerButton,
        baseAlpha = 0.10f,
        innerPadding = 14.dp,
        onClick = if (enabled) onClick else null
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text, color = TextPrimary, fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, count: Int? = null) {
    // taste 签名节标题：竖色条 + SemiBold 标题 + tnum 计数
    Row(
        Modifier.padding(start = 6.dp, bottom = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AccentBlue)
        )
        Spacer(Modifier.width(8.dp))
        Text(text, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        count?.let {
            Spacer(Modifier.width(6.dp))
            Text(
                "· $it",
                color = TextSecondary, fontSize = 13.sp,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

/** 液态玻璃搜索框 */
@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String = "搜索题目关键词…",
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(GlassFill.copy(alpha = 0.07f))
            .border(1.dp, GlassFill.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TabIcon("search", active = true, size = 15.dp, tint = TextSecondary)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(hint, color = TextSecondary, fontSize = 14.sp)
            }
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(GlassFill.copy(alpha = 0.12f))
                    .clickable { onValueChange("") }
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                TabIcon("close", active = true, size = 12.dp, tint = TextSecondary)
            }
        }
    }
}

/** 液态玻璃分段切换（切换带触觉反馈） */
@Composable
fun GlassSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val view = LocalView.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(GlassFill.copy(alpha = 0.06f))
            .border(1.dp, GlassFill.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
            .padding(4.dp)
    ) {
        options.forEachIndexed { i, opt ->
            val active = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (active) Brush.linearGradient(
                            listOf(GlassFill.copy(alpha = 0.18f), GlassFill.copy(alpha = 0.08f))
                        ) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .clickable {
                        if (i != selected) {
                            view.hapticTick()
                            onSelect(i)
                        }
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    opt,
                    color = if (active) TextPrimary else TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

// ================= 底部导航 Dock =================

data class DockTab(val icon: String, val label: String)

/**
 * 液态玻璃底部 Dock：
 * - 持续玻璃底板（半透明渐变 + 高光描边 + 顶部内高光 + 外阴影）
 * - 选中态微光晕背景 + 上浮缩放动效
 * - 每次点击触发轻震（Haptic 总开关可控）
 */
@Composable
fun GlassDock(
    tabs: List<DockTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    haze: dev.chrisbanes.haze.HazeState? = null
) {
    val view = LocalView.current
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        val shape = RoundedCornerShape(32.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .shadow(
                    if (Pal.dark) 20.dp else 0.dp, shape,
                    spotColor = if (Pal.dark) Color(0x66000000) else Color(0x120F172A),
                    ambientColor = if (Pal.dark) Color(0x66000000) else Color(0x120F172A)
                )
                .clip(shape)
                // 测试：haze 2.3.0 轻模糊（旧 1.2.2 在 iQOO 闪退，2.x 待真机验证）
                .then(if (haze != null) Modifier.hazeEffect(haze) {
                    blurRadius = 12.dp
                    noiseFactor = 0.06f
                    backgroundColor = Pal.bgTop
                } else Modifier)
                .background(
                    Brush.verticalGradient(listOf(Pal.dockTop, Pal.dockBottom))
                )
                .border(
                    1.dp,
                    if (Pal.dark) {
                        Brush.verticalGradient(
                            listOf(GlassFill.copy(alpha = 0.40f), GlassFill.copy(alpha = 0.06f))
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(Color(0x240F172A), Color(0x0F0F172A))
                        )
                    },
                    shape
                )
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            // v1.26：删除顶部内高光层与噪点层（"垫底层"），玻璃只留胶囊本体+发丝描边
            // 果冻导航：滑块以带回弹弹簧滑向选中端（约 300ms），途中横向拉长成胶囊，终点回弹复原
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val segW = maxWidth / tabs.size
                val pos by animateFloatAsState(
                    targetValue = selected.toFloat(),
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
                    label = "dockJelly"
                )
                // 越偏离目标略微拉长，但幅度克制且用「宽度」而非 scaleX——
                // scaleX 会把圆角压平，选中块会从圆角方形变成椭圆/长条（用户反馈）
                // v1.22：横长胶囊（宽=格子-16dp、高40dp），不再接近正圆；左右各缩进 8dp 悬浮
                val inset = 6.dp
                val slideW = (segW - inset * 2) * (1f + 0.10f * kotlin.math.abs(pos - selected))
                // 滑动高亮（画在图标下层，替代原先每项的静态选中底色）
                // 形状保持圆角方形（20dp 圆角 / 52dp 高），与旧版选中底色一致
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = segW * pos + inset - (slideW - (segW - inset * 2)) / 2, y = (-9).dp)
                        .width(slideW)
                        // v1.29：36dp 横长胶囊（同 dock 容器形状语言），只贴身包裹图标，文字留在胶囊下方
                        .height(36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (Pal.dark) Brush.verticalGradient(
                                listOf(
                                    GlassFill.copy(alpha = 0.16f),
                                    GlassFill.copy(alpha = 0.05f)
                                )
                            ) else Brush.verticalGradient(
                                listOf(
                                    Color(0xFF0F172A).copy(alpha = 0.055f),
                                    Color(0xFF0F172A).copy(alpha = 0.025f)
                                )
                            )
                        )
                )
                Row(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { i, tab ->
                    val active = i == selected
                    // 选中瞬间：图标弹性放大回弹（pop 动画）
                    val bounce = remember { Animatable(1f) }
                    LaunchedEffect(active) {
                        if (active) {
                            bounce.snapTo(1.2f)
                            bounce.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 480f))
                        } else {
                            bounce.snapTo(1f)
                        }
                    }
                    val scale by animateFloatAsState(
                        if (active) 1f else 0.90f,
                        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                        label = "dock$i"
                    )
                    // 高亮收进黑色 dock 背景内：去掉越界上抬、左右留 4dp 内边距、
                    // 圆角 20（小于容器 32），保证白色高亮完全落在容器圆角内
                    // （选中底色已上移为果冻滑动滑块，见上方 BoxWithConstraints）
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                            .graphicsLayer {
                                scaleX = scale; scaleY = scale
                            }
                            .clickable {
                                if (i != selected) {
                                    view.hapticTick()
                                    onSelect(i)
                                }
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.graphicsLayer {
                                scaleX = bounce.value; scaleY = bounce.value
                            },
                            contentAlignment = Alignment.Center
                        ) {
                            // v1.20：去掉圆形光晕（球感别扭），选中态由胶囊滑块+图标着色表达
                            TabIcon(tab.icon, active, size = 26.dp)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            tab.label, fontSize = 11.sp,
                            color = if (active) TextPrimary else TextSecondary,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
                }
            }
        }
    }
}

// ================= 统一风格线性图标（Canvas 自绘，无图标库依赖） =================

/**
 * 统一细线图标：active 时高亮为主题色。
 * kind: pencil | pie | compass | person | search | book | chart | puzzle |
 *       sparkle | gear | wifi | api | vibrate | star | trash | image | doc | eye | eyeOff
 */
@Composable
fun TabIcon(kind: String, active: Boolean, size: Dp = 22.dp, tint: Color? = null) {
    val color = tint ?: if (active) AccentBlue else TextSecondary
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        // 统一由 AppIcons 绘制：24 网格、2 单位线宽、圆头圆角，见 AppIcons 文件头规范
        AppIcons.draw(this, kind, color)
    }
}

/** 水平筛选 chips（切换带触觉反馈） */
@Composable
fun FilterChips(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    val view = LocalView.current
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(options.size) { i ->
            val opt = options[i]
            val active = opt == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (active) AccentBlue.copy(alpha = 0.20f)
                        else GlassFill.copy(alpha = 0.06f)
                    )
                    .border(
                        1.dp,
                        if (active) AccentBlue.copy(alpha = 0.45f) else GlassFill.copy(alpha = 0.12f),
                        RoundedCornerShape(50)
                    )
                    .clickable {
                        if (!active) {
                            view.hapticTick()
                            onSelect(opt)
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    opt,
                    color = if (active) AccentBlue else TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
    }
}

// ================= 果冻分段切换（公共，登录页/分析页共用） =================

/**
 * 果冻分段切换：选中滑块以带回弹弹簧（约 350ms）滑向选中端，
 * 滑动途中按偏离量横向拉长成胶囊形，到达终点回弹复原为椭圆。
 * 「拉长」必须用宽度增长实现——graphicsLayer scaleX 会把圆角压平成长方形（v1.13 教训）。
 */
@Composable
fun JellySegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val view = LocalView.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(GlassFill.copy(alpha = 0.06f))
            .border(1.dp, GlassFill.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
            .padding(4.dp)
    ) {
        val segW = maxWidth / options.size
        // 弹簧位置：低阻尼带过冲，滑块先冲过头再弹回
        val pos by animateFloatAsState(
            targetValue = selected.toFloat(),
            animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f),
            label = "jellyPos"
        )
        // 越偏离目标拉得越长：静止=椭圆，途中≈胶囊，过冲时同样拉伸
        // v1.16：拉伸幅度收窄且限制滑块不出容器（避免被 22dp 容器直角裁切成方块）
        val stretchRaw = segW * (1f + 0.30f * kotlin.math.abs(pos - selected))
        val stretchW = stretchRaw.coerceAtMost(maxWidth)
        val rawX = segW * pos - (stretchW - segW) / 2
        val slideX = rawX.coerceIn(0.dp, (maxWidth - stretchW).coerceAtLeast(0.dp))
        // 选中滑块（画在文字下层）
        Box(
            Modifier
                .offset(x = slideX)
                .width(stretchW)
                .height(40.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.linearGradient(
                        listOf(GlassFill.copy(alpha = 0.18f), GlassFill.copy(alpha = 0.08f))
                    )
                )
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, opt ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clickable {
                            if (i != selected) {
                                view.hapticTick()
                                onSelect(i)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        opt,
                        color = if (i == selected) TextPrimary else TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}
