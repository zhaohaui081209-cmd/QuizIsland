package com.island.quiz.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt
import com.island.quiz.CloudSync
import com.island.quiz.PairingManager
import com.island.quiz.WrongExporter
import com.island.quiz.data.DocxParser
import com.island.quiz.data.PaperDto
import com.island.quiz.data.QuestionDto
import com.island.quiz.data.QuestionParser
import com.island.quiz.data.Store
import com.island.quiz.data.cleanFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

// ================= 通用空状态（简约插画 + 引导文案，玻璃卡片包裹） =================

@Composable
fun MeTab(
    onOpenReport: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCourses: () -> Unit
) {    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // L17：统计随 Store 变化实时刷新（答题/清错题后进页不再显示旧值）
    var statsTick by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { statsTick++ }
        Store.addListener(l)
        onDispose { Store.removeListener(l) }
    }
    val st = remember(statsTick) { Store.stats() }
    val wrongCount = remember(statsTick) { Store.wrongUids().size }
    var userName by remember { mutableStateOf("岛民") }
    val prefs = remember { context.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE) }

    // ---- 头像（本地图片 / 恢复默认） ----
    val avatarFile = remember { File(context.filesDir, "avatar.jpg") }
    var avatar by remember { mutableStateOf<Bitmap?>(null) }
    var hasAvatar by remember { mutableStateOf(false) }
    var pendingAvatar by remember { mutableStateOf<Bitmap?>(null) }

    fun loadAvatar() {
        hasAvatar = avatarFile.exists()
        avatar = if (hasAvatar) BitmapFactory.decodeFile(avatarFile.absolutePath) else null
    }

    fun copyId() {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("deviceId", PairingManager.deviceId))
        AppToast.show("已复制 ID：${PairingManager.deviceId}")
    }

    // 会话变化（登录/重登录）也触发云端资料回填，不只第一次进页面
    val sessionKey = com.island.quiz.CloudSync.session?.accessToken ?: ""
    LaunchedEffect(sessionKey) {
        if (sessionKey.isBlank()) return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) { CloudSync.fetchProfile() }
        }.getOrNull()?.let { p ->
            if (p.nickname.isNotBlank() && (prefs.getString("userName", "岛民") ?: "岛民") == "岛民") {
                userName = p.nickname
                prefs.edit().putString("userName", p.nickname).apply()
            }
            if (p.avatar.isNotBlank() && !avatarFile.exists()) {
                val bmp = dataUrlToBitmap(p.avatar)
                if (bmp != null) withContext(Dispatchers.IO) {
                    runCatching {
                        avatarFile.outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, o) }
                    }
                }.also { loadAvatar() }
            }
        }
    }
    LaunchedEffect(Unit) {
        userName = prefs.getString("userName", "岛民") ?: "岛民"
        loadAvatar()
        // 云端资料回填：本地还是默认值 / 没有头像时，以云端为准（控制台改过的能同步过来）
        if (com.island.quiz.CloudSync.isSignedIn()) runCatching {
            withContext(Dispatchers.IO) { CloudSync.fetchProfile() }
        }.getOrNull()?.let { p ->
            if (p.nickname.isNotBlank() && userName == "岛民") {
                userName = p.nickname
                prefs.edit().putString("userName", p.nickname).apply()
            }
            if (p.avatar.isNotBlank() && !avatarFile.exists()) {
                val bmp = dataUrlToBitmap(p.avatar)
                if (bmp != null) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            avatarFile.outputStream().use { o ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 90, o)
                            }
                        }
                    }
                    loadAvatar()
                }
            }
        }
    }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)
            }
        }.onSuccess { bmp ->
            if (bmp == null) AppToast.show("读取图片失败，请换一张试试")
            else pendingAvatar = bmp
        }.onFailure { AppToast.show("读取图片失败：${it.message}") }
    }

    // 头像编辑器（选图后弹出：缩放 / 拖动 / 圆形裁剪预览）
    LaunchedEffect(pendingAvatar) {
        val bmp = pendingAvatar ?: return@LaunchedEffect
        OverlayBus.show { dismiss ->
            AvatarEditorOverlay(
                bitmap = bmp,
                onCancel = { dismiss() },
                onDone = { cropped ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                avatarFile.outputStream().use { out ->
                                    cropped.compress(Bitmap.CompressFormat.JPEG, 90, out)
                                }
                            }.isSuccess
                        }
                        AppToast.show(if (ok) "头像已更新" else "头像保存失败")
                        loadAvatar()
                        if (ok && com.island.quiz.CloudSync.isSignedIn()) {
                            // 后台上传云端，失败只提示、不回滚本地
                            val url = bitmapToDataUrl(cropped)
                            val synced = withContext(Dispatchers.IO) {
                                runCatching { CloudSync.saveProfile(avatar = url) }
                                    .onFailure { android.util.Log.e("MeTab", "avatar sync", it) }
                                    .isSuccess
                            }
                            if (!synced) AppToast.show("头像已存本地，云端同步失败（详见日志）")
                        }
                    }
                    dismiss()
                }
            )
        }
        pendingAvatar = null
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            // v1.29：滚动内容尾部留白（删底层垫后此页内容恰好占满屏幕，无溢出→滑不动）
            .padding(bottom = 130.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Column {
            Text("我的", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("个人数据 · 阅读足迹", color = TextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(20.dp))

        // ---- 头像 · 姓名 · ID ----
        GlassCard(Modifier.fillMaxWidth(), corner = 26.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(62.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.linearGradient(
                                listOf(AccentBlue.copy(alpha = 0.28f), AccentPurple.copy(alpha = 0.28f))
                            )
                        )
                        .border(1.dp, GlassFill.copy(alpha = 0.25f), RoundedCornerShape(50))
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    pickImage.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onLongPress = {
                                    view.hapticLong()
                                    copyId()
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = avatar
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "头像",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text("🏝", fontSize = 28.sp)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(userName, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(GlassFill.copy(alpha = 0.10f))
                                .clickable {
                                    OverlayBus.show { dismiss ->
                                        NameEditCard(
                                            initial = userName,
                                            onSave = {
                                                val name = it.trim()
                                                if (name.length !in 2..20) {
                                                    AppToast.show("昵称需要 2~20 个字符")
                                                } else if (name.contains('<') || name.contains('>')) {
                                                    AppToast.show("昵称不能包含尖括号")
                                                } else {
                                                    userName = name
                                                    prefs.edit().putString("userName", name).apply()
                                                    AppToast.show("昵称已保存")
                                                    dismiss()
                                                    scope.launch {
                                                        if (!com.island.quiz.CloudSync.isSignedIn()) return@launch
                                                        val ok = withContext(Dispatchers.IO) {
                                                            runCatching {
                                                                CloudSync.saveProfile(nickname = name)
                                                            }.onFailure { android.util.Log.e("MeTab", "nick sync", it) }.isSuccess
                                                        }
                                                        if (!ok) AppToast.show("昵称已存本地，云端同步失败（详见日志）")
                                                    }
                                                }
                                            },
                                            onDismiss = { dismiss() }
                                        )
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("✎ 编辑", color = TextSecondary, fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (com.island.quiz.CloudSync.userUid().isNotBlank())
                            "ID：${com.island.quiz.CloudSync.userUid()}"
                        else
                            "ID：${PairingManager.deviceId}",
                        color = TextSecondary, fontSize = 12.sp,
                        modifier = Modifier.pointerInput(Unit) {
                            detectTapGestures(onLongPress = {
                                view.hapticLong()
                                copyId()
                            })
                        }
                    )
                    if (!hasAvatar) {
                        Spacer(Modifier.height(6.dp))
                        Text("点头像可自定义", color = TextSecondary.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))

        // ---- 个人空间：刷题情况 + 阅读报告 ----
        SectionTitle("个人空间")
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row {
                        StatItem("${st.attempts}", "累计答题", Modifier.weight(1f))
                        StatItem(
                            if (st.attempts == 0) "—" else "${(st.accuracy * 100).toInt()}%",
                            "正确率", Modifier.weight(1f), muted = st.attempts == 0
                        )
                        StatItem("$wrongCount", "待消灭错题", Modifier.weight(1f))
                    }
                    if (st.attempts == 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "完成答题后自动计算正确率",
                            Modifier.fillMaxWidth(),
                            color = TextSecondary.copy(alpha = 0.7f), fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Box(
                    Modifier
                        .width(1.dp)
                        .height(84.dp)
                        .background(GlassFill.copy(alpha = 0.14f))
                )
                Spacer(Modifier.width(14.dp))
                // v1.16：学习打卡（替代阅读报告迷你卡）——连续天数 + 最近 7 天打卡点
                Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val week = remember(statsTick) { Store.recentDays(7) } // 今天在前（recentDays 实际返回新→旧，注释与行为一致）
                    var streak = 0
                    for (r in week) {
                        if (r.total > 0 || r.recite > 0) streak++
                        else if (streak == 0) continue
                        else break
                    }
                    Text(
                        if (streak > 0) "连续 $streak 天" else "未开始",
                        color = if (streak > 0) AccentGreen else TextSecondary,
                        fontSize = 17.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        week.reversed().forEach { r ->
                            val on = r.total > 0 || r.recite > 0
                            Box(
                                Modifier
                                    .size(9.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (on) AccentGreen else GlassFill.copy(alpha = 0.14f))
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("本周打卡", color = TextSecondary.copy(alpha = 0.75f), fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 功能入口（微光 Icon + 箭头） ----
        GlassMenuButton("学情报告", "天报 / 周报 · 答题与复习分析", Modifier.fillMaxWidth(), icon = "chart", tint = AccentBlue, onClick = onOpenReport)
        Spacer(Modifier.height(12.dp))
        // v1.16：课程入口（阅读报告移除）
        GlassMenuButton(
            "课程",
            "视频课程 · 即将上线",
            Modifier.fillMaxWidth(), icon = "grad", tint = AccentPurple,
            onClick = onOpenCourses
        )
        Spacer(Modifier.height(12.dp))
        GlassMenuButton("设置", "触觉反馈 · API 接入", Modifier.fillMaxWidth(), icon = "gear", tint = AccentBlue, onClick = onOpenSettings)
        Spacer(Modifier.height(24.dp))
        }
    }
}

/** 阅读报告封面缩略图 */

@Composable
internal fun CoverThumb(path: String?, h: Dp = 52.dp) {
    val ctx = LocalContext.current
    var bmp by remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) {
        bmp = path?.let { p ->
            withContext(Dispatchers.IO) {
                runCatching {
                    if (p.startsWith("covers/")) ctx.assets.open(p).use {
                        BitmapFactory.decodeStream(it)
                    } else BitmapFactory.decodeFile(p)
                }.getOrNull()
            }
        }
    }
    Box(
        Modifier
            .width(h * 0.72f)
            .height(h)
            .clip(RoundedCornerShape(5.dp))
            .background(AccentBlue.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) Image(
            bitmap = b.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        ) else Text("书", color = TextPrimary, fontSize = 12.sp)
    }
}

/** 迷你立体书 v6：柔和真实投影 + 圆角封面 + 无封面时设计款封面 + 高光细节 */
@Composable
internal fun MiniBook(coverPath: String?, tint: Color, title: String) {
    val ctx = LocalContext.current
    var bmp by remember(coverPath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(coverPath) {
        bmp = coverPath?.let { p ->
            withContext(Dispatchers.IO) {
                runCatching {
                    if (p.startsWith("covers/")) ctx.assets.open(p).use {
                        BitmapFactory.decodeStream(it)
                    } else BitmapFactory.decodeFile(p)
                }.getOrNull()
            }
        }
    }
    val bookTint = remember(bmp, tint) {
        val b = bmp
        if (b != null) {
            val small = Bitmap.createScaledBitmap(b, 1, 1, true)
            val px = small.getPixel(0, 0)
            if (small !== b) small.recycle()
            val adj = { c: Float -> if (c > 0.92f) 0.88f else if (c < 0.10f) 0.14f else c }
            Color(
                adj(android.graphics.Color.red(px) / 255f),
                adj(android.graphics.Color.green(px) / 255f),
                adj(android.graphics.Color.blue(px) / 255f)
            )
        } else tint
    }
    val dark = Pal.dark

    fun shade(c: Color, f: Float) = Color(
        (c.red * f).coerceAtMost(1f),
        (c.green * f).coerceAtMost(1f),
        (c.blue * f).coerceAtMost(1f)
    )

    Canvas(Modifier.size(60.dp, 84.dp)) {
        val spineW = 8.dp.toPx()
        val rise = 4.dp.toPx()
        val ph = size.height - rise - 4.dp.toPx()
        val run = size.width - spineW - 5.dp.toPx()
        val ink = Color.Black.copy(alpha = if (dark) 0.28f else 0.12f)

        // 小尺寸下不加彩色光晕，避免封面周围出现发灰的廉价雾感。

        // ---- 柔和真实投影（模糊阴影，替代原来的双层硬阴影） ----
        // 底部椭圆接触影：小尺寸比大范围模糊更干净，也更像书放在卡片上。
        drawOval(
            color = Color.Black.copy(alpha = if (dark) 0.30f else 0.14f),
            topLeft = Offset(spineW + 1.dp.toPx(), rise + ph - 1.dp.toPx()),
            size = Size(run + 2.dp.toPx(), 5.dp.toPx())
        )

        // 小尺寸不做斜顶面：平面封面 + 窄书脊更清楚，也不会出现玩具书式折角。

        // ---- 封面脸（圆角，替代原来的直角生硬边缘） ----
        val facePath = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(
                RoundRect(
                    left = spineW, top = rise, right = spineW + run, bottom = rise + ph,
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                )
            )
        }
        val b = bmp
        if (b != null) {
            drawPath(
                facePath,
                brush = Brush.verticalGradient(listOf(bookTint, shade(bookTint, 0.88f)))
            )
            drawIntoCanvas { canvas ->
                val clip = android.graphics.Path().apply {
                    addRoundRect(
                        android.graphics.RectF(spineW, rise, spineW + run, rise + ph),
                        3.5.dp.toPx(), 3.5.dp.toPx(), android.graphics.Path.Direction.CW
                    )
                }
                val save = canvas.nativeCanvas.save()
                canvas.nativeCanvas.clipPath(clip)
                val m = android.graphics.Matrix()
                val bw = b.width.toFloat()
                val bh = b.height.toFloat()
                // 保持封面比例并居中裁切；不再把封面斜向拉伸，斜角只留给书页顶面。
                val scale = if (run / bw > ph / bh) run / bw else ph / bh
                val drawW = bw * scale
                val drawH = bh * scale
                m.setValues(
                    floatArrayOf(
                        scale, 0f, spineW + (run - drawW) / 2f,
                        0f, scale, rise + (ph - drawH) / 2f,
                        0f, 0f, 1f
                    )
                )
                val p = android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
                )
                canvas.nativeCanvas.drawBitmap(b, m, p)
                canvas.nativeCanvas.restoreToCount(save)
            }
        } else {
            // 无封面 → 设计款封面：渐变底 + 装饰圆环 + 竖排书名（不再是一块纯色板）
            val light = shade(bookTint, 1.32f)
            val deep = shade(bookTint, 0.45f)
            drawPath(
                facePath,
                brush = Brush.verticalGradient(listOf(light, bookTint, deep))
            )
            val cx = spineW + run * 0.60f
            val cy = rise + ph * 0.30f
            drawCircle(
                Color.White.copy(alpha = 0.20f), radius = run * 0.34f,
                center = Offset(cx, cy), style = Stroke(width = 1.2f)
            )
            drawCircle(
                Color.White.copy(alpha = 0.12f), radius = run * 0.20f,
                center = Offset(cx, cy), style = Stroke(width = 1.2f)
            )
            drawLine(
                Color.White.copy(alpha = 0.18f),
                Offset(spineW + run * 0.14f, rise + ph * 0.84f),
                Offset(spineW + run * 0.86f, rise + ph * 0.84f),
                1f
            )
            val facePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 7.dp.toPx()
                color = android.graphics.Color.WHITE
                setShadowLayer(1.5f, 0f, 1f, 0x59000000)
            }
            drawIntoCanvas { canvas ->
                var y = rise + ph * 0.22f
                title.take(5).forEach { c ->
                    val w = facePaint.measureText(c.toString())
                    canvas.nativeCanvas.drawText(c.toString(), spineW + run * 0.24f - w / 2f, y, facePaint)
                    y += 10.dp.toPx()
                }
            }
        }

        // ---- 封面光照：沟槽阴影 → 提亮 → 外缘收暗 + 对角高光 ----
        drawPath(
            facePath,
            brush = Brush.horizontalGradient(
                listOf(
                    Color.Black.copy(alpha = 0.18f),
                    Color.Black.copy(alpha = 0.03f),
                    Color.Transparent,
                    Color.White.copy(alpha = 0.03f),
                    Color.Black.copy(alpha = 0.08f)
                )
            )
        )
        drawPath(
            facePath,
            brush = Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.04f), Color.Transparent),
                start = Offset(spineW + run * 0.12f, rise + ph),
                end = Offset(spineW + run * 0.72f, rise + ph * 0.18f)
            )
        )

        // ---- 书脊（三段渐变 + 双边高光） ----
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(shade(bookTint, 1.12f), bookTint, shade(bookTint, 0.68f))
            ),
            topLeft = Offset(0f, rise),
            size = Size(spineW, ph)
        )
        drawLine(
            color = Color.White.copy(alpha = 0.14f),
            start = Offset(1f, rise + 1.5.dp.toPx()),
            end = Offset(1f, rise + ph - 1.5.dp.toPx()),
            strokeWidth = 1f
        )
        drawLine(
            color = Color.Black.copy(alpha = 0.18f),
            start = Offset(spineW - 1f, rise + 1.5.dp.toPx()),
            end = Offset(spineW - 1f, rise + ph - 1.5.dp.toPx()),
            strokeWidth = 1f
        )
        if (b != null) {
            val lum = 0.299f * bookTint.red + 0.587f * bookTint.green + 0.114f * bookTint.blue
            val sp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 5.5.dp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                color = if (lum > 0.6f) 0xFF3C4150.toInt() else android.graphics.Color.WHITE
            }
            drawIntoCanvas { canvas ->
                title.take(6).forEachIndexed { i, c ->
                    canvas.nativeCanvas.drawText(
                        c.toString(),
                        spineW / 2f,
                        rise + 11.dp.toPx() + i * 8.dp.toPx(),
                        sp
                    )
                }
            }
        }

        // ---- 收边（轻描，替代原来的重黑边） ----
        drawPath(facePath, color = ink, style = Stroke(width = 0.8f))
        drawRect(
            color = ink,
            topLeft = Offset(0f, rise),
            size = Size(spineW, ph),
            style = Stroke(width = 0.8f)
        )
    }
}

@Composable
internal fun NameEditCard(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    Box(Modifier.padding(horizontal = 20.dp)) {
        GlassCard(Modifier.fillMaxWidth(), corner = 26.dp, innerPadding = 22.dp) {
            Text("修改昵称", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(GlassFill.copy(alpha = 0.07f))
                    .border(1.dp, GlassFill.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                if (name.isEmpty()) {
                    Text("输入昵称", color = TextSecondary, fontSize = 15.sp)
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = name,
                    onValueChange = { if (it.length <= 12) name = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 15.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp,
                    baseAlpha = 0.05f, innerPadding = 0.dp, onClick = onDismiss
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text("取消", color = TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp,
                    innerPadding = 0.dp,
                    onClick = { if (name.isNotBlank()) onSave(name.trim()) }
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text("保存", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** 头像编辑器：双指缩放 + 拖动 + 圆形裁剪遮罩预览 */

@Composable
internal fun AvatarEditorOverlay(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onDone: (Bitmap) -> Unit
) {
    val view = LocalView.current
    var scale by remember { mutableStateOf(1f) }
    var offX by remember { mutableStateOf(0f) }
    var offY by remember { mutableStateOf(0f) }
    var container by remember { mutableStateOf(IntSize.Zero) }
    val tstate = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(0.3f, 8f)
        offX += pan.x
        offY += pan.y
    }

    fun crop(): Bitmap {
        val cw = container.width.toFloat().coerceAtLeast(1f)
        val ch = container.height.toFloat().coerceAtLeast(1f)
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val fit = min(cw / bw, ch / bh)
        val left = (cw - bw * fit) / 2f
        val top = (ch - bh * fit) / 2f
        val cx = cw / 2f
        val cy = ch / 2f
        val r = min(cw, ch) * 0.36f
        // 屏幕圆心 → 基础布局坐标（逆变换），再映射回 bitmap 坐标
        val baseX = cx - offX / scale
        val baseY = cy - offY / scale
        val bx = (baseX - left) / fit
        val by = (baseY - top) / fit
        val sR = r / scale / fit
        var side = (sR * 2f).toInt().coerceAtLeast(8)
        if (side > bitmap.width || side > bitmap.height) side = minOf(bitmap.width, bitmap.height)
        val x = (bx - side / 2f).toInt().coerceIn(0, bitmap.width - side)
        val y = (by - side / 2f).toInt().coerceIn(0, bitmap.height - side)
        val cropped = Bitmap.createBitmap(bitmap, x, y, side, side)
        return Bitmap.createScaledBitmap(cropped, 512, 512, true)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (Pal.dark) Color(0xE6060A16) else Color(0xE6F2F4F8))
            .onSizeChanged { container = it }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .transformable(tstate),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "编辑头像",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale
                        translationX = offX; translationY = offY
                    },
                contentScale = ContentScale.Fit
            )
        }
        // 圆形裁剪遮罩（挖空圆区）
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color.Black.copy(alpha = 0.55f))
                drawCircle(
                    Color.Black,
                    radius = min(size.width, size.height) * 0.36f,
                    center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f),
                    blendMode = BlendMode.Clear
                )
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                GlassFill.copy(alpha = 0.85f),
                radius = min(size.width, size.height) * 0.36f,
                center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = 2.5f)
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("双指缩放 · 拖动调整位置", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassCard(
                    Modifier.weight(1f).height(48.dp), corner = 18.dp,
                    baseAlpha = 0.06f, innerPadding = 0.dp, onClick = onCancel
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("取消", color = TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(48.dp), corner = 18.dp,
                    innerPadding = 0.dp,
                    onClick = {
                        view.hapticTick()
                        onDone(crop())
                    }
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("✓ 完成", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

