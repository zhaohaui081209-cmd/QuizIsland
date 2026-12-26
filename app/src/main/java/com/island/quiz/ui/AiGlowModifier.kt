package com.island.quiz.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.island.quiz.R

/**
 * 蓝心小V 同款「边缘流光」Modifier。
 *
 * 用法：深色底层背景 -> 应用 aiVoiceGlow -> 叠加上层 UI（岛灵、文字、按钮）。
 * 光效通过 drawWithCache + onDrawBehind 画在内容后面，本身不拦截任何触摸事件。
 *
 * - API 33+：加载 res/raw/ai_edge_glow.agsl 的 RuntimeShader，圆角矩形 SDF，
 *   中心完全透明，只有四边发光；幽蓝 #2673FF / 紫粉 #D926D9 沿边框流动。
 * - API < 33：降级为扫掠渐变多层描边（外淡内亮模拟高斯模糊），保证不崩溃。
 *
 * @param level 麦克风音量 0..1（用 lambda 传入，避免逐帧重组）
 * @param thinking true=识别/思考中，流光加速
 * @param glowWidth 光晕宽度（默认 44dp，对应方案里的 30~50px 模糊带）
 * @param cornerRadius 边框圆角（默认 26dp）
 * @param inset 边框相对屏幕边缘的内缩（默认 0，贴边发光）
 */
@Composable
fun Modifier.aiVoiceGlow(
    level: () -> Float = { 0f },
    thinking: Boolean = false,
    glowWidth: Dp = 44.dp,
    cornerRadius: Dp = 26.dp,
    inset: Dp = 0.dp,
    colorA: Color = Color(0xFF2673FF),   // 幽蓝
    colorB: Color = Color(0xFFD926D9)    // 紫粉
): Modifier {
    val density = LocalDensity.current
    val glowPx = with(density) { glowWidth.toPx() }
    val radiusPx = with(density) { cornerRadius.toPx() }
    val insetPx = with(density) { inset.toPx() }

    // ---- 降级方案（API < 33 或着色器加载失败）：扫掠渐变多层描边 ----
    val fallbackAnim = rememberInfiniteTransition(label = "aiGlowFallback")
    val phase by fallbackAnim.animateFloat(
        0f, 1f,
        infiniteRepeatable(
            tween(if (thinking) 2600 else 6000, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "phase"
    )
    val breathe by fallbackAnim.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "breathe"
    )
    val palette = remember(colorA, colorB) {
        // 幽蓝→紫粉→幽蓝 闭环 24 色（OKLab 插值不发灰）
        List(24) { i ->
            val seg = i / 24f * 2f
            val t = seg - seg.toInt()
            val (from, to) = if (seg < 1f) colorA to colorB else colorB to colorA
            OkLab.lerp(from, to, t)
        }
    }

    // ---- AGSL 路径（API 33+）----
    val context = LocalContext.current
    val shader = remember {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                val src = context.resources.openRawResource(R.raw.ai_edge_glow)
                    .bufferedReader().use { it.readText() }
                RuntimeShader(src)
            }.getOrNull()
        } else null
    }

    if (shader == null) {
        // 降级：多层扫掠渐变描边，光绕边框流动
        return this.drawWithCache {
            onDrawBehind {
                val w = size.width
                val h = size.height
                if (w < 1f || h < 1f) return@onDrawBehind
                val n = palette.size
                val shift = (phase * n).toInt() % n
                val colors = List(n) { palette[(it + shift) % n] }
                val brush = Brush.sweepGradient(colors, Offset(w / 2f, h / 2f))
                val energy = (0.72f + 0.28f * breathe) * (0.80f + 0.70f * level().coerceIn(0f, 1f))
                val pad = insetPx + 2.dp.toPx()
                val tl = Offset(pad, pad)
                val sz = Size(w - pad * 2f, h - pad * 2f)
                val cr = CornerRadius(radiusPx)
                drawRoundRect(brush = brush, topLeft = tl, size = sz, cornerRadius = cr,
                    style = Stroke(width = glowPx), alpha = (0.10f * energy).coerceIn(0f, 1f))
                drawRoundRect(brush = brush, topLeft = tl, size = sz, cornerRadius = cr,
                    style = Stroke(width = glowPx * 0.45f), alpha = (0.22f * energy).coerceIn(0f, 1f))
                drawRoundRect(brush = brush, topLeft = tl, size = sz, cornerRadius = cr,
                    style = Stroke(width = glowPx * 0.16f), alpha = (0.55f * energy).coerceIn(0f, 1f))
            }
        }
    }

    // 逐帧时间驱动（流动 + 呼吸都在着色器里按 uTime 计算）
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        while (true) {
            withFrameNanos { now ->
                if (start == 0L) start = now
                time = (now - start) / 1_000_000_000f
            }
        }
    }

    return this.drawWithCache {
        val brush = ShaderBrush(shader)
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w < 1f || h < 1f) return@onDrawBehind
            shader.setFloatUniform("uSize", w, h)
            shader.setFloatUniform("uTime", time)
            shader.setFloatUniform("uAmp", level().coerceIn(0f, 1f))
            shader.setFloatUniform("uMode", if (thinking) 1f else 0f)
            shader.setFloatUniform("uGlow", glowPx / h)
            shader.setFloatUniform("uRadius", radiusPx / h)
            shader.setFloatUniform("uInset", insetPx / h)
            shader.setFloatUniform("uColA", colorA.red, colorA.green, colorA.blue)
            shader.setFloatUniform("uColB", colorB.red, colorB.green, colorB.blue)
            drawRect(brush = brush)
        }
    }
}
