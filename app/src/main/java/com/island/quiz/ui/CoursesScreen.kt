package com.island.quiz.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.withTimeoutOrNull
import com.island.quiz.Config
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 播放器激活时通知 MainActivity 隐藏 dock（全屏沉浸） */
object PlayerGate {
    var active by mutableStateOf(false)
}

/**
 * v1.33 视频课程：B站式网格列表 + 嵌页式播放器（16:9 顶部 + 视频信息 + 讨论区）
 * 全屏横屏时 dock/状态栏隐藏。
 */
data class Chapter(val t: Int, val title: String)

val SHUXUE1_CHAPTERS = listOf(
    Chapter(0, "引言"),
    Chapter(25, "1. 集合"),
    Chapter(49 * 60 + 35, "2. 不等式"),
    Chapter(82 * 60 + 39, "3. 函数"),
    Chapter(120 * 60 + 38, "4. 三角函数")
)

private val HLS_URLS = listOf(
    Config.COURSE_HLS_PRIMARY,
    Config.COURSE_HLS_FALLBACK
)
private const val COMMENTS_URL = Config.COURSE_COMMENTS_GET
private const val DURATION_FALLBACK = 10572

private fun loadPos(ctx: Context, courseId: String): Int = CourseProgress.load(ctx, courseId)

private fun savePos(ctx: Context, courseId: String, sec: Int) =
    CourseProgress.save(ctx, courseId, sec)

/**
 * 课程视频播放进度：存 filesDir/course_progress.json（courseId + position + updatedAt）。
 * 中途退出（返回/切后台/杀进程）后重新进入同一课程，定位到上次位置继续播。
 * 至少每 5 秒、暂停、退出时各写一次。
 */
object CourseProgress {
    private const val FILE = "course_progress.json"

    fun load(ctx: Context, courseId: String): Int = runCatching {
        val o = JSONObject(java.io.File(ctx.filesDir, FILE).readText())
        if (o.optString("courseId") == courseId) o.optInt("position", 0) else 0
    }.getOrDefault(0)

    fun save(ctx: Context, courseId: String, sec: Int) {
        runCatching {
            val o = JSONObject()
                .put("courseId", courseId)
                .put("position", sec)
                .put("updatedAt", System.currentTimeMillis())
            val f = java.io.File(ctx.filesDir, FILE)
            val tmp = java.io.File(ctx.filesDir, "$FILE.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(f)) f.writeText(o.toString())
        }
    }
}

fun fmtTime(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

// ===== 评论网络层（HttpURLConnection + 协程） =====
private data class Comment(val display: String, val avatar: String, val text: String, val ts: Long)

private fun httpJson(urlStr: String, method: String, body: JSONObject? = null): JSONObject? {
    return try {
        val c = URL(urlStr).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 8000; c.readTimeout = 8000
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.write(body.toString().toByteArray())
        }
        val s = c.inputStream.bufferedReader().readText()
        JSONObject(s)
    } catch (e: Exception) {
        try {
            // 读错误体
            val c = URL(urlStr).openConnection() as HttpURLConnection
            c.requestMethod = method
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.write(body.toString().toByteArray())
            }
            JSONObject(c.errorStream?.bufferedReader()?.readText() ?: "{}")
        } catch (e2: Exception) { null }
    }
}

private fun loadComments(): List<Comment> = try {
    val r = httpJson(COMMENTS_URL, "GET") ?: return emptyList()
    val arr: JSONArray = r.optJSONArray("comments") ?: return emptyList()
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        Comment(o.optString("display", "同学"), o.optString("avatar", ""), o.optString("text", ""), o.optLong("ts", 0))
    }
} catch (e: Exception) { emptyList() }

private fun postComment(ctx: Context, text: String): Pair<Boolean, String?> {
    val devid = android.provider.Settings.Secure.getString(ctx.contentResolver,
        android.provider.Settings.Secure.ANDROID_ID) ?: "0000"
    val b = JSONObject().put("course", "shuxue1").put("devid", devid).put("text", text)
    val r = httpJson(Config.COURSE_COMMENTS_POST, "POST", b) ?: return false to "网络失败"
    return r.optBoolean("ok", false) to r.optCString()
}

private fun org.json.JSONObject.optCString(): String? = if (has("error")) getString("error") else null

private data class Course(val id: String, val title: String, val sub: String, val tint: Color, val live: Boolean, val dur: String, val cover: String? = null)

private fun coverBitmap(ctx: android.content.Context, name: String?): android.graphics.Bitmap? = try {
    name?.let { BitmapFactory.decodeStream(ctx.assets.open(it)) }
} catch (e: Exception) { null }

@Composable
fun CoursesScreen(onBack: (() -> Unit)? = null) {
    var playing by remember { mutableStateOf(false) }
    if (playing) {
        VideoPlayerScreen(onBack = { playing = false })
        return
    }
    val courses = listOf(
        Course("shuxue1", "中职数学 基础模块\n上册 · 零基础", "3小时 · 4章节 · 原画", AccentBlue, true, "3:04:33", "course_shuxue1.jpg"),
        Course("x2", "中职数学 基础模块\n下册", "制作中", AccentBlue, false, ""),
        Course("x3", "物理 · 实验演示", "制作中", AccentGreen, false, ""),
        Course("x4", "英语 · 听力训练营", "制作中", AccentPurple, false, "")
    )
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        if (onBack != null) TopBar("课程", onBack)
        else {
            Text("课程", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("系统学习 · 循序渐进", color = TextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                courses.filterIndexed { i, _ -> i % 2 == 0 }.forEach { c -> CourseCard(c) { if (c.live) playing = true } }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                courses.filterIndexed { i, _ -> i % 2 == 1 }.forEach { c -> CourseCard(c) { if (c.live) playing = true } }
            }
        }
        Spacer(Modifier.height(120.dp))
    }
}

@Composable
private fun CourseCard(c: Course, onClick: () -> Unit) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(c.tint.copy(alpha = 0.28f), c.tint.copy(alpha = 0.10f)))),
            contentAlignment = Alignment.Center
        ) {
            if (c.cover != null) {
                val bmp = remember(c.cover) { coverBitmap(ctx, c.cover) }
                if (bmp != null) {
                    androidx.compose.foundation.Image(
                        bitmap = bmp.asImageBitmap(), contentDescription = c.title,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                }
            }
            if (c.live) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xCC1A2130)),
                    contentAlignment = Alignment.Center) {
                    TabIcon("play", active = true, size = 22.dp, tint = Color.White)
                }
                Text(c.dur, color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(8.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp))
            } else {
                Text("敬请期待", color = c.tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(c.title.replace("\n", " "), color = TextPrimary, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 19.sp, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(c.sub, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ================= 播放器（重做版 UI + 手势） =================

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(courseId: String = "shuxue1", onBack: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val scope = rememberCoroutineScope()
    val chapters = SHUXUE1_CHAPTERS
    var duration by remember { mutableStateOf(DURATION_FALLBACK * 1000L) }
    var pos by remember { mutableStateOf(loadPos(ctx, courseId) * 1000L) }
    var buffered by remember { mutableStateOf(0L) }
    var showChapters by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf(1f) }
    var speedMenu by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var controlsTickState by remember { mutableStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var centerHint by remember { mutableStateOf<String?>(null) }          // 快进/快退/2x 提示
    var brightHint by remember { mutableStateOf<Float?>(null) }           // 亮度条 0..1
    var volumeHint by remember { mutableStateOf<Float?>(null) }           // 音量条 0..1
    var paused by remember { mutableStateOf(false) }
    var comments by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var commentInput by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val hazeState = remember { dev.chrisbanes.haze.HazeState() }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    // bug1：系统返回键 —— 有菜单/面板/全屏先逐层收起，最后才回上一页，绝不退出 App
    BackHandler {
        when {
            speedMenu -> speedMenu = false
            showChapters -> showChapters = false
            fullscreen -> fullscreen = false
            else -> onBack()
        }
    }

    fun showControls() { controlsVisible = true; controlsTickState++ }
    fun hideControls() { controlsVisible = false; speedMenu = false }

    var urlIdx by remember { mutableStateOf(0) }
    val player = remember { ExoPlayer.Builder(ctx).build() }
    fun preparePlayer(idx: Int) {
        val src = HlsMediaSource.Factory(
            OkHttpDataSource.Factory(
                OkHttpClient.Builder()
                    .followRedirects(true)
                    .connectTimeout(java.time.Duration.ofSeconds(15))
                    .readTimeout(java.time.Duration.ofSeconds(30))
                    .build()
            ).setUserAgent("QuizIsland/1.36")
        ).createMediaSource(MediaItem.fromUri(Uri.parse(HLS_URLS[idx])))
        player.setMediaSource(src)
        player.playWhenReady = true
        player.prepare()
        player.seekTo(loadPos(ctx, courseId) * 1000L)
    }
    var buffering by remember { mutableStateOf(true) }
    LaunchedEffect(urlIdx) { preparePlayer(urlIdx) }
    // M12：listener 只注册一次（放 DisposableEffect），切链路 urlIdx 变化不再重复叠加
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
            }
            override fun onPlayerError(error: PlaybackException) {
                if (urlIdx < HLS_URLS.size - 1) { urlIdx += 1 }   // 自动切下一链路
                else errorMsg = "${error.errorCodeName}: ${error.message ?: ""}"
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    DisposableEffect(Unit) {
        PlayerGate.active = true
        val originalBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        onDispose {
            PlayerGate.active = false
            savePos(ctx, courseId, (player.currentPosition / 1000).toInt())
            player.release()
            if (originalBrightness >= 0 && activity != null) {
                activity.window.attributes = activity.window.attributes.apply {
                    screenBrightness = originalBrightness
                }
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    // 切后台（ON_PAUSE/ON_STOP）立即落盘一次进度，杀进程也能恢复
    DisposableEffect(Unit) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE || e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                if (player.currentPosition > 0)
                    savePos(ctx, courseId, (player.currentPosition / 1000).toInt())
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(fullscreen) {
        activity?.requestedOrientation =
            if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            if (player.duration > 0) duration = player.duration
            pos = player.currentPosition
            buffered = player.bufferedPosition
            paused = !player.isPlaying
            // 至少每 5 秒落盘一次播放进度（10 × 500ms）
            tick++
            if (tick % 10 == 0 && player.isPlaying) {
                savePos(ctx, courseId, (player.currentPosition / 1000).toInt())
            }
            delay(500)
        }
    }
    // 暂停时立即写一次进度
    LaunchedEffect(paused) {
        if (paused && pos > 0) savePos(ctx, courseId, (pos / 1000).toInt())
    }
    LaunchedEffect(Unit) {
        comments = withContext(Dispatchers.IO) { loadComments() }
    }
    // 控制栏 3 秒无操作自动淡出
    LaunchedEffect(controlsTickState, controlsVisible) {
        if (controlsVisible) {
            delay(3000)
            if (!speedMenu) controlsVisible = false
        }
    }

    fun seekToChapter(t: Int) {
        player.seekTo(t * 1000L); savePos(ctx, courseId, t); showChapters = false
    }

    // ===== 手势层：只在视频画面生效（pointerInput，不影响下方页面滚动） =====
    val gestureModifier = Modifier.pointerInput(Unit) {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val initialBrightness = (activity?.window?.attributes?.screenBrightness ?: -1f)
            .let { if (it < 0) 0.5f else it }
        var brightness = initialBrightness
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var mode = 0            // 0 未定 1 快进快退 2 亮度 3 音量
            var longPressed = false
            var dragging = false
            var pendingSeek = 0
            var lastY = down.position.y
            var lastX = down.position.x
            // 长按判定：500ms 内没有任何事件 → 进入临时 2 倍速
            var deadline = System.currentTimeMillis() + 500L
            while (true) {
                val e: PointerEvent? = if (longPressed) awaitPointerEvent()
                        else withTimeoutOrNull((deadline - System.currentTimeMillis()).coerceAtLeast(0)) { awaitPointerEvent() }
                if (e == null) {
                    longPressed = true
                    player.setPlaybackSpeed(2f)
                    centerHint = "2.0x 快进中…"
                    continue
                }
                val ch = e.changes.firstOrNull() ?: break
                if (e.type == PointerEventType.Move) {
                    val dx = ch.position.x - lastX
                    val dy = ch.position.y - lastY
                    val adx = kotlin.math.abs(ch.position.x - down.position.x)
                    val ady = kotlin.math.abs(ch.position.y - down.position.y)
                    if (!dragging && (adx > viewConfiguration.touchSlop || ady > viewConfiguration.touchSlop)) {
                        dragging = true
                        mode = if (adx > ady) 1 else if (down.position.x < size.width / 2f) 2 else 3
                    }
                    when (mode) {
                        1 -> {   // 左右滑 = 快进快退（每 40px ≈ 3 秒）
                            pendingSeek += (dx / 40f * 3f).toInt()
                            centerHint = if (pendingSeek >= 0) "快进 ${pendingSeek} 秒" else "快退 ${-pendingSeek} 秒"
                            lastX = ch.position.x
                        }
                        2 -> {   // 左侧上下滑 = 亮度（WindowManager screenBrightness）
                            brightness = (brightness - dy / 500f).coerceIn(0.01f, 1f)
                            activity?.window?.attributes = activity.window.attributes.apply {
                                screenBrightness = brightness
                            }
                            brightHint = brightness
                            lastY = ch.position.y
                        }
                        3 -> {   // 右侧上下滑 = 音量（AudioManager）
                            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val steps = (-dy / 50f).toInt()
                            if (steps != 0) {
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,
                                    (cur + steps).coerceIn(0, maxVol), 0)
                            }
                            volumeHint = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVol.toFloat()
                            lastY = ch.position.y
                        }
                    }
                    ch.consume()
                } else if (e.type == PointerEventType.Release || e.type == PointerEventType.Exit) {
                    break
                }
            }
            // 收尾
            if (longPressed) player.setPlaybackSpeed(speed)     // 松手恢复原速
            if (dragging && mode == 1 && pendingSeek != 0) {
                val target = (pos + pendingSeek * 1000L).coerceIn(0L,
                    if (duration > 0) duration else Long.MAX_VALUE)
                player.seekTo(target)
                savePos(ctx, courseId, (target / 1000).toInt())
            }
            if (!dragging && !longPressed) {
                // 单击 = 切换控制栏显隐
                if (controlsVisible) hideControls() else showControls()
            }
            centerHint = null; brightHint = null; volumeHint = null
        }
    }

    // ===== 根布局：内容层（供毛玻璃采样）+ 半屏章节面板 =====
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            if (fullscreen) {
                // ===== 全屏：画面铺满 + 悬浮控制栏 =====
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(factory = { v ->
                        PlayerView(v).apply { this.player = player; useController = false }
                    }, modifier = Modifier.fillMaxSize().then(gestureModifier))
                    if (errorMsg != null) ErrorBadge(errorMsg!!) { errorMsg = null; urlIdx = 0 }
                    if (buffering && errorMsg == null && centerHint == null)
                        Text("加载中…", color = Color(0xFFB8C0CE), fontSize = 13.sp,
                            modifier = Modifier.align(Alignment.Center))
                    if (controlsVisible) {
                        PlayerControlOverlay(
                            fullscreen = true,
                            pos = pos, duration = duration, buffered = buffered,
                            chapters = chapters, speed = speed, paused = paused,
                            speedMenuOpen = speedMenu,
                            onTogglePlay = { if (paused) { player.play() } else { player.pause() }; showControls() },
                            onSeekChapter = { t -> seekToChapter(t); showControls() },
                            onOpenChapters = { showChapters = true; showControls() },
                            onToggleSpeedMenu = { if (speedMenu) showControls() else { speedMenu = true; showControls() } },
                            onPickSpeed = { sp -> speed = sp; player.setPlaybackSpeed(sp); speedMenu = false; showControls() },
                            onToggleFullscreen = { fullscreen = false; showControls() },
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        )
                    }
                }
            } else {
                // ===== 嵌页（B站式）：16:9 播放器 + 信息 + 讨论 =====
                Column(Modifier.fillMaxSize().background(Pal.bgTop).statusBarsPadding()) {
                    // 顶栏（微调：间距收紧、垂直居中对齐）
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("‹", color = Pal.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(CircleShape).clickable { onBack() }
                                .padding(horizontal = 8.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("中职数学 · 基础模块 上册", color = Pal.textPrimary, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text("章节要点", color = AccentBlue, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .clickable { showChapters = true }
                                .background(AccentBlue.copy(alpha = 0.10f))
                                .padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                    // 播放器 16:9（控制悬浮在画面内）
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                        AndroidView(factory = { v ->
                            PlayerView(v).apply { this.player = player; useController = false }
                        }, modifier = Modifier.fillMaxSize().then(gestureModifier))
                        if (errorMsg != null) ErrorBadge(errorMsg!!) { errorMsg = null; urlIdx = 0 }
                        if (buffering && errorMsg == null && centerHint == null)
                            Text("加载中…", color = Color(0xFFB8C0CE), fontSize = 13.sp,
                                modifier = Modifier.align(Alignment.Center))
                        if (controlsVisible) {
                            PlayerControlOverlay(
                                fullscreen = false,
                                pos = pos, duration = duration, buffered = buffered,
                                chapters = chapters, speed = speed, paused = paused,
                                speedMenuOpen = speedMenu,
                                onTogglePlay = { if (paused) { player.play() } else { player.pause() }; showControls() },
                                onSeekChapter = { t -> seekToChapter(t); showControls() },
                                onOpenChapters = { showChapters = true; showControls() },
                                onToggleSpeedMenu = { if (speedMenu) showControls() else { speedMenu = true; showControls() } },
                                onPickSpeed = { sp -> speed = sp; player.setPlaybackSpeed(sp); speedMenu = false; showControls() },
                                onToggleFullscreen = { fullscreen = true; showControls() },
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            )
                        }
                    }
                    // ===== 下方滚动区：视频信息 + 讨论（微调间距） =====
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)) {
                        Spacer(Modifier.height(12.dp))
                        Text("中职数学 基础模块 上册（零基础）", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("3小时学完 · 原画 · ${chapters.size} 章节 · 播放 ${fmtTime((duration / 1000).toInt())}",
                            color = TextSecondary, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            chapters.forEach { ch ->
                                val idx = chapters.indexOf(ch)
                                val active = pos / 1000 >= ch.t &&
                                        (idx == chapters.size - 1 || pos / 1000 < chapters[idx + 1].t)
                                Text(ch.title, fontSize = 10.sp, maxLines = 1,
                                    color = if (active) Pal.primaryBtnText else TextSecondary,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.height(26.dp).clip(RoundedCornerShape(50))
                                        .background(if (active) Brush.linearGradient(listOf(AccentBlue, AccentPurple))
                                            else Brush.linearGradient(listOf(Pal.glassFill.copy(alpha = 0.08f), Pal.glassFill.copy(alpha = 0.08f))))
                                        .clickable { seekToChapter(ch.t) }
                                        .padding(horizontal = 8.dp, vertical = 6.dp))
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("讨论 ${comments.size}", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        if (comments.isEmpty()) Text("还没有留言，抢个首评吧～", color = TextSecondary, fontSize = 13.sp)
                        comments.forEach { cm ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                                Box(Modifier.size(34.dp).clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(AccentBlue.copy(alpha = .3f), AccentPurple.copy(alpha = .3f)))),
                                    contentAlignment = Alignment.Center) {
                                    Text(cm.display.firstOrNull()?.uppercase() ?: "学", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(cm.display, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.width(8.dp))
                                        Text(java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                                            .format(java.util.Date(cm.ts * 1000)), color = TextSecondary, fontSize = 10.sp)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(cm.text, color = TextPrimary.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(90.dp))
                    }
                    // 底部输入条
                    Row(Modifier.fillMaxWidth().background(Pal.bgMid)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.TextField(
                            value = commentInput,
                            onValueChange = { commentInput = it },
                            placeholder = { Text("留下你的疑问或笔记…", color = TextSecondary, fontSize = 13.sp) },
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 14.sp),
                            singleLine = true,
                            colors = androidx.compose.material3.TextFieldDefaults.colors(
                                focusedContainerColor = Pal.glassFill.copy(alpha = 0.08f), unfocusedContainerColor = Pal.glassFill.copy(alpha = 0.08f),
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(if (sending) "…" else "发送", color = Color(0xFF04101C),
                            fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(Brush.linearGradient(listOf(AccentBlue, AccentPurple)))
                                .clickable(enabled = !sending && commentInput.isNotBlank()) {
                                    sending = true
                                    scope.launch {
                                        val r = withContext(Dispatchers.IO) { postComment(ctx, commentInput.trim()) }
                                        sending = false
                                        if (r.first) { commentInput = ""; comments = withContext(Dispatchers.IO) { loadComments() } }
                                        else errorMsg = r.second
                                    }
                                }.padding(horizontal = 18.dp, vertical = 10.dp))
                    }
                }
            }

            // ===== 画面中央提示（快进快退 / 2x） =====
            centerHint?.let { hint ->
                Text(hint, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(50)).background(Color(0x99000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp))
            }
            // ===== 亮度条（左侧中央） =====
            brightHint?.let { b ->
                BrightVolumeBar("亮度", b, Modifier.align(Alignment.CenterStart).padding(start = 40.dp))
            }
            // ===== 音量条（右侧中央） =====
            volumeHint?.let { v ->
                BrightVolumeBar("音量", v, Modifier.align(Alignment.CenterEnd).padding(end = 40.dp))
            }
        }

        // ===== bug2：半屏章节面板（毛玻璃 + 顶部关闭按钮） =====
        if (showChapters) {
            Box(Modifier.fillMaxSize()
                .background(Color(0x66000000))
                .clickable { showChapters = false }) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.55f)
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                        .hazeEffect(hazeState) {
                            blurRadius = 12.dp
                            noiseFactor = 0.06f
                            backgroundColor = Pal.bgTop
                        }
                        .background(Pal.glassFill.copy(alpha = 0.18f))
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 顶部：把手 + 关闭按钮
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(34.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(50))
                                .background(Pal.textSecondary.copy(alpha = 0.5f)))
                        }
                        Box(Modifier.size(34.dp).clip(CircleShape)
                            .background(Pal.glassFill.copy(alpha = 0.14f))
                            .clickable { showChapters = false },
                            contentAlignment = Alignment.Center) {
                            TabIcon("close", active = false, size = 16.dp, tint = Pal.textPrimary)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("章节要点", color = Pal.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        chapters.forEach { ch ->
                            val idx = chapters.indexOf(ch)
                            val active = pos / 1000 >= ch.t && (idx == chapters.size - 1 || pos / 1000 < chapters[idx + 1].t)
                            Row(verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (active) AccentBlue.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable { seekToChapter(ch.t) }
                                    .padding(horizontal = 10.dp, vertical = 11.dp)) {
                                Text("▸", color = if (active) AccentBlue else Color(0xFF6B7787), fontSize = 14.sp)
                                Spacer(Modifier.width(12.dp))
                                Text(fmtTime(ch.t), color = if (active) AccentBlue else Pal.textSecondary,
                                    fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                                Spacer(Modifier.width(14.dp))
                                Text(ch.title, color = if (active) Pal.textPrimary else Pal.textPrimary.copy(alpha = 0.75f),
                                    fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

/** 亮度/音量竖条指示器 */
@Composable
private fun BrightVolumeBar(label: String, frac: Float, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x99000000))
        .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color.White, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.width(6.dp).height(120.dp).clip(RoundedCornerShape(50))
            .background(Color(0x55FFFFFF))) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxHeight(frac.coerceIn(0f, 1f))
                .fillMaxWidth().clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(Color.White, AccentBlue))))
        }
        Spacer(Modifier.height(6.dp))
        Text("${(frac * 100).toInt()}%", color = Color.White, fontSize = 10.sp)
    }
}

/** 重做版控制栏：深色半透明渐变底 + 圆角 + 均匀按钮行 + 细进度条 + 常驻倍速 */
@Composable
private fun PlayerControlOverlay(
    fullscreen: Boolean,
    pos: Long, duration: Long, buffered: Long,
    chapters: List<Chapter>, speed: Float, paused: Boolean,
    speedMenuOpen: Boolean,
    onTogglePlay: () -> Unit,
    onSeekChapter: (Int) -> Unit,
    onOpenChapters: () -> Unit,
    onToggleSpeedMenu: () -> Unit,
    onPickSpeed: (Float) -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier) {
        // 倍速菜单（向上弹出列表，当前项高亮）
        if (speedMenuOpen) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 54.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xE6141A26))
                    .padding(vertical = 4.dp)
            ) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { sp ->
                    Text(
                        if (sp == 1f) "1.0x" else "${sp}x",
                        color = if (speed == sp) AccentBlue else Color.White,
                        fontWeight = if (speed == sp) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().clickable { onPickSpeed(sp) }
                            .padding(horizontal = 22.dp, vertical = 9.dp)
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xCC0B1220))))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            // 细进度条（3dp）
            ChapterProgressBar(chapters, pos, duration, buffered) { t -> onSeekChapter(t) }
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // 播放/暂停（统一 20dp 图标）
                Box(Modifier.size(34.dp).clip(CircleShape).clickable { onTogglePlay() },
                    contentAlignment = Alignment.Center) {
                    if (paused) TabIcon("play", active = true, size = 20.dp, tint = Color.White)
                    else Canvas(Modifier.size(20.dp)) {
                        val w = size.width / 5f
                        drawRoundRect(Color.White, topLeft = Offset(w, 0f), size = Size(w * 1.4f, size.height), cornerRadius = CornerRadius(3f, 3f))
                        drawRoundRect(Color.White, topLeft = Offset(w * 3.2f, 0f), size = Size(w * 1.4f, size.height), cornerRadius = CornerRadius(3f, 3f))
                    }
                }
                Spacer(Modifier.width(6.dp))
                // 时间（小一号 10sp）
                Text("${fmtTime((pos / 1000).toInt())} / ${fmtTime((duration / 1000).toInt())}",
                    color = Color(0xB3FFFFFF), fontSize = 10.sp)
                Spacer(Modifier.weight(1f))
                // 常驻倍速按钮
                Text(if (speed == 1f) "倍速" else "${speed}x",
                    color = if (speed != 1f) AccentBlue else Color.White,
                    fontWeight = if (speed != 1f) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleSpeedMenu() }.padding(horizontal = 10.dp, vertical = 6.dp))
                Spacer(Modifier.width(6.dp))
                // 章节入口
                Text("章节", color = AccentBlue, fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenChapters() }.padding(horizontal = 10.dp, vertical = 6.dp))
                Spacer(Modifier.width(6.dp))
                // 全屏 / 退出全屏
                Text(if (fullscreen) "退出全屏" else "全屏", color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleFullscreen() }.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
    }
}

/** 细进度条：底轨 + 缓冲浅灰 + 已播亮白→蓝紫渐变 + 章节刻度 + 播放头（横向只用 width） */
@Composable
private fun ChapterProgressBar(chapters: List<Chapter>, pos: Long, duration: Long, buffered: Long, onSeek: (Int) -> Unit) {
    val dur = duration.coerceAtLeast(1L)
    BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp)) {
        val w = maxWidth
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(3.dp)
            .clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)))
        // 缓冲（浅灰）
        val bf = (buffered.toDouble() / dur).coerceIn(0.0, 1.0)
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(bf.toFloat()).height(3.dp)
            .clip(RoundedCornerShape(50)).background(Color(0x4DFFFFFF)))
        // 已播放：亮白 → 蓝紫渐变
        val frac = (pos.toDouble() / dur).coerceIn(0.0, 1.0)
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(frac.toFloat()).height(3.dp)
            .clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color.White, AccentBlue, AccentPurple))))
        // 章节刻度点
        chapters.drop(1).forEach { ch ->
            val f = (ch.t * 1000.0 / dur).toFloat()
            Box(Modifier.align(Alignment.CenterStart).offset(x = (w.value * f).dp - 2.dp)
                .size(5.dp).clip(CircleShape).background(Color(0x99FFFFFF)))
        }
        // 播放头
        Box(Modifier.align(Alignment.CenterStart).offset(x = (w.value * frac.toFloat()).dp - 6.dp)
            .size(12.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
private fun ErrorBadge(msg: String, onRetry: () -> Unit) {
    Text("播放出错：$msg\n点按重试", color = Color(0xFFFF8A93), fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xCC1A1000))
            .clickable { onRetry() }.padding(14.dp))
}
