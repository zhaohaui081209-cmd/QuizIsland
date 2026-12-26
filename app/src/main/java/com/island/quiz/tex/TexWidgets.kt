package com.island.quiz.tex

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.dp

/** 公式段渲染为位图（随正文字号/颜色）；内核解不出时降级为无定界符文本 */
@Composable
fun TexImage(tex: String, baseFontSize: Int, color: Color) {
    val px = with(LocalDensity.current) { (baseFontSize * 1.35).dp.toPx() }.toInt()
    val bmp = remember(tex, px) {
        runCatching {
            val d = ru.noties.jlatexmath.JLatexMathDrawable.builder(tex)
                .textSize(px.toFloat())
                .color(color.toArgb())
                .build()
            val w = maxOf(d.intrinsicWidth, 1)
            val h = maxOf(d.intrinsicHeight, 1)
            val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, w, h)
            d.draw(android.graphics.Canvas(b))
            b.asImageBitmap()
        }.getOrNull()
    }
    if (bmp != null) {
        Image(bmp, contentDescription = "公式", modifier = Modifier.padding(horizontal = 2.dp))
    } else {
        Text(
            tex.replace(Regex("\\\\[a-zA-Z]+"), " ").replace(Regex("[{}]"), " ").replace(Regex("\\s+"), " ").trim(),
            color = color, fontSize = baseFontSize.sp
        )
    }
}

/** 富文本公式排版：文本段+公式段混排（供题干/选项/解析共用） */
@Composable
fun TexFlowText(txt: String, baseFontSize: Int, lineH: Int, color: Color) {
    val segs = remember(txt) { splitTex(txt) }
    FlowRow {
        segs.forEach { (seg, isTex) ->
            if (isTex) TexImage(seg, baseFontSize, color)
            else Text(seg, color = color, fontSize = baseFontSize.sp, lineHeight = lineH.sp)
        }
    }
}

/** 列表/卡片预览：高度受限的公式混排，超出裁剪 */
@Composable
fun MathPreview(txt: String, maxH: Int, baseFontSize: Int, lineH: Int, color: Color) {
    Box(Modifier.heightIn(max = maxH.dp)) {
        TexFlowText(txt, baseFontSize, lineH, color)
    }
}
