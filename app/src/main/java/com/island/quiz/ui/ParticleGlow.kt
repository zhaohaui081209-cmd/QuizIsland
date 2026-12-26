package com.island.quiz.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** 单个粒子的静态参数（固定种子初始化，位置/速度/相位稳定不跳动） */
private data class Particle(
    val edge: Int,        // 0顶 1底 2左 3右
    val along: Float,     // 沿边的位置 0..1
    val depth: Float,     // 离边距离（占光带宽度比例 0..1）
    val phase: Float,     // 上飘相位
    val speed: Float,     // 上飘速度
    val swayAmp: Float,   // 左右摇摆幅度（px）
    val swayFreq: Float,  // 摇摆频率
    val swayPhase: Float,
    val radiusDp: Float,  // 核心半径（dp，约 1~2px 视觉）
    val colorIdx: Int,
    val twinkle: Float    // 闪烁频率
)

/**
 * 粒子流光盘：叠加在 AGSL 边缘流光之上的一层细碎粒子（蓝心小V 的"漂浮发散"灵动感）。
 *
 * - 约 40 个细小粒子（核心约 1~2dp），沿屏幕四边的光带区域分布
 * - 行为：缓慢向上飘动 + 左右轻微摇摆 + 透明度忽明忽暗
 * - 上飘行程首尾用 sin(π) 包络淡出，循环回卷时不会"闪断"
 * - 每颗粒子叠一圈 3 倍半径的淡光晕，模拟微小发光
 * - 固定随机种子（42）：每次进入语音界面，粒子分布完全一致
 * - 只绘制、不拦截触摸
 */
@Composable
fun Modifier.particleGlow(
    count: Int = 40,
    band: androidx.compose.ui.unit.Dp = 110.dp,
    rise: androidx.compose.ui.unit.Dp = 90.dp,
    colors: List<Color> = listOf(Color(0xFF2673FF), Color(0xFFD926D9), Color.White)
): Modifier {
    val transition = rememberInfiniteTransition(label = "particleGlow")
    val time by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(8000, easing = LinearEasing), RepeatMode.Restart),
        label = "t"
    )

    val particles = remember(count) {
        val rnd = java.util.Random(42)
        List(count) {
            Particle(
                edge = rnd.nextInt(4),
                along = rnd.nextFloat(),
                depth = 0.15f + rnd.nextFloat() * 0.85f,
                phase = rnd.nextFloat(),
                speed = 0.6f + rnd.nextFloat() * 0.8f,
                swayAmp = 6f + rnd.nextFloat() * 14f,
                swayFreq = 1.5f + rnd.nextFloat() * 2f,
                swayPhase = rnd.nextFloat() * 6.283f,
                radiusDp = 0.8f + rnd.nextFloat() * 1.2f,
                colorIdx = rnd.nextInt(colors.size),
                twinkle = 2f + rnd.nextFloat() * 3f
            )
        }
    }

    return this.drawWithCache {
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w < 1f || h < 1f) return@onDrawBehind
            val band = band.toPx()   // 粒子分布的边缘带宽（与边缘流光同区）
            val rise = rise.toPx()   // 上飘行程

            for (p in particles) {
                val prog = (time * p.speed + p.phase) % 1f
                // 基准点：贴四边分布
                val base = when (p.edge) {
                    0 -> Offset(p.along * w, p.depth * band)
                    1 -> Offset(p.along * w, h - p.depth * band)
                    2 -> Offset(p.depth * band, p.along * h)
                    else -> Offset(w - p.depth * band, p.along * h)
                }
                val y = base.y - prog * rise
                val x = base.x + p.swayAmp * sin(time * 6.283f * p.swayFreq + p.swayPhase)

                // 透明度：行程首尾淡出 × 忽明忽暗
                val envelope = sin(prog * PI).toFloat()
                val tw = 0.55f + 0.45f * sin(time * 6.283f * p.twinkle + p.swayPhase * 2f)
                val alpha = (envelope * tw).coerceIn(0f, 1f)
                if (alpha <= 0.02f) continue

                val c = colors[p.colorIdx]
                val r = p.radiusDp.dp.toPx()
                val center = Offset(x, y)
                // 外圈微光 + 亮核
                drawCircle(c, radius = r * 3f, center = center, alpha = alpha * 0.25f)
                drawCircle(c, radius = r, center = center, alpha = alpha)
            }
        }
    }
}
