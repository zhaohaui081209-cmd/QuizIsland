package com.island.quiz.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** 内置文本小说书库：assets 的 novels_text 目录下为章节化文本 JSON（自定义格式，含轻量索引） */
object TextNovelLibrary {
    const val DIR = "novels_text"

    data class Info(val id: String, val title: String, val chapters: Int, val pages: Int)
    data class Chapter(val t: String, val p: List<String>)
    data class Novel(val id: String, val title: String, val chapters: List<Chapter>)

    private val cache = ConcurrentHashMap<String, Novel>()
    private val doubanFailed = ConcurrentHashMap<String, Long>()   // 会话内失败缓存

    /** 轻量索引（毫秒级）：assets/novels_text/index.json，首屏直接可用 */
    fun index(ctx: Context): List<Info> = runCatching {
        val j = org.json.JSONObject(ctx.assets.open("$DIR/index.json").bufferedReader().readText())
        val arr = j.getJSONArray("books")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Info(o.getString("id"), o.getString("title"), o.getInt("chapters"), o.getInt("pages"))
        }
    }.getOrDefault(emptyList())

    fun ids(ctx: Context): List<String> = index(ctx).map { it.id }

    fun coverFile(ctx: Context, id: String) =
        java.io.File(ctx.filesDir, "novels_text/${id}_cover.jpg").apply {
            parentFile?.mkdirs()   // ★关键：目录不存在时 FileOutputStream 抛异常（历代封面缺失根因）
        }

    fun load(ctx: Context, id: String): Novel? = runCatching {
        cache[id]?.let { return it }
        val j = org.json.JSONObject(ctx.assets.open("$DIR/$id.json").bufferedReader().readText())
        val arr = j.getJSONArray("chapters")
        val chs = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val ps = o.getJSONArray("p")
            Chapter(o.getString("t"), (0 until ps.length()).map { ps.getString(it) })
        }
        val nv = Novel(j.optString("id", id), j.getString("title"), chs)
        cache[id] = nv
        nv
    }.getOrNull()

    /** 信息列表 = 轻量索引（不再全量解析正文） */
    fun list(ctx: Context): List<Info> = index(ctx)

    fun titleOf(ctx: Context, id: String): String? = index(ctx).firstOrNull { it.id == id }?.title

    fun coverFileFor(ctx: Context, title: String): java.io.File =
        java.io.File(ctx.filesDir, "novels_text/${title}_cover.jpg")

    private fun doubanPrefs(ctx: Context) =
        ctx.getSharedPreferences("novel_covers", Context.MODE_PRIVATE)

    /** 每本书的搜索词（按优先级；与桌面端抓取词一致） */
    private val QUERIES = mapOf(
        "longzu0" to listOf("龙族前传 哀悼之翼", "龙族 哀悼之翼", "哀悼之翼 江南"),
        "longzu1" to listOf("龙族Ⅰ 火之晨曦", "龙族I 火之晨曦", "火之晨曦 江南"),
        "longzu2" to listOf("龙族Ⅱ 悼亡者之瞳", "龙族II 悼亡者之瞳", "悼亡者之瞳 江南"),
        "longzu3a" to listOf("龙族Ⅲ 黑月之潮 上", "龙族III 黑月之潮", "黑月之潮 江南"),
        "longzu3b" to listOf("龙族Ⅲ 黑月之潮 中", "黑月之潮 中"),
        "longzu3c" to listOf("龙族Ⅲ 黑月之潮 下", "黑月之潮 下"),
        "longzu4" to listOf("龙族Ⅳ 奥丁之渊", "龙族IV 奥丁之渊", "奥丁之渊 江南"),
        "pianpian" to listOf("偏偏宠爱 藤萝为枝", "偏偏宠爱 小说"),
        "sherlock" to listOf("福尔摩斯探案全集"),
        "yuhua" to listOf("余华作品集", "余华 活着 兄弟", "余华长篇小说")
    )

    /** 联网搜索封面：豆瓣读书 suggest 接口（图片字段是 pic；图床需 book.douban.com Referer 防 418） */
    fun fetchCoverOnline(ctx: Context, id: String, title: String): Boolean {
        if (doubanFailed.contains(id)) return false
        val ok = runCatching {
            val prefKey = "df_$id"
            val lastFail = doubanPrefs(ctx).getLong(prefKey, 0L)
            if (lastFail > 0 && System.currentTimeMillis() - lastFail < FAIL_RETRY_MS) return false
            var pic: String? = null
            val queries = QUERIES[id] ?: listOf(title.substringBefore("·"))
            for (q in queries) {
                val conn = java.net.URL("https://book.douban.com/j/subject_suggest?q=" +
                        java.net.URLEncoder.encode(q, "UTF-8")).openConnection()
                        as java.net.HttpURLConnection
                val body = try {
                    conn.connectTimeout = 6000; conn.readTimeout = 9000
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                    conn.inputStream.bufferedReader().readText()
                } finally {
                    conn.disconnect()   // 连接用完即断，不等系统回收
                }
                val arr = org.json.JSONArray(body)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("pic", "")
                    if (u.isNotBlank()) { pic = u; break }
                }
                if (!pic.isNullOrBlank()) break
            }
            if (pic.isNullOrBlank()) return false
            val big = pic.replace("/subject/s/", "/subject/l/")   // s 小图 → l 大图
            val ic = java.net.URL(big).openConnection() as java.net.HttpURLConnection
            val bytes = try {
                ic.connectTimeout = 6000; ic.readTimeout = 9000
                ic.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                ic.setRequestProperty("Referer", "https://book.douban.com/")   // 豆瓣图床防盗链
                ic.inputStream.use { it.readBytes() }
            } finally {
                ic.disconnect()
            }
            val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            // 居中裁剪适配书脸比例（96:168）
            val ratio = 96f / 168f
            val w = src.width; val h = src.height
            val cropped = if (w.toFloat() / h > ratio) {
                val nw = (h * ratio).toInt(); val x = (w - nw) / 2
                Bitmap.createBitmap(src, x, 0, nw, h)
            } else {
                val nh = (w / ratio).toInt(); val y = (h - nh) / 2
                Bitmap.createBitmap(src, 0, y, w, nh)
            }
            src.recycle()   // 中间位图即用即释
            val fit = Bitmap.createScaledBitmap(cropped, 480, (480 / ratio).toInt(), true)
            cropped.recycle()
            val c = coverFile(ctx, id)
            if (c.exists()) c.delete()
            java.io.FileOutputStream(c).use { fit.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            fit.recycle()
            true
        }.getOrDefault(false)
        if (!ok) {
            doubanFailed[id] = System.currentTimeMillis()
            doubanPrefs(ctx).edit().putLong("df_$id", System.currentTimeMillis()).apply()
        } else {
            doubanPrefs(ctx).edit().remove("df_$id").apply()
        }
        return ok
    }

    private const val FAIL_RETRY_MS = 3L * 24 * 3600 * 1000

    /** 本地保底封面：直接拷贝打包好的设计封面（assets/novels_text/covers/<id>.jpg，100% 成功） */
    fun ensureCoverLocal(ctx: Context, id: String, title: String): Boolean {
        val c = coverFile(ctx, id)
        if (c.exists() && c.length() > 0L) return true
        return runCatching {
            ctx.assets.open("$DIR/covers/$id.jpg").use { ins ->
                java.io.FileOutputStream(c).use { ins.copyTo(it) }
            }
            true
        }.getOrDefault(false)
    }

}

private data class RItem(val ch: Int, val isHeader: Boolean, val text: String)

/** 岛灵朗读引擎：系统 TextToSpeech（离线、零成本），按段连读，轮次编号防串台 */
object ReaderTts {
    private var tts: android.speech.tts.TextToSpeech? = null
    private var appCtx: Context? = null
    var ready by mutableStateOf(false)
        private set
    private var round = 0          // 朗读轮次：stop/新一轮都 +1，旧回调链按轮次作废
    private var pendingStart: (() -> Unit)? = null   // 引擎就绪前点的"开读"，就绪后补执行

    fun init(ctx: Context, onReady: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        if (tts != null) {
            if (ready) onReady?.invoke() else if (onReady != null) pendingStart = onReady
            return
        }
        appCtx = app
        pendingStart = onReady
        tts = android.speech.tts.TextToSpeech(app) { st ->
            ready = st == android.speech.tts.TextToSpeech.SUCCESS
            if (ready) tts?.language = java.util.Locale.SIMPLIFIED_CHINESE
            // 引擎就绪回调里补执行：修复"第一次点没声音"（初始化要几百毫秒）
            val ps = pendingStart
            pendingStart = null
            if (ready) ps?.invoke() else ps?.let { _ -> AppToast.show("语音引擎不可用") }
        }
    }

    fun stop() {
        round += 1               // 作废旧回调链：修复"快速停止再朗读会串台"
        tts?.stop()
    }

    fun shutdown() {
        round += 1
        runCatching { tts?.shutdown() }
        tts = null; ready = false
    }

    /** 从 from 开始连读段落序列；onPos(pos) 回调当前全局段落序号，-1 表示读完 */
    fun speakSeq(texts: List<String>, from: Int, onPos: (Int) -> Unit) {
        val t = tts ?: return
        if (!ready) return
        round += 1
        val myRound = round
        fun speakAt(i: Int) {
            if (myRound != round) return          // 旧轮次回调作废
            if (i >= texts.size) { onPos(-1); return }
            val listener = object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(uid: String?) {}
                override fun onDone(uid: String?) {
                    if (myRound != round) return   // 旧轮次回调作废
                    val idx = uid?.toIntOrNull() ?: return
                    if (idx + 1 < texts.size) { onPos(idx + 1); speakAt(idx + 1) }
                    else onPos(-1)
                }
                override fun onError(uid: String?) {
                    if (myRound != round) return
                    onPos(-1)
                }
            }
            t.setOnUtteranceProgressListener(listener)
            val params = android.os.Bundle()
            params.putString(android.speech.tts.TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, i.toString())
            tts?.speak(texts[i], android.speech.tts.TextToSpeech.QUEUE_FLUSH, params, i.toString())
        }
        speakAt(from.coerceIn(0, texts.size))
    }
}

/**
 * 文本小说阅读器：可调字号（Aa 面板）、长按选中文本复制（SelectionContainer）、
 * 章节目录跳转、进度自动保存恢复、接入阅读报告。面板深色适配 + 滑入动画。
 */
@Composable
fun TextNovelReaderScreen(novelId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var novel by remember { mutableStateOf<TextNovelLibrary.Novel?>(null) }
    var loadErr by remember { mutableStateOf("") }

    LaunchedEffect(novelId) {
        withContext(Dispatchers.IO) {
            novel = TextNovelLibrary.load(context, novelId)
            if (novel == null) loadErr = "这本书的文本数据缺失"
        }
    }

    val prefs = remember { context.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE) }
    var fontSize by remember { mutableIntStateOf(prefs.getInt("reader_font", 18).coerceIn(14, 32)) }
    var showChapters by remember { mutableStateOf(false) }
    var showFont by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val isDark = Pal.dark
    val bg = if (isDark) Color(0xFF12151C) else Color(0xFFF4EFE6)

    val n = novel
    if (n == null) {
        Box(
            Modifier.fillMaxSize().background(bg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (loadErr.isBlank()) "正在打开…" else loadErr,
                color = if (isDark) Color(0xFF9AA3B2) else Color(0xFF6B7280), fontSize = 13.sp
            )
        }
        return
    }

    val items = remember(n) {
        buildList {
            n.chapters.forEachIndexed { ci, ch ->
                add(RItem(ci, true, ch.t))
                ch.p.forEach { add(RItem(ci, false, it)) }
            }
        }
    }
    val headerIdx = remember(n) {
        n.chapters.mapIndexed { ci, _ -> items.indexOfFirst { it.ch == ci && it.isHeader } }
    }

    // 恢复进度
    LaunchedEffect(novelId, n) {
        val saved = prefs.getString("tr_pos_$novelId", null)?.split(":")
        val idx = saved?.getOrNull(0)?.toIntOrNull() ?: 0
        if (idx in 1 until items.size) {
            listState.scrollToItem(idx.coerceAtMost(items.size - 1))
        }
    }
    // 进度自动保存 + 阅读报告
    LaunchedEffect(novelId, n) {
        snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { idx ->
            delay(500)
            val ci = items.getOrNull(idx)?.ch ?: 0
            prefs.edit().putString("tr_pos_$novelId", "$idx").apply()
            ReadingLog.record(context, novelId, n.title, ci + 1, n.chapters.size)
        }
    }

    fun saveFont(v: Int) {
        fontSize = v.coerceIn(14, 32)
        prefs.edit().putInt("reader_font", fontSize).apply()
    }

    // ---- 岛灵辅助阅读：TTS 朗读 + 自动跟随 ----
    val speakItems = remember(n) { items.withIndex().filter { !it.value.isHeader } }   // (全局 item 序号, 段落)
    var reading by remember { mutableStateOf(false) }
    var readingPos by remember { mutableIntStateOf(-1) }   // 正在朗读的全局 item 序号

    fun beginSpeak() {
        val cur = listState.firstVisibleItemIndex
        // 从当前可见位置开始读（找第一个正文段）
        val from = speakItems.indexOfFirst { it.index >= cur }.coerceAtLeast(0)
        reading = true
        ReaderTts.speakSeq(speakItems.map { it.value.text }, from) { pos ->
            if (pos < 0) {
                reading = false; readingPos = -1
            } else {
                speakItems.getOrNull(pos)?.let { readingPos = it.index }
            }
        }
    }
    fun startReading() {
        // 引擎没就绪先 init，就绪回调里补开读（修复第一次点没声音）
        if (ReaderTts.ready) beginSpeak()
        else {
            AppToast.show("岛灵正在热身，马上开始…")
            ReaderTts.init(context) { beginSpeak() }
        }
    }
    fun stopReading() { reading = false; readingPos = -1; ReaderTts.stop() }

    // 朗读跟随滚动
    LaunchedEffect(readingPos) {
        if (reading && readingPos >= 0) listState.animateScrollToItem(readingPos.coerceAtMost(items.size - 1))
    }
    // 岛灵被关闭时停止朗读
    LaunchedEffect(DaoLingState.enabled) {
        if (!DaoLingState.enabled && reading) stopReading()
    }
    DisposableEffect(novelId) { onDispose { ReaderTts.shutdown() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
    ) {
        SelectionContainer {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 70.dp, bottom = 48.dp, start = 20.dp, end = 20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items.size) { i ->
                    val it = items[i]
                    if (it.isHeader) {
                        Text(
                            it.text,
                            color = if (isDark) Color(0xFFD8DEE9) else Color(0xFF3C4150),
                            fontSize = (fontSize * 1.2f).sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 26.dp, bottom = 14.dp)
                        )
                    } else {
                        val speaking = reading && readingPos == i
                        Text(
                            it.text,
                            color = if (speaking) AccentGreen else if (isDark) Color(0xFFC9CFDB) else Color(0xFF2B2F38),
                            fontSize = fontSize.sp,
                            lineHeight = (fontSize * 1.75f).sp,
                            modifier = Modifier.padding(bottom = (fontSize * 0.55f).dp)
                        )
                    }
                }
            }
        }

        // 顶部渐隐 + 工具栏
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(64.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(bg, bg.copy(alpha = 0.95f), bg.copy(alpha = 0.55f), Color.Transparent)
                    )
                )
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassCard(corner = 15.dp, innerPadding = 9.dp, baseAlpha = 0.15f, onClick = onBack) {
                Text("‹", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            GlassCard(Modifier.weight(1f), corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f) {
                Text(
                    n.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f, onClick = { showFont = !showFont; showChapters = false }) {
                Text(
                    "Aa", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            if (DaoLingState.enabled) {
                GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f, onClick = {
                    if (reading) stopReading() else startReading()
                }) {
                    Text(
                        if (reading) "停止" else "朗读", color = AccentGreen, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f, onClick = { showChapters = !showChapters; showFont = false }) {
                Text(
                    "目录", color = TextPrimary, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f) {
                val vis = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                val pct = if (vis != null && vis.size > 0) {
                    (((vis.index + kotlin.math.abs(vis.offset).toFloat() / vis.size) / items.size) * 100)
                        .toInt().coerceIn(0, 100)
                } else 0
                Text(
                    "$pct%",
                    color = TextSecondary, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                )
            }
        }

        // 字号面板（顶部滑入，深色适配）
        AnimatedVisibility(
            visible = showFont,
            enter = fadeIn(tween(200, easing = TasteMotion.Ease)) + slideInVertically(
                animationSpec = tween(TasteMotion.IN, easing = TasteMotion.Ease)
            ) { -it / 3 },
            exit = fadeOut(tween(180, easing = TasteMotion.Ease)) + slideOutVertically(
                animationSpec = tween(TasteMotion.OUT, easing = TasteMotion.Ease)
            ) { -it / 3 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                Modifier
                    .padding(top = 60.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp)
            ) {
                OverlayCard(Modifier.fillMaxWidth(), corner = 20.dp) {
                    Column(Modifier.padding(16.dp)) {
                        Text("字号设置", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.15f, onClick = { saveFont(fontSize - 2) }) {
                                Text("A-", color = TextPrimary, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Text("$fontSize", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.15f, onClick = { saveFont(fontSize + 2) }) {
                                Text("A+", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "长按正文可选中文字，复制名言名句",
                            color = TextSecondary, fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 章节目录面板（缩放淡入，深色适配）
        AnimatedVisibility(
            visible = showChapters,
            enter = fadeIn(tween(200, easing = TasteMotion.Ease)) + scaleIn(initialScale = 0.94f, animationSpec = tween(TasteMotion.IN, easing = TasteMotion.Ease)),
            exit = fadeOut(tween(180, easing = TasteMotion.Ease)) + scaleOut(targetScale = 0.94f, animationSpec = tween(TasteMotion.OUT, easing = TasteMotion.Ease)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp)
                    .heightIn(max = 460.dp)
            ) {
                OverlayCard(Modifier.fillMaxWidth(), corner = 20.dp) {
                    LazyColumn(Modifier.heightIn(max = 440.dp)) {
                        items(n.chapters.size) { ci ->
                            Text(
                                n.chapters[ci].t,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showChapters = false
                                        headerIdx.getOrNull(ci)?.takeIf { it >= 0 }?.let { target ->
                                            scope.launch { listState.animateScrollToItem(target) }
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 11.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
