package com.island.quiz.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/**
 * 统一图标系统 · 极简专业风（24×24 网格）
 *
 * 规范：
 * - 网格：24×24，绘图区 2..22，全部图形共用同一视觉重心（12,12）
 * - 线宽：1.5 单位（= 尺寸 × 1/16），全系统唯一线宽，不按图标微调
 * - 端点：Round Cap；折角：Miter 直角；仅方块类允许 2 单位微圆角
 * - 填充：只描边。例外为「点」（r ≤ 1.3）与 starFill
 * - 颜色：单色。组件内取主题 tint（白系），不叠加发光/渐变/投影
 * - 负空间：滑轨等线条在圆点处断开，靠留白分隔
 *
 * 尺寸换算（描边宽度）：15dp→0.94dp、18dp→1.13dp、22dp→1.38dp、34dp→2.13dp
 */
object AppIcons {

    private const val GRID = 24f
    private const val STROKE = 1.5f

    private class Poly(val pts: FloatArray, val close: Boolean = false)

    private class Icon(
        val lines: List<FloatArray> = emptyList(),
        val polys: List<Poly> = emptyList(),
        val circles: List<FloatArray> = emptyList(),
        val arcs: List<FloatArray> = emptyList(),
        val rects: List<FloatArray> = emptyList(),
        val dots: List<FloatArray> = emptyList(),
        val fillPolys: List<Poly> = emptyList()
    )

    private fun l(x1: Float, y1: Float, x2: Float, y2: Float) = floatArrayOf(x1, y1, x2, y2)
    private fun c(cx: Float, cy: Float, r: Float) = floatArrayOf(cx, cy, r)
    private fun a(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) =
        floatArrayOf(cx, cy, r, start, sweep)
    private fun rr(x: Float, y: Float, w: Float, h: Float, rad: Float) =
        floatArrayOf(x, y, w, h, rad)
    private fun p(close: Boolean = false, vararg pts: Float) = Poly(pts, close)

    /** 五角星：外 R / 内 r，正上方起笔，五个角均为尖角 */
    private fun starPts(cx: Float, cy: Float, big: Float, small: Float): FloatArray {
        val out = FloatArray(20)
        for (i in 0 until 10) {
            val ang = Math.toRadians((i * 36 - 90).toDouble())
            val rad = if (i % 2 == 0) big else small
            out[i * 2] = (cx + rad * cos(ang)).toFloat()
            out[i * 2 + 1] = (cy + rad * sin(ang)).toFloat()
        }
        return out
    }

    private val ICONS: Map<String, Icon> = mapOf(

        // ============ 导航 ============
        // 铅笔：45° 本体 + 平切笔头，五边形收口
        "pencil" to Icon(
            polys = listOf(
                p(true, 4f, 20f, 4.9f, 16.1f, 16.1f, 4.9f, 19.1f, 7.9f, 7.9f, 19.1f)
            )
        ),
        // 饼图：3/4 圆 + 两条正交半径
        "pie" to Icon(
            arcs = listOf(a(12f, 12f, 8.6f, -90f, 270f)),
            lines = listOf(l(12f, 12f, 12f, 3.4f), l(12f, 12f, 20.6f, 12f))
        ),
        // 罗盘：细圆 + 45° 指针
        "compass" to Icon(
            circles = listOf(c(12f, 12f, 8.6f)),
            polys = listOf(p(true, 15f, 9f, 10.4f, 10.6f, 9f, 15f, 13.6f, 13.4f))
        ),
        // 人形：正圆头 + 半圆肩
        "person" to Icon(
            circles = listOf(c(12f, 7.8f, 3.6f)),
            arcs = listOf(a(12f, 20.4f, 6.2f, 180f, 180f))
        ),

        // ============ 功能 ============
        // 搜索：手柄从圆周外侧起笔，连接处收窄
        "search" to Icon(
            circles = listOf(c(10.8f, 10.8f, 6.8f)),
            lines = listOf(l(15.7f, 15.7f, 20.4f, 20.4f))
        ),
        // 学位帽：菱形帽面 + 右侧垂绳 + 绳端圆点（课程 Tab 用）
        "grad" to Icon(
            polys = listOf(
                p(true, 12f, 4.2f, 21.6f, 9f, 12f, 13.8f, 2.4f, 9f)
            ),
            lines = listOf(l(19.6f, 10.6f, 19.6f, 15.6f)),
            circles = listOf(c(19.6f, 16.8f, 1.15f))
        ),
        // 播放：细圆 + 实心三角
        "play" to Icon(
            circles = listOf(c(12f, 12f, 8.6f)),
            polys = listOf(p(true, 10f, 8.2f, 16.2f, 12f, 10f, 15.8f))
        ),
        "book" to Icon(
            polys = listOf(
                p(
                    true,
                    3.4f, 6f, 10f, 6f, 12f, 7.6f, 14f, 6f, 20.6f, 6f,
                    20.6f, 18f, 14f, 18f, 12f, 19.6f, 10f, 18f, 3.4f, 18f
                )
            )
        ),
        "chart" to Icon(
            lines = listOf(
                l(3.4f, 20.4f, 20.6f, 20.4f),
                l(6.6f, 20.4f, 6.6f, 13f),
                l(12f, 20.4f, 12f, 6.6f),
                l(17.4f, 20.4f, 17.4f, 15f)
            )
        ),
        // 插件：四个 2 单位微圆角方块（唯一允许的圆角类型）
        "puzzle" to Icon(
            rects = listOf(
                rr(4f, 4f, 6.6f, 6.6f, 2f),
                rr(13.4f, 4f, 6.6f, 6.6f, 2f),
                rr(4f, 13.4f, 6.6f, 6.6f, 2f),
                rr(13.4f, 13.4f, 6.6f, 6.6f, 2f)
            )
        ),
        "sparkle" to Icon(
            polys = listOf(
                p(
                    true,
                    12f, 2.8f, 14.2f, 9.8f, 21.2f, 12f, 14.2f, 14.2f,
                    12f, 21.2f, 9.8f, 14.2f, 2.8f, 12f, 9.8f, 9.8f
                )
            )
        ),
        // 设置：三根滑轨 + 圆点，滑轨在圆点处断开（负空间分隔）
        "gear" to Icon(
            lines = listOf(
                l(3.4f, 6.5f, 5.2f, 6.5f), l(10.9f, 6.5f, 20.6f, 6.5f),
                l(3.4f, 12f, 12.4f, 12f), l(18.1f, 12f, 20.6f, 12f),
                l(3.4f, 17.5f, 6.9f, 17.5f), l(12.6f, 17.5f, 20.6f, 17.5f)
            ),
            circles = listOf(c(8.05f, 6.5f, 2.15f), c(15.25f, 12f, 2.15f), c(9.75f, 17.5f, 2.15f))
        ),
        "wifi" to Icon(
            arcs = listOf(
                a(12f, 18.6f, 8.6f, 225f, 90f),
                a(12f, 18.6f, 5.2f, 225f, 90f)
            ),
            dots = listOf(c(12f, 19.1f, 1.2f))
        ),
        // 代码：括号 45° 收口，斜杠严格 45°
        "api" to Icon(
            polys = listOf(
                p(false, 8.6f, 7.6f, 4f, 12f, 8.6f, 16.4f),
                p(false, 15.4f, 7.6f, 20f, 12f, 15.4f, 16.4f)
            ),
            lines = listOf(l(15f, 8.5f, 9f, 14.5f))
        ),
        "vibrate" to Icon(
            rects = listOf(rr(9.4f, 4f, 5.2f, 16f, 2.2f)),
            lines = listOf(
                l(5.4f, 8.5f, 5.4f, 15.5f),
                l(2.8f, 10.5f, 2.8f, 13.5f),
                l(18.6f, 8.5f, 18.6f, 15.5f),
                l(21.2f, 10.5f, 21.2f, 13.5f)
            )
        ),
        "star" to Icon(polys = listOf(p(true, *starPts(12f, 12.3f, 9f, 4f)))),
        "starFill" to Icon(fillPolys = listOf(p(true, *starPts(12f, 12.3f, 9f, 4f)))),
        // 垃圾桶：梯形桶身 + 直提手，去掉圆润感
        "trash" to Icon(
            lines = listOf(
                l(4f, 6.6f, 20f, 6.6f),
                l(10.6f, 10f, 10.9f, 17f),
                l(13.4f, 10f, 13.1f, 17f)
            ),
            polys = listOf(
                p(false, 9.4f, 6.6f, 9.4f, 3.8f, 14.6f, 3.8f, 14.6f, 6.6f),
                p(false, 6.6f, 6.6f, 7.6f, 20.4f, 16.4f, 20.4f, 17.4f, 6.6f)
            )
        ),
        "image" to Icon(
            rects = listOf(rr(3.6f, 4.6f, 16.8f, 14.8f, 2f)),
            dots = listOf(c(8.6f, 9.4f, 1.2f)),
            polys = listOf(p(false, 4.2f, 18f, 9f, 13f, 12.6f, 16.6f, 16.4f, 12.8f, 19.8f, 16.2f))
        ),
        "doc" to Icon(
            polys = listOf(
                p(true, 6f, 3f, 14f, 3f, 19f, 8f, 19f, 21f, 5f, 21f),
                p(false, 14f, 3f, 14f, 8f, 19f, 8f)
            )
        ),

        // ============ 语音 / 输入 ============
        // 麦克风：窄胶囊 + 半圆拾音罩 + 细支架 + 短底座
        "mic" to Icon(
            rects = listOf(rr(9.6f, 3.6f, 4.8f, 9.6f, 2.4f)),
            arcs = listOf(a(12f, 12.6f, 5.4f, 0f, 180f)),
            lines = listOf(l(12f, 18f, 12f, 20.4f), l(9.4f, 20.4f, 14.6f, 20.4f))
        ),
        // 纸飞机：对称导航箭头，折角全部尖角
        "send" to Icon(
            polys = listOf(p(true, 12f, 2.8f, 20.4f, 20.4f, 12f, 16.4f, 3.6f, 20.4f))
        ),
        "close" to Icon(
            lines = listOf(l(5.5f, 5.5f, 18.5f, 18.5f), l(18.5f, 5.5f, 5.5f, 18.5f))
        ),
        "check" to Icon(
            polys = listOf(p(false, 4.4f, 12.4f, 9.6f, 17.6f, 19.6f, 6.4f))
        ),
        "cross" to Icon(
            lines = listOf(l(6.4f, 6.4f, 17.6f, 17.6f), l(17.6f, 6.4f, 6.4f, 17.6f))
        ),
        "chevronDown" to Icon(
            polys = listOf(p(false, 6.4f, 9.6f, 12f, 15.2f, 17.6f, 9.6f))
        ),
        "chevronUp" to Icon(
            polys = listOf(p(false, 6.4f, 14.4f, 12f, 8.8f, 17.6f, 14.4f))
        ),
        "chevronRight" to Icon(
            polys = listOf(p(false, 9.6f, 6.4f, 15.2f, 12f, 9.6f, 17.6f))
        ),
        "refresh" to Icon(
            arcs = listOf(a(12f, 12f, 7.8f, 40f, 285f)),
            polys = listOf(p(false, 19.4f, 3.2f, 19.4f, 8.4f, 14.2f, 8.4f))
        ),
        // 眼睛：上眼睑半圆弧 + 圆瞳孔（显示密码）
        "eye" to Icon(
            arcs = listOf(a(12f, 14.2f, 8.6f, 180f, 180f)),
            circles = listOf(c(12f, 12.2f, 2.9f))
        ),
        // 眼睛划线：同眼形 + 45° 斜杠（隐藏密码）
        "eyeOff" to Icon(
            arcs = listOf(a(12f, 14.2f, 8.6f, 180f, 180f)),
            circles = listOf(c(12f, 12.2f, 2.9f)),
            lines = listOf(l(5.6f, 4.8f, 18.6f, 19.6f))
        )
    )

    val names: List<String> get() = ICONS.keys.toList()

    fun draw(scope: DrawScope, name: String, color: Color) {
        val icon = ICONS[name] ?: ICONS["pencil"] ?: return
        val s = scope.size.minDimension / GRID
        val stroke = Stroke(
            width = STROKE * s,
            miter = 4f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Miter
        )

        icon.lines.forEach { v ->
            scope.drawLine(
                color,
                Offset(v[0] * s, v[1] * s),
                Offset(v[2] * s, v[3] * s),
                stroke.width,
                StrokeCap.Round
            )
        }

        icon.polys.forEach { poly ->
            scope.drawPath(polyPath(poly, s), color, style = stroke)
        }

        icon.circles.forEach { v ->
            scope.drawCircle(color, v[2] * s, Offset(v[0] * s, v[1] * s), style = stroke)
        }

        icon.arcs.forEach { v ->
            val r = v[2] * s
            scope.drawArc(
                color = color,
                startAngle = v[3],
                sweepAngle = v[4],
                useCenter = false,
                topLeft = Offset(v[0] * s - r, v[1] * s - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = stroke.width, cap = StrokeCap.Round)
            )
        }

        icon.rects.forEach { v ->
            scope.drawRoundRect(
                color = color,
                topLeft = Offset(v[0] * s, v[1] * s),
                size = Size(v[2] * s, v[3] * s),
                cornerRadius = CornerRadius(v[4] * s, v[4] * s),
                style = stroke
            )
        }

        icon.dots.forEach { v ->
            scope.drawCircle(color, v[2] * s, Offset(v[0] * s, v[1] * s), style = Fill)
        }

        icon.fillPolys.forEach { poly ->
            scope.drawPath(polyPath(poly, s), color, style = Fill)
        }
    }

    private fun polyPath(poly: Poly, s: Float): Path {
        val path = Path()
        var i = 0
        while (i * 2 < poly.pts.size) {
            val x = poly.pts[i * 2] * s
            val y = poly.pts[i * 2 + 1] * s
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            i++
        }
        if (poly.close) path.close()
        return path
    }
}
