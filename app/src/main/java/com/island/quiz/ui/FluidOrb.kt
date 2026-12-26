package com.island.quiz.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** 光效状态：聆听 / 处理中 */
enum class OrbMode { LISTENING, THINKING }

/**
 * 有机流体光效（Canvas 实现，非扩散圆环）。
 *
 * 做法：
 * - 5 团「膜」沿缓慢公转的轨道运动，半径带正弦扰动 → 边缘不规则、像流体
 * - 每团用「中心色 → 全透明」的径向渐变绘制，边缘自然柔化（不依赖 API 31+ 的模糊）
 * - 颜色在 OKLab 空间插值（色相过渡不发灰），预生成 24 色调色板，逐帧只取不插值
 * - 聆听时整体尺度与亮度随麦克风 RMS 变化；处理中改为旋转收缩的粒子汇聚
 * - 待机呼吸由 9 秒超慢相位驱动，避免机械感
 */
@Composable
fun FluidOrb(
    modifier: Modifier = Modifier,
    level: Float = 0f,
    mode: OrbMode = OrbMode.LISTENING
) {
    val anim = rememberInfiniteTransition(label = "orb")
    // 主相位：控制膜的流动（9s 一轮，慢到像呼吸）
    val flow by anim.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "flow"
    )
    // 快速相位：处理中的粒子旋进
    val spin by anim.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    // 呼吸相位（独立，避免与流动同步后显得呆板）
    val breathe by anim.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Reverse),
        label = "breathe"
    )

    val dark = Pal.dark
    val palette = remember(dark) {
        buildOrbPalette(dark)
    }
    val lv = level.coerceIn(0f, 1f)

    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = size.minDimension
        val amp = if (mode == OrbMode.LISTENING) lv else 0.35f + 0.25f * sin(spin * 6.283f)

        // 1) 中心大膜：呼吸 + 音量驱动
        val coreR = base * (0.30f + 0.04f * sin(breathe * 6.283f) + 0.12f * amp)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    palette[3].copy(alpha = if (dark) 0.42f else 0.34f),
                    palette[6].copy(alpha = if (dark) 0.18f else 0.14f),
                    Color.Transparent
                ),
                center = Offset(cx, cy), radius = coreR * 1.5f
            ),
            radius = coreR * 1.5f, center = Offset(cx, cy)
        )

        // 2) 五团流动膜：公转 + 各自相位扰动，边缘互相咬合
        val blobs = 5
        for (i in 0 until blobs) {
            val ang = flow * 6.283f + i * 6.283f / blobs
            val wob = 0.5f + 0.5f * sin(ang * 2.0f + i * 1.7f)
            val orbit = base * (0.05f + 0.055f * wob) * (1f + 0.35f * amp)
            val px = cx + cos(ang) * orbit
            val py = cy + sin(ang) * orbit * 0.86f
            val r = base * (0.17f + 0.075f * wob) * (1f + 0.45f * amp)
            val c = palette[((i * 4 + (flow * 24f).toInt()) % palette.size + palette.size) % palette.size]
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(c.copy(alpha = if (dark) 0.50f else 0.40f), c.copy(alpha = 0f)),
                    center = Offset(px, py), radius = r * 1.9f
                ),
                radius = r * 1.9f, center = Offset(px, py)
            )
        }

        // 3) 处理中：内部旋转的能量弧（替代原来乱飞的小圆点）
        if (mode == OrbMode.THINKING) {
            val rings = 2
            for (i in 0 until rings) {
                val rr = base * (0.34f - i * 0.07f)
                val a0 = spin * 360f * (1f + i * 0.6f) + i * 120f
                val c = palette[(8 + i * 6) % palette.size]
                drawArc(
                    color = c.copy(alpha = if (dark) 0.55f else 0.45f),
                    startAngle = a0,
                    sweepAngle = 110f + 40f * sin(spin * 6.283f + i),
                    useCenter = false,
                    topLeft = Offset(cx - rr, cy - rr),
                    size = Size(rr * 2f, rr * 2f),
                    style = Stroke(width = base * 0.012f, cap = StrokeCap.Round)
                )
            }
        }
    }
}

/**
 * OKLab 插值调色板：在两到三个品牌色之间插值，色相过渡不发灰。
 * 预生成 24 个色值，逐帧只做取模索引，不做色彩空间运算。
 */
private fun buildOrbPalette(dark: Boolean): List<Color> {
    // 青 → 蓝 → 紫 → 品红：与 AGSL 版同一套蓝心小V 配色，OKLab 插值不发灰
    val a = if (dark) Color(0xFF22D3EE) else Color(0xFF06B6D4)   // 青
    val b = if (dark) Color(0xFF3B82F6) else Color(0xFF2563EB)   // 蓝
    val c = if (dark) Color(0xFF8B5CF6) else Color(0xFF7C3AED)   // 紫
    val d = if (dark) Color(0xFFEC4899) else Color(0xFFDB2777)   // 品红

    val stops = listOf(a, b, c, d, c)
    val out = ArrayList<Color>(24)
    for (i in 0 until 24) {
        val seg = i / 23f * (stops.size - 1)
        val idx = seg.toInt().coerceIn(0, stops.size - 2)
        val t = seg - idx
        // 提亮中间段，避免等亮度插值带来的灰感
        val mixed = OkLab.lerp(stops[idx], stops[idx + 1], t)
        out.add(OkLab.adjustChroma(mixed, 1.12f))
    }
    return out
}

/**
 * OKLab 色彩空间（Björn Ottosson 2020 提出的感知均匀色彩空间）的最小实现：
 * 仅做 sRGB ↔ OKLab 与线性插值，供光效混色使用。
 */
object OkLab {

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun linearToSrgb(c: Float): Float =
        if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f

    private fun cbrt(x: Float): Float = Math.cbrt(x.toDouble()).toFloat()

    fun toLab(color: Color): FloatArray {
        val r = srgbToLinear(color.red)
        val g = srgbToLinear(color.green)
        val b = srgbToLinear(color.blue)
        val l = 0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b
        val m = 0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b
        val s = 0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b
        val l_ = cbrt(l)
        val m_ = cbrt(m)
        val s_ = cbrt(s)
        return floatArrayOf(
            0.2104542553f * l_ + 0.7936177850f * m_ - 0.0040720468f * s_,
            1.9779984951f * l_ - 2.4285922050f * m_ + 0.4505937099f * s_,
            0.0259040371f * l_ + 0.7827717662f * m_ - 0.8086757660f * s_
        )
    }

    fun fromLab(lab: FloatArray): Color {
        val L = lab[0]
        val A = lab[1]
        val B = lab[2]
        val l_ = L + 0.3963377774f * A + 0.2158037573f * B
        val m_ = L - 0.1055613458f * A - 0.0638541728f * B
        val s_ = L - 0.0894841775f * A - 1.2914855480f * B
        val l = l_ * l_ * l_
        val m = m_ * m_ * m_
        val s = s_ * s_ * s_
        val r = +4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        val g = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        val b = -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
        return Color(
            linearToSrgb(r).coerceIn(0f, 1f),
            linearToSrgb(g).coerceIn(0f, 1f),
            linearToSrgb(b).coerceIn(0f, 1f)
        )
    }

    fun lerp(from: Color, to: Color, t: Float): Color {
        val a = toLab(from)
        val b = toLab(to)
        return fromLab(
            floatArrayOf(
                a[0] + (b[0] - a[0]) * t,
                a[1] + (b[1] - a[1]) * t,
                a[2] + (b[2] - a[2]) * t
            )
        )
    }

    /** 轻微提升彩度：OKLab 下的 a/b 分量等比放大，亮度不变 */
    fun adjustChroma(color: Color, factor: Float): Color {
        val lab = toLab(color)
        return fromLab(floatArrayOf(lab[0], lab[1] * factor, lab[2] * factor))
    }
}
