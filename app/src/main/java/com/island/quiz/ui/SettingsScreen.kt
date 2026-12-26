package com.island.quiz.ui

import android.content.Context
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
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

/** 全局界面偏好：字体缩放 + 界面语言（个性化页设置，全 App 生效） */
object UiPrefs {
    var fontScale by mutableStateOf(1f)
    var language by mutableStateOf("zh-CN")

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        fontScale = p.getFloat("font_scale", 1f)
        language = p.getString("app_language", "zh-CN") ?: "zh-CN"
    }

    fun setFontScale(ctx: Context, v: Float) {
        fontScale = v
        prefs(ctx).edit().putFloat("font_scale", v).apply()
    }

    fun setLanguage(ctx: Context, code: String) {
        language = code
        prefs(ctx).edit().putString("app_language", code).apply()
    }
}

// ================= 通用空状态（简约插画 + 引导文案，玻璃卡片包裹） =================

// ================= 设置页 =================
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenApi: () -> Unit) {
    // 微信式设置：主页只有分类条目，点击进入子页；返回键先回主页再退出
    var section by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = section != null) { section = null }

    AnimatedContent(
        targetState = section,
        transitionSpec = {
            val fwd = targetState != null
            if (fwd) {
                (slideInHorizontally(tween(280, easing = EaseNav)) { it / 5 } +
                        fadeIn(tween(280, easing = EaseNav))) togetherWith
                        (slideOutHorizontally(tween(220, easing = EaseNav)) { -it / 5 } +
                                fadeOut(tween(220, easing = EaseNav)))
            } else {
                (slideInHorizontally(tween(280, easing = EaseNav)) { -it / 5 } +
                        fadeIn(tween(280, easing = EaseNav))) togetherWith
                        (slideOutHorizontally(tween(220, easing = EaseNav)) { it / 5 } +
                                fadeOut(tween(220, easing = EaseNav)))
            }
        },
        label = "settingsNav"
    ) { s ->
        when (s) {
            null -> SettingsHome(onBack, onOpenSection = { section = it })
            "account" -> SettingsAccountSection(onBack = { section = null })
            "general" -> SettingsGeneralSection(
                onBack = { section = null },
                onOpenApi = onOpenApi,
                onOpenSection = { section = it }
            )
            "appearance" -> SettingsAppearanceSection(onBack = { section = null }, onOpenSection = { section = it })
            "more" -> SettingsMoreSection(
                onBack = { section = null },
                onOpenApi = onOpenApi,
                onOpenSection = { section = it }
            )
            "personalize" -> PersonalizeSection(onBack = { section = null })
            "plugins" -> PluginsSection(onBack = { section = null })
            "privacy" -> PrivacyPolicyPage(onBack = { section = null })
            else -> SettingsSyncSection(onBack = { section = null })
        }
    }
}

/** 设置主页：分类入口 + 底部励志标语 */

@Composable
internal fun SettingsHome(onBack: () -> Unit, onOpenSection: (String) -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("设置", onBack)
        Spacer(Modifier.height(16.dp))

        GlassMenuButton(
            "账号与安全",
            if (com.island.quiz.CloudSync.isSignedIn()) com.island.quiz.CloudSync.accountName()
            else "未登录 · 邮箱验证码登录",
            icon = "person", tint = AccentGreen
        ) { onOpenSection("account") }
        Spacer(Modifier.height(10.dp))
        GlassMenuButton("外观", "深浅色 · 自定义背景图", icon = "sparkle", tint = AccentGold) { onOpenSection("appearance") }
        Spacer(Modifier.height(10.dp))
        GlassMenuButton("个性化", "科目 · 字体大小 · 界面语言", icon = "image", tint = AccentPurple) { onOpenSection("personalize") }
        Spacer(Modifier.height(10.dp))
        GlassMenuButton(
            "通用",
            if (DaoLingState.enabled) "通知 · 存储空间 · 岛灵已开启" else "通知 · 存储空间 · 未成年人模式",
            icon = "gear", tint = AccentBlue
        ) { onOpenSection("general") }
        Spacer(Modifier.height(10.dp))
        GlassMenuButton("更多", "插件 · 接入 API · 隐私政策", icon = "puzzle", tint = AccentBlue) { onOpenSection("more") }
        Spacer(Modifier.height(30.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("愿刷过的每道题", color = TextSecondary, fontSize = 13.sp, lineHeight = 22.sp)
            Text("都成为你上岸的台阶", color = TextSecondary, fontSize = 13.sp, lineHeight = 22.sp)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 账号与安全：账号信息 + 设置密码 + 切换/退出登录 */

@Composable
internal fun SettingsAccountSection(onBack: () -> Unit) {
    val context = LocalContext.current
    var showResetSheet by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("账号与安全", onBack)
        Spacer(Modifier.height(16.dp))

        if (com.island.quiz.CloudSync.isSignedIn()) {
            // ① 账号信息（名称、ID=登录邮箱）
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassGlowIcon("person", AccentGreen)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            com.island.quiz.CloudSync.accountName().ifBlank { "未命名用户" },
                            color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "ID（绑定邮箱）：${com.island.quiz.CloudSync.accountName()}",
                            color = TextSecondary, fontSize = 11.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // ② 修改密码
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f, onClick = { showResetSheet = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("修改密码", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("›", color = TextSecondary, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            // ③ 修改绑定邮箱（说明：云端数据按邮箱隔离，换邮箱 = 用新邮箱重新验证登录）
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f, onClick = {
                AppToast.show("数据按邮箱隔离：请用「切换账号」以新邮箱验证码登录")
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("修改绑定邮箱", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("›", color = TextSecondary, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            // ④ 切换账号
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f, onClick = {
                com.island.quiz.CloudSync.signOut(context)
                GuestState.clear(context)
                AppToast.show("已退出，请用另一个邮箱登录")
            }) {
                Text("切换账号", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            // ⑤ 退出登录
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f, onClick = {
                com.island.quiz.CloudSync.signOut(context)
                GuestState.clear(context)
                AppToast.show("已退出登录")
            }) {
                Text("退出登录", color = AccentRed, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.10f, onClick = {
                GuestState.clear(context)
                AppToast.show("请登录或注册云端账号")
            }) {
                Text("登录 / 注册", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showResetSheet) {
        OverlayBus.show { dismiss ->
            PasswordResetSheet(
                email = com.island.quiz.CloudSync.accountName(),
                onDone = { msg -> AppToast.show(msg); showResetSheet = false; dismiss() }
            )
        }
    }
}

/** 通用：震动反馈 + 岛灵语音 */

@Composable
internal fun SettingsGeneralSection(
    onBack: () -> Unit,
    onOpenApi: () -> Unit,
    onOpenSection: (String) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE) }

    // 通知
    var notifOn by remember { mutableStateOf(prefs.getBoolean("notifications_enabled", false)) }
    var notifPersonal by remember { mutableStateOf(prefs.getBoolean("notifications_personal", true)) }
    // 未成年人模式
    var minorMode by remember { mutableStateOf(prefs.getBoolean("minor_mode", false)) }
    // 岛灵语音子项
    var voiceAutoSend by remember { mutableStateOf(false) }
    var fullScreenVoice by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        voiceAutoSend = prefs.getBoolean("voiceAutoSend", false)
        fullScreenVoice = prefs.getBoolean("is_full_screen_voice", true)
    }
    // 岛灵首次开启提示
    var showApiHint by remember { mutableStateOf(false) }
    // 存储空间
    var storageInfo by remember { mutableStateOf("正在计算…") }
    var clearing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            fun sizeOf(f: File): Long =
                if (f.isFile) f.length() else f.walk().filter { it.isFile }.sumOf { it.length() }
            val cache = sizeOf(context.cacheDir)
            val cloud = sizeOf(File(context.filesDir, "cloud_papers"))
            val covers = sizeOf(File(context.filesDir, "novels_text"))
            storageInfo = "缓存 %.1f MB · 云端题库 %.1f MB · 书架封面 %.1f MB"
                .format(cache / 1e6, cloud / 1e6, covers / 1e6)
        }
    }

    fun clearCache() {
        if (clearing) return
        clearing = true
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            var freed = 0L
            context.cacheDir.listFiles()?.forEach { f ->
                freed += if (f.isDirectory) f.walk().filter { it.isFile }.sumOf { it.length() } else f.length()
                runCatching { f.deleteRecursively() }
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                clearing = false
                storageInfo = "缓存已清理 %.1f MB".format(freed / 1e6)
                AppToast.show("已清理 %.1f MB 缓存".format(freed / 1e6))
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("通用", onBack)
        Spacer(Modifier.height(16.dp))

        // ---- 通知（新增）----
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassGlowIcon("bell", AccentBlue)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("通知", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (notifOn) "已开启 · 可个性化提醒刷题节奏" else "已关闭 · 刷题节奏提醒不会推送",
                        color = if (notifOn) AccentBlue else TextSecondary, fontSize = 12.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                SwitchGlass(notifOn) { on ->
                    notifOn = on
                    prefs.edit().putBoolean("notifications_enabled", on).apply()
                }
            }
        }
        // 子开关：仅在通知开启时显示
        androidx.compose.animation.AnimatedVisibility(
            visible = notifOn,
            enter = fadeIn(tween(200, easing = TasteMotion.Ease)) +
                    slideInVertically(tween(TasteMotion.IN, easing = TasteMotion.Ease)) { -it / 6 },
            exit = fadeOut(tween(180, easing = TasteMotion.Ease)) +
                    slideOutVertically(tween(TasteMotion.OUT, easing = TasteMotion.Ease)) { -it / 6 }
        ) {
            Column {
                Spacer(Modifier.height(10.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("个性化通知", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "提醒刷题节奏 · 多久没有刷题了",
                                color = TextSecondary, fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        SwitchGlass(notifPersonal) { on ->
                            notifPersonal = on
                            prefs.edit().putBoolean("notifications_personal", on).apply()
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 存储空间（新增）----
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassGlowIcon("doc", AccentGold)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("存储空间", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(storageInfo, color = TextSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = { clearCache() }) {
                    Text(
                        if (clearing) "清理中…" else "清理缓存",
                        color = AccentBlue, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 未成年人模式（新增，占位）----
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassGlowIcon("shield", AccentGreen)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("未成年人模式", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (minorMode) "已开启 · 内容限制将在后续版本提供"
                        else "已关闭 · 该模式规划中，开启暂不影响功能",
                        color = TextSecondary, fontSize = 12.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                SwitchGlass(minorMode) { on ->
                    minorMode = on
                    prefs.edit().putBoolean("minor_mode", on).apply()
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 岛灵学习助手（总开关 + 子开关联动）----
        GlassCard(
            Modifier
                .fillMaxWidth()
                .border(1.5.dp, AccentPurple.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassGlowIcon("wave", AccentPurple)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("岛灵语音助手", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (DaoLingState.enabled) "已开启 · 悬浮搭档 + 小说朗读"
                        else "已关闭 · 开启后显示悬浮搭档，并解锁小说朗读",
                        color = if (DaoLingState.enabled) AccentPurple else TextSecondary, fontSize = 12.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                SwitchGlass(DaoLingState.enabled) { on ->
                    DaoLingState.enabled = on
                    prefs.edit().putBoolean("daoling_enabled", on).apply()
                    if (on && !prefs.getBoolean("daoling_api_hint_shown", false)) {
                        showApiHint = true   // 首次开启：提醒需要接入 API
                    }
                }
            }
        }
        // 子开关：仅在岛灵开启时显示
        androidx.compose.animation.AnimatedVisibility(
            visible = DaoLingState.enabled,
            enter = fadeIn(tween(200, easing = TasteMotion.Ease)) +
                    slideInVertically(tween(TasteMotion.IN, easing = TasteMotion.Ease)) { -it / 6 },
            exit = fadeOut(tween(180, easing = TasteMotion.Ease)) +
                    slideOutVertically(tween(TasteMotion.OUT, easing = TasteMotion.Ease)) { -it / 6 }
        ) {
            Column {
                Spacer(Modifier.height(10.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("语音自动发送", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (voiceAutoSend) "已开启 · 识别出字后直接发送"
                                else "已关闭 · 识别出字后先填入输入框，确认再发",
                                color = if (voiceAutoSend) AccentGreen else TextSecondary, fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        SwitchGlass(voiceAutoSend) { on ->
                            voiceAutoSend = on
                            prefs.edit().putBoolean("voiceAutoSend", on).apply()
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("全屏展开语音界面", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (fullScreenVoice) "已开启 · 长按岛灵从球的位置展开全屏光幕"
                                else "已关闭 · 对讲机模式：按住球说话，松手识别",
                                color = if (fullScreenVoice) AccentPurple else TextSecondary, fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        SwitchGlass(fullScreenVoice) { on ->
                            fullScreenVoice = on
                            prefs.edit().putBoolean("is_full_screen_voice", on).apply()
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 云端同步（移入通用）----
        GlassMenuButton("云端同步", "云端题库与刷题记录", icon = "wifi", tint = AccentBlue) {
            onOpenSection("sync")
        }
        Spacer(Modifier.height(24.dp))
    }

    // 首次开启岛灵：提醒需接入 API
    if (showApiHint) {
        AlertDialog(
            onDismissRequest = {
                showApiHint = false
                prefs.edit().putBoolean("daoling_api_hint_shown", true).apply()
            },
            title = { Text("岛灵需要接入 API", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "岛灵的智能回答依赖大模型接口。请到「更多 → 接入 API」配置服务商后，岛灵才能完整回答问题；未配置时它仍可进行本地语音识别。",
                    color = TextSecondary, fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showApiHint = false
                    prefs.edit().putBoolean("daoling_api_hint_shown", true).apply()
                    onOpenApi()
                }) { Text("去接入 API", color = AccentBlue) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showApiHint = false
                    prefs.edit().putBoolean("daoling_api_hint_shown", true).apply()
                }) { Text("知道了", color = TextSecondary) }
            },
            containerColor = if (Pal.dark) Color(0xFF1B212C) else Color(0xFFFCFCFE)
        )
    }
}

/** 外观：主题模式 */

@Composable
internal fun SettingsAppearanceSection(onBack: () -> Unit, onOpenSection: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("外观", onBack)
        Spacer(Modifier.height(16.dp))
        ThemePickerCard()
        Spacer(Modifier.height(14.dp))
        GlassMenuButton("自定义背景图", "用自己的照片当 App 底色", icon = "image", tint = AccentPurple) {
            onOpenSection("personalize")
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 云端同步：云端题库与记录 */

@Composable
internal fun SettingsSyncSection(onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("云端同步", onBack)
        Spacer(Modifier.height(16.dp))
        CloudSyncCard()
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 云端同步卡片：邮箱验证码登录（新邮箱自动注册）→ 一键拉取云端题库。
 * 登录状态读取 CloudSync.session（Compose 可观察），网络全部走 Dispatchers.IO。
 */

@Composable
internal fun CloudSyncCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(0) }
    var verificationId by remember { mutableStateOf("") }
    var isExistingUser by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val signedIn = com.island.quiz.CloudSync.isSignedIn()
    var showImgWeb by remember { mutableStateOf(false) }
    var showPackWeb by remember { mutableStateOf(false) }
    var showDelBank by remember { mutableStateOf(false) }
    var packVer by remember { mutableStateOf(com.island.quiz.BankPack.localVersion(context)) }
    var packCount by remember { mutableStateOf(com.island.quiz.data.Store.localPaperFileCount()) }

    // 云端题库包 ↔ 手机本地文件（pack.json 或单份题库都能吃）
    val packPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        GlobalBusy.show("正在导入题库包…")
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw Exception("文件读不出来")
                    val text = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                        java.util.zip.GZIPInputStream(bytes.inputStream()).use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    } else String(bytes, Charsets.UTF_8)
                    com.island.quiz.BankPack.importJson(context, text) { GlobalBusy.show(it) }
                }
                GlobalBusy.hide()
                packVer = com.island.quiz.BankPack.localVersion(context)
                packCount = com.island.quiz.data.Store.localPaperFileCount()
                AppToast.show(
                    if (r.added == 0) "题库包已是最新（${r.total} 套）"
                    else "导入完成：新增 ${r.added} 套 · 跳过 ${r.skipped} 套"
                )
            } catch (e: Exception) {
                GlobalBusy.hide()
                AppToast.show(e.message ?: "导入失败")
            } finally {
                busy = false
            }
        }
    }

    @Composable
    fun androidx.compose.foundation.layout.RowScope.glassButton(text: String, enabled: Boolean = true, tint: Color = AccentBlue, onClick: () -> Unit) {
        GlassCard(
            Modifier.weight(1f).height(46.dp), corner = 16.dp,
            innerPadding = 0.dp, baseAlpha = if (enabled) 0.10f else 0.04f,
            onClick = if (enabled) onClick else null
        ) {
            Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                Text(text, color = if (enabled) tint else TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    @Composable
    fun inputBox(value: String, hint: String, onChange: (String) -> Unit) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(GlassFill.copy(alpha = 0.07f))
                .border(1.dp, GlassFill.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (value.isEmpty()) Text(hint, color = TextSecondary, fontSize = 13.sp)
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassGlowIcon("sparkle", AccentGreen)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("云端题库", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (signedIn) "已登录：${com.island.quiz.CloudSync.accountName()}" else "未登录 · 任意邮箱收验证码即可",
                        color = if (signedIn) AccentGreen else TextSecondary, fontSize = 12.sp
                    )
                }
            }

            if (!signedIn) {
                Spacer(Modifier.height(14.dp))
                // 登录方式：0=验证码登录（新邮箱自动注册） 1=密码登录 2=忘记/设置密码
                inputBox(email, if (mode == 2) "输入注册过的邮箱" else "输入邮箱（新邮箱自动注册）") {
                    if (it.length <= 64) email = it.trim()
                }
                when (mode) {
                    0 -> {
                        if (verificationId.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            inputBox(code, "输入邮箱收到的验证码") { if (it.length <= 8) code = it.trim() }
                            Spacer(Modifier.height(10.dp))
                            inputBox(password, "设置密码（选填，之后可密码直登）") {
                                if (it.length <= 32) password = it
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (verificationId.isEmpty()) {
                                glassButton("发送验证码", enabled = !busy && email.contains('@')) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val (vid, isUser) = withContext(Dispatchers.IO) {
                                                com.island.quiz.CloudSync.sendOtp(email)
                                            }
                                            verificationId = vid
                                            isExistingUser = isUser
                                            AppToast.show("验证码已发送至邮箱，请查收")
                                        } catch (e: Exception) {
                                            AppToast.show(e.message ?: "发送失败")
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            } else {
                                glassButton("重新发送", enabled = !busy) {
                                    verificationId = ""
                                    code = ""
                                }
                                glassButton("验证并登录", enabled = !busy && code.length >= 4) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            var pwOk: Boolean? = null
                                            val s = withContext(Dispatchers.IO) {
                                                com.island.quiz.CloudSync.verifyAndSignIn(
                                                    context, email, verificationId, code,
                                                    isExistingUser, password.ifBlank { null }
                                                ) { pwOk = it }
                                            }
                                            GuestState.clear(context)
                                            AppToast.show(
                                                when {
                                                    password.isBlank() -> "已登录：${s.account}"
                                                    pwOk == true -> "已登录，密码已设置"
                                                    else -> "已登录，但密码设置未生效，请到「我的 → 账号」重试"
                                                }
                                            )
                                            verificationId = ""; code = ""; email = ""; password = ""
                                        } catch (e: Exception) {
                                            AppToast.show(e.message ?: "登录失败")
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        Spacer(Modifier.height(10.dp))
                        inputBox(password, "输入密码") { if (it.length <= 32) password = it }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            glassButton("密码登录", enabled = !busy && email.contains('@') && password.isNotBlank()) {
                                busy = true
                                scope.launch {
                                    try {
                                        val s = withContext(Dispatchers.IO) {
                                            com.island.quiz.CloudSync.signInWithPassword(context, email, password)
                                        }
                                        GuestState.clear(context)
                                        AppToast.show("已登录：${s.account}")
                                        email = ""; password = ""
                                    } catch (e: Exception) {
                                        AppToast.show(e.message ?: "登录失败")
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        if (verificationId.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            inputBox(code, "输入邮箱收到的验证码") { if (it.length <= 8) code = it.trim() }
                            Spacer(Modifier.height(10.dp))
                            inputBox(password, "设置新密码（至少 6 位）") { if (it.length <= 32) password = it }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (verificationId.isEmpty()) {
                                glassButton("发送重置验证码", enabled = !busy && email.contains('@')) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            // 必须接住 sendResetOtp 返回的 verification_id：
                                            // 之前写死 "reset" 并把真实 ID 丢掉，服务端校验必然失败
                                            verificationId = withContext(Dispatchers.IO) {
                                                com.island.quiz.CloudSync.sendResetOtp(email)
                                            }
                                            AppToast.show("重置验证码已发送，请查收")
                                        } catch (e: Exception) {
                                            AppToast.show(e.message ?: "发送失败")
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            } else {
                                glassButton("重新发送", enabled = !busy) {
                                    verificationId = ""
                                    code = ""
                                }
                                glassButton("设新密码并登录", enabled = !busy && code.length >= 4 && password.length >= 6) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val s = withContext(Dispatchers.IO) {
                                                com.island.quiz.CloudSync.resetPassword(
                                                    context, email, verificationId, code, password
                                                )
                                            }
                                            GuestState.clear(context)
                                            AppToast.show("密码已设置，已登录：${s.account}")
                                            verificationId = ""; code = ""; email = ""; password = ""
                                        } catch (e: Exception) {
                                            AppToast.show(e.message ?: "设置失败")
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    val modes = listOf("验证码登录" to 0, "密码登录" to 1, "忘记密码" to 2)
                    modes.forEachIndexed { i, (label, m) ->
                        if (i > 0) Text(" · ", color = TextSecondary.copy(alpha = 0.5f), fontSize = 12.sp)
                        Text(
                            label,
                            color = if (mode == m) AccentBlue else TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (mode == m) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.clickable { mode = m; verificationId = ""; code = ""; password = "" }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "每人用各自邮箱登录，题库与记录相互独立；用与电脑控制台相同的邮箱登录可拉取其上传的题库。",
                    color = TextSecondary.copy(alpha = 0.8f), fontSize = 11.sp, lineHeight = 17.sp
                )
            } else {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    glassButton("同步云端题库", enabled = !busy) {
                        busy = true
                        GlobalBusy.show("正在连接云端…")
                        scope.launch {
                            try {
                                val r = withContext(Dispatchers.IO) {
                                    com.island.quiz.CloudSync.syncFromCloud { GlobalBusy.show(it) }
                                }
                                // 云端题库包改后台下载：排队即返回，完成发通知（不阻塞本同步）
                                com.island.quiz.BackgroundDownloads.enqueueBank(context)
                                GlobalBusy.hide()
                                packVer = com.island.quiz.BankPack.localVersion(context)
                                packCount = com.island.quiz.data.Store.localPaperFileCount()
                                AppToast.show(
                                    if (r.added + r.updated == 0) "云端题库已全部同步（${r.skipped} 个无需更新）"
                                    else "同步完成：新增 ${r.added} · 更新 ${r.updated} · 无变化 ${r.skipped}"
                                )
                            } catch (e: Exception) {
                                GlobalBusy.hide()
                                AppToast.show(e.message ?: "同步失败")
                            } finally {
                                busy = false
                            }
                        }
                    }
                    glassButton("退出登录", enabled = !busy, tint = AccentRed) {
                        com.island.quiz.CloudSync.signOut(context)
                        GuestState.clear(context)
                        AppToast.show("已退出云端账号")
                    }
                }
            }

            // ===== 云端题库包：300 套卷不随安装包发布，登录与否都能用 =====
            Spacer(Modifier.height(12.dp))
            Text("题库源：钉考题库 · 464 套卷（按原批次分卷，含配图）", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                glassButton("下载题库+配图", enabled = !busy) {
                    showPackWeb = true
                }
                glassButton("导入包文件", enabled = !busy, tint = AccentGreen) {
                    packPicker.launch(arrayOf("*/*"))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                glassButton("官方网站", enabled = true) {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://shuatidao.zhaohuai.top/")
                            )
                        )
                    }
                }
                glassButton("删除题库", enabled = !busy && packCount > 0, tint = AccentRed) {
                    showDelBank = true
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (packCount > 0) "本地已有 $packCount 套题库（含云端下载）· 题库包 v$packVer"
                else "题库包尚未导入；导入后 464 套卷会出现在「做题」页",
                color = TextSecondary.copy(alpha = 0.8f), fontSize = 11.sp, lineHeight = 17.sp
            )
            if (showImgWeb) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { showImgWeb = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    com.island.quiz.ui.PackWebDownloader(
                        url = "https://zhaohuai.top/api/authproxy/apk/img-dl.html?v=3",
                        onImported = { msg -> showImgWeb = false; AppToast.show(msg) },
                        onError = { msg -> showImgWeb = false; AppToast.show(msg) },
                        onDismiss = { showImgWeb = false },
                        imgMode = true,
                        appCtx = context
                    )
                }
            }
            if (showDelBank) {
                AlertDialog(
                    onDismissRequest = { showDelBank = false },
                    containerColor = if (Pal.dark) Color(0xFF1C222B) else Color(0xFFFFFFFF),
                    title = { Text("删除已下载题库", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
                    text = {
                        Text(
                            "将删除本地全部 $packCount 套云端题库及配图缓存（手动导入的文件保留）。学习记录、收藏不会删除。删除后可重新下载。",
                            color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            showDelBank = false
                            val n = com.island.quiz.data.Store.deleteAllCloudPapers()
                            // 版本记录归零后触发配图缓存清理（复用 clearImgCachesIfPackVersionChanged 的版本比对逻辑）
                            com.island.quiz.BankPack.resetVersion(context)
                            runCatching { com.island.quiz.ui.PackWebBridge.clearImgCachesIfPackVersionChanged(context) }
                            packVer = 0
                            packCount = com.island.quiz.data.Store.localPaperFileCount()
                            AppToast.show("已删除 $n 套题库")
                        }) { Text("删除", color = AccentRed, fontWeight = FontWeight.SemiBold) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDelBank = false }) { Text("取消", color = TextSecondary) }
                    }
                )
            }
            if (showPackWeb) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { showPackWeb = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    com.island.quiz.ui.PackWebDownloader(
                        url = "https://zhaohuai.top/api/authproxy/apk/pack-dl.html?v=12",
                        appCtx = context,
                        onImported = { msg ->
                            showPackWeb = false
                            packVer = com.island.quiz.BankPack.localVersion(context)
                            packCount = com.island.quiz.data.Store.localPaperFileCount()
                            AppToast.show(msg)
                        },
                        onError = { msg -> showPackWeb = false; AppToast.show(msg) },
                        onDismiss = { showPackWeb = false }
                    )
                }
            }
        }
    }
}

/**
 * 云端账号卡：已登录显示账号 + 切换账号 / 退出登录；
 * 本地模式显示未登录状态 + 「登录 / 注册」入口（清掉游客标记即回登录页）。
 */

@Composable
internal fun AccountCard() {
    val context = LocalContext.current
    val signedIn = com.island.quiz.CloudSync.isSignedIn()

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassGlowIcon("person", if (signedIn) AccentGreen else TextSecondary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (signedIn) com.island.quiz.CloudSync.accountName() else "本地模式 · 未登录",
                    color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (signedIn) "云端账号已登录 · 题库与记录已关联" else "未登录也能刷题，登录后可跨设备同步",
                    color = if (signedIn) AccentGreen else TextSecondary, fontSize = 12.sp
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (signedIn) {
                GlassCard(
                    Modifier.weight(1f).height(44.dp), corner = 14.dp, baseAlpha = 0.05f,
                    innerPadding = 0.dp,
                    onClick = {
                        OverlayBus.show { dismiss ->
                            PasswordResetSheet(
                                email = com.island.quiz.CloudSync.accountName(),
                                onDone = { msg -> AppToast.show(msg); dismiss() }
                            )
                        }
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                        Text("设置密码", color = AccentGold, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(44.dp), corner = 14.dp, baseAlpha = 0.05f,
                    innerPadding = 0.dp,
                    onClick = {
                        com.island.quiz.CloudSync.signOut(context)
                        com.island.quiz.ui.GuestState.clear(context)
                        AppToast.show("已退出，请用另一个邮箱登录")
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                        Text("切换账号", color = AccentBlue, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(44.dp), corner = 14.dp, baseAlpha = 0.05f,
                    innerPadding = 0.dp,
                    onClick = {
                        com.island.quiz.CloudSync.signOut(context)
                        com.island.quiz.ui.GuestState.clear(context)
                        AppToast.show("已退出登录")
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                        Text("退出登录", color = AccentRed, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                GlassCard(
                    Modifier.weight(1f).height(44.dp), corner = 14.dp, baseAlpha = 0.10f,
                    innerPadding = 0.dp,
                    onClick = {
                        com.island.quiz.ui.GuestState.clear(context)
                        AppToast.show("请登录或注册云端账号")
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                        Text("登录 / 注册", color = AccentBlue, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** 主题选择：浅色 / 深色 / 跟随系统（默认跟随系统，选择即持久化） */

@Composable
internal fun ThemePickerCard() {
    val context = LocalContext.current
    GlassCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                "浅色" to ThemeStore.MODE_LIGHT,
                "深色" to ThemeStore.MODE_DARK,
                "跟随系统" to ThemeStore.MODE_SYSTEM
            ).forEach { (label, mode) ->
                val active = ThemeStore.mode == mode
                GlassCard(
                    Modifier.weight(1f).height(52.dp),
                    corner = 15.dp,
                    baseAlpha = if (active) 0.16f else 0.05f,
                    innerPadding = 0.dp,
                    onClick = {
                        ThemeStore.setMode(context, mode)
                        AppToast.show(
                            when (mode) {
                                ThemeStore.MODE_LIGHT -> "已切换浅色"
                                ThemeStore.MODE_DARK -> "已切换深色"
                                else -> "已跟随系统"
                            }
                        )
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
                        Text(
                            label,
                            color = if (active) AccentBlue else TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

/**
 * 多 API 接入管理卡（参考 Codex++）：绑定多家服务商，当前首选失败时自动切换下一家，
 * 问答不中断。卡片默认折叠只显示名称+模型，点开展开编辑，保持设置页紧凑。
 */

@Composable
internal fun ApiProfilesCard() {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(com.island.quiz.ApiConfig.loadProfiles(context)) }
    var failover by remember { mutableStateOf(com.island.quiz.ApiConfig.failoverEnabled(context)) }
    var activeId by remember { mutableStateOf(com.island.quiz.ApiConfig.activeProfileId(context)) }
    var expandedId by remember { mutableStateOf<String?>(activeId.ifBlank { null }) }

    fun persist(list: List<com.island.quiz.ApiConfig.ApiProfile>, newActive: String? = null) {
        profiles = list
        if (newActive != null) {
            activeId = newActive
            com.island.quiz.ApiConfig.setActiveProfile(context, newActive)
        }
        com.island.quiz.ApiConfig.saveProfiles(context, list)
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("多 API 接入", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "绑定多家服务商，当前首选失败（额度/网络/模型）时自动切换下一家，问答不中断。",
            color = TextSecondary, fontSize = 11.5.sp, lineHeight = 17.sp
        )
        Spacer(Modifier.height(12.dp))

        // 自动切换总开关
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("失败自动切换", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (failover) "首选失败时按顺序尝试下一家" else "只使用当前首选那一家",
                    color = TextSecondary, fontSize = 11.sp
                )
            }
            SwitchGlass(failover) {
                failover = it
                com.island.quiz.ApiConfig.setFailoverEnabled(context, it)
            }
        }

        // 服务商列表
        if (profiles.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            profiles.forEachIndexed { idx, p ->
                ProfileEditorCard(
                    profile = p,
                    expanded = expandedId == p.id,
                    isActive = activeId == p.id,
                    onToggleExpand = { expandedId = if (expandedId == p.id) null else p.id },
                    onToggleEnabled = { en ->
                        persist(profiles.map { if (it.id == p.id) it.copy(enabled = en) else it })
                    },
                    onSave = { updated ->
                        persist(profiles.map { if (it.id == p.id) updated else it }, updated.id)
                    },
                    onDelete = {
                        val rest = profiles.filter { it.id != p.id }
                        // 删掉的是首选时，把首选让给下一家；没有下一家就清空首选
                        if (activeId == p.id) persist(rest, rest.firstOrNull()?.id ?: "")
                        else persist(rest)
                        if (expandedId == p.id) expandedId = null
                    }
                )
                if (idx != profiles.lastIndex) Spacer(Modifier.height(8.dp))
            }
        }

        // 添加服务商：预设一键带出地址和默认模型，展开后填 Key 即可
        Spacer(Modifier.height(12.dp))
        Text("添加服务商（点一下加入，再展开填 Key）", color = TextSecondary, fontSize = 11.5.sp)
        Spacer(Modifier.height(7.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(com.island.quiz.ApiConfig.PROVIDERS) { pr ->
                GlassCard(corner = 12.dp, baseAlpha = 0.05f, innerPadding = 0.dp, onClick = {
                    val np = com.island.quiz.ApiConfig.ApiProfile(
                        id = com.island.quiz.ApiConfig.ApiProfile.newId(),
                        label = pr.name,
                        baseUrl = pr.baseUrl,
                        apiKey = "",
                        model = pr.defaultModel,
                        enabled = true
                    )
                    // 还没有有效首选时，让新加的当首选
                    val makeActive = activeId.isBlank() || profiles.none { it.id == activeId }
                    persist(profiles + np, if (makeActive) np.id else null)
                    expandedId = np.id
                    AppToast.show("已添加 ${pr.name}，展开填入 API Key")
                }) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text("+ ${pr.name}", color = AccentBlue, fontSize = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "⚠ Key 保存在本机应用私有目录，请勿在他人设备上配置；关闭「接入 API」开关后不再发出任何上游请求。",
            color = TextSecondary.copy(alpha = 0.75f), fontSize = 10.5.sp, lineHeight = 16.sp
        )
    }
}

/** 单家服务商的可折叠编辑卡：折叠显示开关+名称+模型，展开可改地址/Key/模型并验证、保存、删除 */

@Composable
internal fun ProfileEditorCard(
    profile: com.island.quiz.ApiConfig.ApiProfile,
    expanded: Boolean,
    isActive: Boolean,
    onToggleExpand: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (com.island.quiz.ApiConfig.ApiProfile) -> Unit,
    onDelete: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var baseUrl by remember(profile.id) { mutableStateOf(profile.baseUrl) }
    var apiKey by remember(profile.id) { mutableStateOf(profile.apiKey) }
    var model by remember(profile.id) { mutableStateOf(profile.model) }
    var busy by remember { mutableStateOf(false) }
    var statusOk by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var allModels by remember(profile.id) { mutableStateOf<List<String>>(emptyList()) }
    var fetchBusy by remember { mutableStateOf(false) }
    val chevRot by animateFloatAsState(if (expanded) 90f else 0f, tween(200, easing = EaseNav), label = "chev")

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GlassFill.copy(alpha = if (isActive) 0.08f else 0.04f))
            .border(
                1.dp,
                if (isActive) AccentBlue.copy(alpha = 0.4f) else GlassFill.copy(alpha = 0.12f),
                RoundedCornerShape(16.dp)
            )
    ) {
        // 折叠头
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SwitchGlass(profile.enabled) { onToggleEnabled(it) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        profile.label, color = TextPrimary, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isActive) {
                        Spacer(Modifier.width(6.dp))
                        Pill("首选", AccentBlue)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    profile.model.ifBlank { "未设模型" },
                    color = TextSecondary, fontSize = 11.sp, maxLines = 1
                )
            }
            Box(Modifier.graphicsLayer { rotationZ = chevRot }) {
                TabIcon("chevronRight", active = true, size = 15.dp, tint = TextSecondary)
            }
        }

        // 展开编辑区
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(200, easing = EaseNav)) + expandVertically(tween(220, easing = EaseNav)),
            exit = fadeOut(tween(150, easing = EaseNav)) + shrinkVertically(tween(170, easing = EaseNav))
        ) {
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                apiField(baseUrl, "Base URL，如 https://api.openai.com/v1") { if (it.length <= 200) baseUrl = it.trim() }
                // 公益 / 中转聚合站常有备用域名：主地址不可用时一键切换
                val preset = com.island.quiz.ApiConfig.providerOf(baseUrl)
                val backup = preset?.backupUrl.orEmpty()
                val backupHost = backup.removePrefix("https://").removePrefix("http://")
                if (backup.isNotBlank() && backupHost.isNotBlank() && !baseUrl.contains(backupHost)) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AccentGold.copy(alpha = 0.12f))
                            .border(1.dp, AccentGold.copy(alpha = 0.30f), RoundedCornerShape(50))
                            .clickable { baseUrl = backup }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "备用地址 $backupHost · 点此切换",
                            color = AccentGold, fontSize = 10.5.sp
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                apiField(apiKey, "API Key（仅保存在本机，不上传不落日志）", secret = true) { if (it.length <= 200) apiKey = it }
                val known = com.island.quiz.ApiConfig.fallbackModels(baseUrl)
                val freeOnes = com.island.quiz.ApiConfig.freeModels(baseUrl)
                // 拉取到的全量模型优先于预设清单；拉不到就显示预设那几个
                val shownModels = if (allModels.isNotEmpty()) allModels else known
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("模型（点选设为默认）", color = TextSecondary, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (fetchBusy) "拉取中…" else "拉取全部模型",
                        color = if (fetchBusy) TextSecondary else AccentBlue,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable(enabled = !fetchBusy) {
                            fetchBusy = true
                            scope.launch {
                                runCatching {
                                    com.island.quiz.ApiConfig.fetchModels(baseUrl.trim(), apiKey.trim())
                                }.onSuccess { list ->
                                    allModels = com.island.quiz.ApiConfig.sanitizeModels(list)
                                    AppToast.show("已拉取 ${allModels.size} 个模型")
                                }.onFailure {
                                    AppToast.show(it.message ?: "模型列表拉取失败")
                                }
                                fetchBusy = false
                            }
                        }
                    )
                }
                if (shownModels.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shownModels) { m ->
                            val act = model == m
                            // 免费判定：预设白名单 + 名字里带 free（聚合站通用约定），其余按付费标
                            val free = m in freeOnes || m.lowercase().contains("free")
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (act) AccentBlue.copy(alpha = 0.18f) else GlassFill.copy(alpha = 0.06f))
                                    .border(
                                        1.dp,
                                        if (act) AccentBlue.copy(alpha = 0.4f) else GlassFill.copy(alpha = 0.12f),
                                        RoundedCornerShape(50)
                                    )
                                    .clickable { model = m }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    m + if (free) " · 免费" else " · 付费",
                                    color = if (act) AccentBlue else if (free) AccentGreen else TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "免费 / 付费按站点公开信息粗标，实际以该站价格页为准。",
                        color = TextSecondary.copy(alpha = 0.7f), fontSize = 10.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                apiField(model, "默认模型代号") { if (it.length <= 100) model = it.trim() }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassCard(
                        Modifier.weight(1f).height(40.dp), corner = 13.dp,
                        baseAlpha = if (!busy && baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()) 0.08f else 0.03f,
                        innerPadding = 0.dp,
                        onClick = if (!busy && baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()) {
                            {
                                busy = true
                                scope.launch {
                                    try {
                                        val r = com.island.quiz.AiClient.chatWith(
                                            com.island.quiz.AiClient.Cfg(baseUrl.trim().trimEnd('/'), apiKey.trim(), model),
                                            listOf(com.island.quiz.AiClient.Msg("user", "只回复两个字：可用"))
                                        )
                                        statusOk = true
                                        statusMsg = "验证通过：实际生效 ${r.model}"
                                        if (r.model != model) model = r.model
                                        AppToast.show("模型可用：${r.model}")
                                    } catch (e: Exception) {
                                        statusOk = false
                                        statusMsg = "验证失败：${e.message ?: "未知原因"}"
                                        AppToast.show(e.message ?: "验证失败")
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        } else null
                    ) {
                        Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                            Text(
                                if (busy) "验证中…" else "验证",
                                color = if (busy) TextSecondary else AccentPurple,
                                fontSize = 13.sp, fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    GlassCard(
                        Modifier.weight(1f).height(40.dp), corner = 13.dp,
                        baseAlpha = if (!busy && baseUrl.isNotBlank()) 0.10f else 0.04f,
                        innerPadding = 0.dp,
                        onClick = if (!busy && baseUrl.isNotBlank()) {
                            {
                                val label = com.island.quiz.ApiConfig.providerOf(baseUrl)?.name
                                    ?: profile.label.ifBlank { "自定义" }
                                onSave(profile.copy(baseUrl = baseUrl, apiKey = apiKey, model = model, label = label))
                                statusOk = true
                                statusMsg = "已保存并设为首选"
                                AppToast.show("已保存 $label")
                            }
                        } else null
                    ) {
                        Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "保存",
                                color = if (busy || baseUrl.isBlank()) TextSecondary else AccentGreen,
                                fontSize = 13.sp, fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    GlassCard(
                        Modifier.height(40.dp), corner = 13.dp, baseAlpha = 0.04f, innerPadding = 0.dp,
                        onClick = {
                            onDelete()
                            AppToast.show("已删除 ${profile.label}")
                        }
                    ) {
                        Box(Modifier.height(40.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                            TabIcon("trash", active = true, size = 16.dp, tint = AccentRed)
                        }
                    }
                }
                if (statusMsg.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        statusMsg,
                        color = if (statusOk) AccentGreen else AccentRed,
                        fontSize = 11.sp, lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun apiField(value: String, hint: String, secret: Boolean = false, onChange: (String) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(GlassFill.copy(alpha = 0.07f))
            .border(1.dp, GlassFill.copy(alpha = 0.16f), RoundedCornerShape(15.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) Text(hint, color = TextSecondary, fontSize = 12.5.sp)
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 免责协议（玻璃 Overlay 卡片） */

@Composable
internal fun SwitchGlass(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val view = LocalView.current
    val trackW = 52.dp
    val trackH = 30.dp
    val thumbD = 24.dp
    val pad = 3.dp
    val travel = trackW - thumbD - pad * 2
    val offset by androidx.compose.animation.core.animateDpAsState(
        if (checked) travel else 0.dp,
        androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 300f),
        label = "switchOffset"
    )
    val trackColor by androidx.compose.animation.animateColorAsState(
        if (checked) AccentBlue.copy(alpha = 0.45f) else GlassFill.copy(alpha = 0.10f),
        androidx.compose.animation.core.tween(340), label = "switchColor"
    )
    val borderColor by androidx.compose.animation.animateColorAsState(
        if (checked) AccentBlue.copy(alpha = 0.6f) else GlassFill.copy(alpha = 0.15f),
        androidx.compose.animation.core.tween(340), label = "switchBorder"
    )
    Box(
        Modifier
            .width(trackW)
            .height(trackH)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .clickable {
                view.hapticTick()
                onCheckedChange(!checked)
            }
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(x = pad + offset)
                .size(thumbD)
                .clip(RoundedCornerShape(50))
                .background(Color.White)
        )
    }
}

@Composable
internal fun PasswordResetSheet(email: String, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mail by remember { mutableStateOf(email) }
    var code by remember { mutableStateOf("") }
    var pw1 by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var vid by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Box(Modifier.padding(horizontal = 20.dp)) {
        GlassPopoverCard(Modifier.fillMaxWidth(), corner = 24.dp, innerPadding = 18.dp) {
            Text("设置密码", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "向账号邮箱发送验证码，验证后设置新密码（至少 6 位）",
                color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp
            )
            Spacer(Modifier.height(12.dp))
            SimpleField(mail, "账号邮箱") { if (it.length <= 64) mail = it.trim() }
            if (sent) {
                Spacer(Modifier.height(8.dp))
                SimpleField(code, "邮箱验证码") { if (it.length <= 8) code = it.trim() }
                Spacer(Modifier.height(8.dp))
                SimpleField(pw1, "新密码（至少 6 位）", secret = true) { if (it.length <= 32) pw1 = it }
                Spacer(Modifier.height(8.dp))
                SimpleField(pw2, "确认新密码", secret = true) { if (it.length <= 32) pw2 = it }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 14.dp, baseAlpha = 0.05f,
                    innerPadding = 0.dp, onClick = { onDone("已取消") }
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text("取消", color = TextSecondary, fontSize = 14.sp)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 14.dp,
                    innerPadding = 0.dp,
                    onClick = {
                        if (busy) return@GlassCard
                        busy = true
                        scope.launch {
                            try {
                                if (!sent) {
                                    vid = withContext(Dispatchers.IO) {
                                        com.island.quiz.CloudSync.sendResetOtp(mail)
                                    }
                                    sent = true
                                    AppToast.show("验证码已发送，请查收邮箱")
                                } else {
                                    if (pw1.length < 6) { AppToast.show("新密码至少 6 位"); return@launch }
                                    if (pw1 != pw2) { AppToast.show("两次输入的密码不一致"); return@launch }
                                    withContext(Dispatchers.IO) {
                                        com.island.quiz.CloudSync.resetPassword(context, mail, vid, code, pw1)
                                    }
                                    onDone("密码已设置")
                                }
                            } catch (e: Exception) {
                                AppToast.show(e.message ?: "操作失败")
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (busy) "处理中…" else if (sent) "确认设置" else "发送验证码",
                            color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SimpleField(value: String, hint: String, secret: Boolean = false, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(hint, color = TextSecondary, fontSize = 13.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 14.sp),
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.TextFieldDefaults.colors(
            focusedContainerColor = GlassFill.copy(alpha = 0.06f),
            unfocusedContainerColor = GlassFill.copy(alpha = 0.04f),
            focusedIndicatorColor = AccentBlue.copy(alpha = 0.5f),
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = AccentBlue
        )
    )
}

/** API 接入独立页：从设置进入，协议开关 + 上游配置（Base URL / Key / 模型） */

@Composable
internal fun ActionTile(
    title: String,
    hint: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(modifier.height(56.dp), corner = 18.dp, innerPadding = 0.dp, onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().height(56.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                title, color = tint, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                hint, color = TextSecondary.copy(alpha = 0.75f), fontSize = 10.5.sp,
                maxLines = 1
            )
        }
    }
}



/** 更多：插件 · 接入 API · 隐私政策 */
@Composable
internal fun SettingsMoreSection(
    onBack: () -> Unit,
    onOpenApi: () -> Unit,
    onOpenSection: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingUpdate by remember { mutableStateOf<com.island.quiz.OnlineUpdate.UpdateInfo?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var apiOn by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(Unit) { apiOn = prefs.getBoolean("apiEnabled", false) }
    val cfgSaved = remember(apiOn) { com.island.quiz.ApiConfig.load(context) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("更多", onBack)
        Spacer(Modifier.height(16.dp))
        GlassMenuButton("插件", "题库转换 · 扩展功能", icon = "puzzle", tint = AccentBlue) { onOpenSection("plugins") }
        Spacer(Modifier.height(10.dp))
        GlassMenuButton(
            "接入 API",
            when {
                !apiOn -> "未开启 · 支持多家服务商自动切换"
                cfgSaved.baseUrl.isNotBlank() -> "已开启 · ${cfgSaved.baseUrl.removePrefix("https://").removePrefix("http://")}"
                else -> "已开启 · 尚未配置上游"
            },
            icon = "api", tint = AccentPurple, onClick = onOpenApi
        )
        Spacer(Modifier.height(10.dp))
        GlassMenuButton("隐私政策", "数据如何收集 · 存储 · 使用", icon = "doc", tint = AccentGreen) { onOpenSection("privacy") }
        Spacer(Modifier.height(10.dp))
        GlassMenuButton(
            "在线更新",
            "当前 v${com.island.quiz.BuildConfig.VERSION_NAME} · 检查新版本",
            icon = "wifi", tint = AccentBlue
        ) {
            scope.launch {
                AppToast.show("正在检查更新…")
                try {
                    val info = com.island.quiz.OnlineUpdate.check(com.island.quiz.BuildConfig.VERSION_CODE)
                    if (info == null) {
                        AppToast.show("已是最新版本 v${com.island.quiz.BuildConfig.VERSION_NAME}")
                    } else {
                        pendingUpdate = info
                    }
                } catch (e: Exception) {
                    AppToast.show(e.message ?: "检查失败，请稍后再试")
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }

    pendingUpdate?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingUpdate = null },
            // v1.28：弹窗容器色显式跟主题（Material3 默认容器色不随自定义主题切换，浅色模式下会露馅）
            containerColor = if (Pal.dark) Color(0xFF1C222B) else Color(0xFFFFFFFF),
            title = { Text("发现新版本 v${info.versionName}", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    if (info.notes.isNotBlank()) {
                        Text(info.notes, color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                        Spacer(Modifier.height(10.dp))
                    }
                    if (downloading) {
                        Text(
                            "已交给后台下载，可关闭本页；完成后通知栏会提示「点此安装」。",
                            color = TextSecondary, fontSize = 13.sp
                        )
                    } else {
                        Text(
                            "下载完成后将自动唤起安装确认，装完即新版。",
                            color = TextSecondary, fontSize = 13.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!downloading) {
                            // 后台下载：WorkManager 排队后立即关弹窗返回，进度看通知栏
                            com.island.quiz.BackgroundDownloads.enqueueApk(context, info)
                            downloading = true
                            AppToast.show("已开始后台下载，完成后通知栏提示安装")
                        }
                    }
                ) { Text(if (downloading) "后台下载中…" else "下载并安装", color = AccentBlue, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { pendingUpdate = null }) { Text("稍后", color = TextSecondary) } }
        )
    }
}