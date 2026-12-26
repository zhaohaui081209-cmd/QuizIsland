package com.island.quiz.ui

// 题目图文混排：题干/选项里的 markdown 图链 ![..](url) 渲染成图片
// 加载失败显示占位小字可重试。图片 URL 域名限 zhaohuai.top（云端题库专用）。
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width

// ---------- 解析脏数据剥离（v1.81）----------
// 题源解析混入 <think>思维链：闭合的成对删除；未闭合且无 <answer> 的整段是
// 被截断的思考过程（无可读内容）视为空；真答案在 <answer> 标记之后。
fun stripThinkTags(s: String): String {
    if (!s.contains("<think>") && !s.contains("<answer>")) return s
    var t = s
    val ai = t.indexOf("<answer>")
    if (ai >= 0) t = t.substring(ai + "<answer>".length).replace("</answer>", "")
    t = t.replace(Regex("<think>[\\s\\S]*?</think>"), "").replace("</think>", "")
    if (t.contains("<think>")) t = ""
    return t.trim()
}


private val IMG_LINK = Regex("!\\[[^\\]]*]\\((https?://[^)]+)\\)")

/** 文本段再切出 LaTeX 公式段：核心逻辑在 com.island.quiz.tex（自研渲染器独立模块） */
fun splitTex(txt: String): List<Pair<String, Boolean>> = com.island.quiz.tex.splitTex(txt)

fun splitTextImages(text: String): List<Pair<String, String?>> {
    val out = mutableListOf<Pair<String, String?>>()
    var last = 0
    for (m in IMG_LINK.findAll(text)) {
        if (m.range.first > last) out += text.substring(last, m.range.first).trim('\n') to null
        out += "" to m.groupValues[1]
        last = m.range.last + 1
    }
    if (last < text.length) out += text.substring(last).trim('\n') to null
    return out.filter { it.first.isNotBlank() || it.second != null }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun QuestionRichText(text: String, modifier: Modifier = Modifier, baseFontSize: Int = 18, lineH: Int = 30, color: Color = TextPrimary) {
    val parts = splitTextImages(text)
    Column(modifier) {
        parts.forEach { (txt, url) ->
            if (url != null) {
                QuestionImage(url)
            } else {
                val segs = remember(txt) { splitTex(txt) }
                FlowRow {
                    segs.forEach { (seg, isTex) ->
                        if (isTex) {
                            com.island.quiz.tex.TexImage(seg, baseFontSize, color)
                        } else {
                            Text(
                                seg,
                                color = color,
                                fontSize = baseFontSize.sp, lineHeight = lineH.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionImage(url: String) {
    val ctx = LocalContext.current
    var gen by remember(url) { mutableIntStateOf(0) }
    var bmp by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var svgBytes by remember(url) { mutableStateOf<ByteArray?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    val n = url.substringAfterLast("/qimg/", "").substringBefore("?").takeIf { it.isNotBlank() }
        ?: url.substringAfter("n=", "").substringBefore("&")
    // 本地优先（私有格式 .qimg，兼容旧明文）；绝不联网取图。
    // remember(url, gen)：重组时不再重复做 3 次 File.exists()；gen 变化（重试）时才重新探测
    val local = if (n.isNotBlank() && url.contains("zhaohuai.top")) remember(url, gen) {
        val d = java.io.File(ctx.filesDir, "qbank-img")
        java.io.File(d, "$n.qsvg").takeIf { it.exists() }
            ?: java.io.File(d, "$n.qimg").takeIf { it.exists() }
            ?: java.io.File(d, n).takeIf { it.exists() }
    } else null
    var missReason by remember(url) { mutableStateOf("") }
    val proxied = url.replace("https://api.zhaohuai.top", "https://zhaohuai.top/api/authproxy")
        .replace("http://api.zhaohuai.top", "https://zhaohuai.top/api/authproxy")
        .let { if (!it.startsWith("https://zhaohuai.top/api/authproxy")) "https://zhaohuai.top/api/authproxy/qimg/$n" else it }
    // Chromium 通道（WebView fetch）：运营商按 TLS 指纹掐原生栈，只有 Chromium 能穿；
    // 抓原始字节落盘，不压缩不缩放；本地缓存命中则秒开。
    LaunchedEffect(url, gen) {
        bmp = null; svgBytes = null; failed = false; missReason = ""
        if (local == null) {
            failed = true
            missReason = "配图未随题库下载，请在「设置 → 下载题库+配图」完成后使用"
            return@LaunchedEffect
        }
        val bytes: ByteArray? = runCatching {
            val raw = local.readBytes()
            if (raw.size > 4 && raw[0] == 'Q'.code.toByte() && raw[1] == 'I'.code.toByte() && raw[2] == 'I'.code.toByte() && raw[3] == '1'.code.toByte()) {
                ByteArray(raw.size - 4) { i -> (raw[i + 4].toInt() xor 0x5A).toByte() }
            } else raw
        }.getOrNull()
        if (bytes != null) {
            val isSvg = bytes.size > 5 && String(bytes, 0, Math.min(100, bytes.size), Charsets.US_ASCII).contains("<svg")
            if (isSvg) {
                svgBytes = bytes
            } else {
                bmp = runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                if (bmp == null) { failed = true; missReason = "图片数据损坏，请重新下载配图" }
            }
        } else { failed = true; missReason = "本地图片读取失败" }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        when {
            svgBytes != null -> {
                val loader = remember(ctx) {
                    coil.ImageLoader.Builder(ctx).components { add(coil.decode.SvgDecoder.Factory()) }.build()
                }
                // 从 SVG 头部读固有尺寸，按屏幕密度点对点显示，最高 280dp——不再铺满拉伸
                val head = String(svgBytes!!, 0, Math.min(600, svgBytes!!.size), Charsets.US_ASCII)
                fun dim(re: Regex): Float? = re.find(head)?.groupValues?.get(1)?.trim()?.removeSuffix("px")?.toFloatOrNull()
                val vw = dim(Regex("width\\s*=\\s*\"([0-9.]+)\"")) ?: dim(Regex("viewBox\\s*=\\s*\"[\\d.]+\\s+[\\d.]+\\s+([\\d.]+)\\s+[\\d.]+\"")) ?: 400f
                val vh = dim(Regex("height\\s*=\\s*\"([0-9.]+)\"")) ?: dim(Regex("viewBox\\s*=\\s*\"[\\d.]+\\s+[\\d.]+\\s+[\\d.]+\\s+([\\d.]+)\"")) ?: 300f
                val density = androidx.compose.ui.platform.LocalDensity.current.density
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val natW = vw * density
                    val dispW = maxWidth.coerceAtMost((natW * 1.6f).dp)
                    val dispH = (dispW.value * vh / vw).dp.coerceAtMost(280.dp)
                    coil.compose.AsyncImage(
                        model = coil.request.ImageRequest.Builder(ctx)
                            .data(svgBytes!!).size(vw.toInt().coerceAtLeast(600), vh.toInt().coerceAtLeast(600))
                            .crossfade(false).build(),
                        imageLoader = loader,
                        contentDescription = "题图",
                        modifier = Modifier.width(dispW).height(dispH).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
            bmp != null -> Image(
                bitmap = (bmp as android.graphics.Bitmap).asImageBitmap(),
                contentDescription = "题图",
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.FillWidth
            )
            failed -> {
                // 图未下载/损坏：不摆占位框，直接不显示（有图才显示）
            }
            else -> {
                // 加载中也不摆骨架框，避免闪框
            }
        }
    }
}
