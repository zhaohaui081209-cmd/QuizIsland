package com.island.quiz

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import com.island.quiz.data.Store
import com.island.quiz.ui.AppToast
import com.island.quiz.ui.AuroraBackground
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

import com.island.quiz.ui.DockTab
import com.island.quiz.ui.GlassOverlayHost
import com.island.quiz.ui.GlassToastHost
import com.island.quiz.ui.DiscoverTab
import com.island.quiz.ui.ApiConfigScreen
import com.island.quiz.ui.EaseNav
import com.island.quiz.ui.StudyBuddyHost
import com.island.quiz.ui.UiPrefs
import com.island.quiz.ui.GlassCard
import com.island.quiz.ui.GlassDock
import com.island.quiz.ui.Haptics
import com.island.quiz.ui.MeTab
import com.island.quiz.ui.ModeSelectScreen
import com.island.quiz.ui.OverlayBus
import com.island.quiz.ui.PracticeScreen
import com.island.quiz.ui.PracticeTab
import com.island.quiz.ui.CoursesScreen
import com.island.quiz.ui.BookReaderScreen
import com.island.quiz.ui.BookNotesScreen
import com.island.quiz.ui.ChapterListScreen
import com.island.quiz.ui.NovelReaderScreen
import com.island.quiz.ui.TextNovelReaderScreen
import com.island.quiz.ui.DaoLingState
import com.island.quiz.ui.TextbookTab
import com.island.quiz.ui.QuizTheme
import com.island.quiz.ui.PrivacyGate
import com.island.quiz.ui.ReportScreen
import com.island.quiz.ui.SettingsScreen
import com.island.quiz.ui.StatsTab
import com.island.quiz.ui.SwipeBackBox
import com.island.quiz.ui.TextPrimary
import com.island.quiz.ui.TextSecondary
import com.island.quiz.ui.WrongBookScreen

class MainActivity : ComponentActivity() {

    private val notifPerm =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 边到边：状态栏 Light Content，SafeArea 由各页面 statusBarsPadding 保证
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableHighRefreshRate()
        Store.init(applicationContext)
        PairingManager.init(applicationContext)
        CloudSync.init(applicationContext)
        com.island.quiz.ui.ThemeStore.init(applicationContext)
        com.island.quiz.ui.GuestState.init(applicationContext)
        Haptics.init(applicationContext)

        // M11：LoginMorphGate.hold 是进程级单例状态，Activity 重建（转屏/回收）后若残留 true，
        // 登录页复位协程已随旧组合销毁，会永久卡在登录页 —— onCreate 统一复位。
        com.island.quiz.ui.LoginMorphGate.hold = false

        // 隐私同意门禁（商店合规）：未同意前不启动局域网服务、不发通知渠道、不申请权限。
        // 上面这些 init 只读本机文件，不产生任何对外行为，可以在同意前执行。
        val consent = getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
        val already = consent.getBoolean("privacy_agreed", false)
        if (already) startPostConsent()
        com.island.quiz.ui.UiPrefs.load(this)

        setContent {
            QuizTheme {
                AuroraBackground {
                    val uiDensity = LocalDensity.current
                    CompositionLocalProvider(
                        // 全局禁用按压涟漪：默认 ripple 在无圆角裁剪的点击区会画出直角灰色方块
                        // （dock tab / 分段切换等处「点击时出现方形阴影」的根因），改为无涟漪
                        LocalIndication provides NoIndication,
                        LocalDensity provides androidx.compose.ui.unit.Density(
                            uiDensity.density, UiPrefs.fontScale
                        )
                    ) {
                    var agreed by remember { mutableStateOf(already) }
                    if (!agreed) {
                        PrivacyGate(onAgree = {
                            consent.edit()
                                .putBoolean("privacy_agreed", true)
                                .putLong("privacy_agreed_at", System.currentTimeMillis())
                                .apply()
                            agreed = true
                            startPostConsent()
                        })
                    } else {
                        // 弹窗 Overlay 宿主：唤起时底层虚化 blur30 + 键盘避让
                        GlassOverlayHost {
                            // 登录门禁：已有云端会话或游客模式 → 主界面；否则登录页
                            // LoginMorphGate.hold：登录/注册成功后先播完绿勾动画再放行进主界面
                            if ((CloudSync.isSignedIn() || com.island.quiz.ui.GuestState.isGuest) &&
                                !com.island.quiz.ui.LoginMorphGate.hold
                            ) App()
                            else com.island.quiz.ui.LoginScreen()
                        }
                        // 全局玻璃 Toast（最顶层）
                        GlassToastHost()
                        // 版本更新弹窗：仅在用户打开 App 进入界面后检查一次弹一次，使用途中不弹
                        UpdatePromptHost()
                    }
                    }
                }
            }
        }
    }

    /** 隐私同意后才允许的对外行为：通知渠道、局域网服务、权限申请 */
    // 进程级标记：ensureChannel/UpdateServer.start 幂等成本高，Activity 重建（onCreate 再次调用）不重复执行
    private var postConsentStarted = false

    private fun startPostConsent() {
        if (postConsentStarted) {
            requestNotifPermission()
            return
        }
        postConsentStarted = true
        AtomicIsland.ensureChannel(this)
        // 局域网控制台必须真的把服务跑起来，否则 8730 端口没人监听，
        // 电脑端配对 / 推送题库永远连不上
        UpdateServer.start()
        requestNotifPermission()
    }

    override fun onDestroy() {
        // 释放 8730 端口与唤醒锁（Activity 真正销毁时才停，切后台仍可被电脑端连上）
        runCatching { UpdateServer.stop() }
        super.onDestroy()
    }

    private fun requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** 最高刷新率（iQOO Neo 9 → 144Hz） */
    private fun enableHighRefreshRate() {
        runCatching {
            val display = if (Build.VERSION.SDK_INT >= 30) display
            else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val mode = display?.supportedModes?.maxByOrNull { it.refreshRate }
            val attrs = window.attributes
            if (mode != null && mode.refreshRate > 60f) {
                attrs.preferredDisplayModeId = mode.modeId
                window.attributes = attrs
            }
        }
    }
}

private val ROOTS = listOf("tab_practice", "tab_stats", "tab_book", "tab_discover", "tab_me")

/** 打开 App 时的版本检查弹窗：新版本 → 玻璃弹窗「立即更新 / 稍后」，不中断使用中的操作 */
@Composable
private fun UpdatePromptHost() {
    val ctx = LocalContext.current
    var info by remember { mutableStateOf<com.island.quiz.OnlineUpdate.UpdateInfo?>(null) }
    var showApkWeb by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4000)  // 进界面稳定后再查，避免抢首屏
        val cur = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt()
        }.getOrDefault(0)
        val r = runCatching {
            withContext(Dispatchers.IO) { com.island.quiz.OnlineUpdate.check(cur) }
        }.getOrNull()
        if (r != null) info = r
    }
    if (showApkWeb) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showApkWeb = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            com.island.quiz.ui.PackWebDownloader(
                url = "https://zhaohuai.top/apk/dl.html",
                onImported = { msg -> showApkWeb = false; AppToast.show(msg) },
                onError = { msg -> showApkWeb = false; AppToast.show(msg) },
                onDismiss = { showApkWeb = false },
                apkMode = true,
                appCtx = ctx
            )
        }
    }
    info?.let { inf ->
        val dark = androidx.compose.foundation.isSystemInDarkTheme()
        val cardBg = if (dark) Color(0xF21B1E24) else Color(0xF7FFFFFF)
        val titleC = if (dark) Color.White else Color(0xFF101828)
        val subC = if (dark) Color(0xFF8FB4FF) else Color(0xFF3B6EF6)
        val noteC = if (dark) Color(0xFFC9CFD8) else Color(0xFF475467)
        val laterC = if (dark) Color(0xFFAEB6C2) else Color(0xFF667085)
        val laterBg = if (dark) Color(0x1AFFFFFF) else Color(0x140F172A)
        androidx.compose.ui.window.Dialog(onDismissRequest = { info = null }) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg)
            ) {
                Column(Modifier.padding(horizontal = 26.dp, vertical = 26.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 真 App 图标（自适应圆角框）
                        androidx.compose.foundation.Image(
                            androidx.compose.ui.res.painterResource(com.island.quiz.R.mipmap.ic_launcher),
                            contentDescription = "刷题岛",
                            modifier = Modifier.size(44.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("发现新版本", color = titleC, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("刷题岛 v${inf.versionName}", color = subC, fontSize = 13.sp)
                        }
                    }
                    if (inf.notes.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        Text(inf.notes, color = noteC, fontSize = 13.sp, lineHeight = 20.sp)
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier.weight(1f)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                                .background(laterBg)
                                .clickable { info = null }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("稍后", color = laterC, fontSize = 14.sp) }
                        Box(
                            modifier = Modifier.weight(1f)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                                .background(Color(0xFF3B6EF6))
                                .clickable {
                                    info = null
                                    runCatching {
                                        ctx.startActivity(
                                            android.content.Intent(android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse("https://zhaohuai.top/apk/dl.html"))
                                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("立即更新", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

/**
 * 底部 Dock 四 Tab（做题/分析/发现/我的）+ 栈内详情页（模式选择/练习/错题本/报告/设置）。
 * tab 切换：fade+scale；push/pop 详情：滑动转场 + iOS 边缘右滑返回；系统返回先 pop 详情页。
 */
@Composable
private fun App() {
    var stack by rememberSaveable { mutableStateOf(listOf("tab_practice")) }
    var practicePaperId by rememberSaveable { mutableStateOf("") }
    var practiceCategory by rememberSaveable { mutableStateOf("全部") }
    var practiceMode by rememberSaveable { mutableStateOf("all") }
    var bookId by rememberSaveable { mutableStateOf("") }
    var chapterId by rememberSaveable { mutableStateOf("") }
    var novelId by rememberSaveable { mutableStateOf("") }
    var textNovelId by rememberSaveable { mutableStateOf("") }
    val daoCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        DaoLingState.enabled = daoCtx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
            .getBoolean("daoling_enabled", false)
    }

    val screen = stack.last()
    val tabs = listOf(
        DockTab("pencil", "做题"), DockTab("pie", "分析"), DockTab("grad", "课程"),
        DockTab("compass", "发现"), DockTab("person", "我的")
    )
    val tabIndex = ROOTS.indexOf(stack.first()).coerceAtLeast(0)

    fun push(next: String) { stack = stack + next }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun switchTab(i: Int) { stack = listOf(ROOTS[i]) }

    BackHandler(enabled = stack.size > 1) { pop() }

    // 电脑控制端配对弹窗（玻璃 Overlay，底层虚化）
    var pairReq by remember { mutableStateOf<PairingManager.PairReq?>(null) }
    DisposableEffect(Unit) {
        val l: (PairingManager.PairReq?) -> Unit = { pairReq = it }
        PairingManager.addListener(l)
        onDispose { PairingManager.removeListener(l) }
    }
    LaunchedEffect(pairReq) {
        val req = pairReq ?: return@LaunchedEffect
        OverlayBus.show { dismiss ->
            Box(Modifier.padding(horizontal = 20.dp)) {
                GlassCard(Modifier.fillMaxWidth(), corner = 26.dp, innerPadding = 22.dp) {
                    Text("连接请求", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "电脑端「${req.consoleName}」\n请求连接本机（${PairingManager.deviceId}）\n\n同意后将绑定该控制端，之后连接免确认。",
                        color = TextSecondary, fontSize = 14.sp, lineHeight = 22.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassCard(Modifier.weight(1f), corner = 18.dp, baseAlpha = 0.05f, onClick = {
                            req.respond(false); pairReq = null; dismiss()
                        }) {
                            Text("拒绝", color = TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                        GlassCard(Modifier.weight(1f), corner = 18.dp, onClick = {
                            req.respond(true); pairReq = null; dismiss()
                            AppToast.show("已绑定控制端")
                        }) {
                            Text("同意绑定", color = com.island.quiz.ui.AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Dock 预留空间不参与动画（否则与水平转场叠加成斜向移动）；Dock 自身向下滑出
        val dockGone by androidx.compose.animation.core.animateFloatAsState(
            if (stack.size == 1 && !com.island.quiz.ui.PlayerGate.active) 0f else 1f,
            tween(300, easing = EaseNav), label = "dockGone"
        )
        val hazeState = remember { dev.chrisbanes.haze.HazeState() }
        Column(
            Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
        ) {
            AnimatedContent(
                modifier = Modifier.fillMaxSize(),
                targetState = screen,
                transitionSpec = {
                    when {
                        // tab 间切换：按 tab 顺序方向滑动 + 淡入淡出（顺滑过渡，不再闪切）
                        initialState in ROOTS && targetState in ROOTS -> {
                            val dir = if (ROOTS.indexOf(targetState) >= ROOTS.indexOf(initialState)) 1 else -1
                            (
                                slideInHorizontally(tween(300, easing = EaseNav)) { f -> dir * f / 6 } +
                                        fadeIn(tween(300, easing = EaseNav))
                                ) togetherWith (
                                slideOutHorizontally(tween(230, easing = EaseNav)) { f -> -dir * f / 6 } +
                                        fadeOut(tween(180))
                                )
                        }
                        // root ↔ 详情：滑动
                        else -> {
                            val depth = mapOf(
                                "mode" to 1, "wrong" to 1, "report" to 1, "settings" to 1, "api" to 1,
                                "book" to 1, "practice" to 2, "reader" to 2, "notes" to 2, "novel" to 2
                            )
                            val fwd = (depth[targetState] ?: 0) >= (depth[initialState] ?: 0)
                            (
                                slideInHorizontally(tween(340, easing = EaseNav)) { f -> if (fwd) f / 4 else -f / 4 } +
                                        fadeIn(tween(340, easing = EaseNav))
                                ) togetherWith (
                                slideOutHorizontally(tween(280, easing = EaseNav)) { f -> if (fwd) -f / 4 else f / 4 } +
                                        fadeOut(tween(180))
                                )
                        }
                    }
                },
                label = "nav"
            ) { s ->
                val isRoot = s in ROOTS
                if (isRoot) {
                    // v1.27：去掉底部 104dp 空白垫——内容全屏延伸到 dock 底下（手机主屏幕效果），
                    // dock 是浮层不再需要给内容让位
                    Box(Modifier.fillMaxSize()) {
                        when (s) {
                            "tab_practice" -> PracticeTab(
                                onStart = { pid, cat ->
                                    practicePaperId = pid; practiceCategory = cat
                                    push("mode")
                                }
                            )
                            "tab_stats" -> StatsTab()
                            // v1.16：书架移除，本 Tab 改为课程占位页
                            "tab_book" -> CoursesScreen()
                            "tab_discover" -> DiscoverTab(onOpenWrong = { push("wrong") })
                            "tab_me" -> MeTab(
                                onOpenReport = { push("report") },
                                onOpenSettings = { push("settings") },
                                onOpenCourses = { push("courses") }
                            )
                        }
                    }
                } else {
                    // 详情页：iOS 边缘右滑返回手势
                    SwipeBackBox(enabled = true, onBack = { pop() }) {
                        Box(Modifier.fillMaxSize()) {
                            when (s) {
                                "mode" -> ModeSelectScreen(
                                    paperId = practicePaperId,
                                    category = practiceCategory,
                                    onBack = { pop() },
                                    onPick = { mode ->
                                        practiceMode = mode
                                        push("practice")
                                    }
                                )
                                "wrong" -> WrongBookScreen(
                                    onBack = { pop() },
                                    onRedoAll = { practiceMode = "wrong"; practicePaperId = ""; push("practice") }
                                )
                                "report" -> ReportScreen(onBack = { pop() })
                                "courses" -> CoursesScreen(onBack = { pop() })
                                "settings" -> SettingsScreen(
                                    onBack = { pop() },
                                    onOpenApi = { push("api") }
                                )
                                "api" -> ApiConfigScreen(onBack = { pop() })
                                "book" -> ChapterListScreen(
                                    bookId = bookId,
                                    onBack = { pop() },
                                    onOpenChapter = { cid -> chapterId = cid; push("reader") },
                                    onOpenNotes = { push("notes") }
                                )
                                "reader" -> BookReaderScreen(
                                    bookId = bookId,
                                    chapterId = chapterId,
                                    onBack = { pop() },
                                    onOpenNotes = { push("notes") }
                                )
                                "notes" -> BookNotesScreen(
                                    bookId = bookId,
                                    onBack = { pop() }
                                )
                                "textnovel" -> TextNovelReaderScreen(
                                    novelId = textNovelId,
                                    onBack = { pop() }
                                )
                                "novel" -> NovelReaderScreen(
                                    novelId = novelId,
                                    onBack = { pop() }
                                )
                                "practice" -> PracticeScreen(
                                    paperId = practicePaperId,
                                    category = practiceCategory,
                                    mode = practiceMode,
                                    onBack = { pop() },
                                    onHome = { stack = listOf("tab_practice") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Dock 常驻组合，用位移隐藏/显示（向下滑出，不再瞬时消失/出现）
        // 位移按 dp 换算（180dp > Dock 高度+手势条），像素值在高密度屏上会滑不干净
        val dockHidePx = with(LocalDensity.current) { 180.dp.toPx() }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .graphicsLayer { translationY = dockGone * dockHidePx }
        ) {
            GlassDock(tabs = tabs, selected = tabIndex, onSelect = { if (dockGone < 0.5f) switchTab(it) }, haze = hazeState)
        }

        // 学习搭档「岛灵」：设置里可开关（默认关闭），开启后单击打字、长按语音，可拖拽吸边
        if (DaoLingState.enabled) StudyBuddyHost()
    }
}

/** 空按压反馈：替代默认 ripple（防止无圆角点击区画出直角灰色方块） */
private object NoIndication : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(
        interactionSource: androidx.compose.foundation.interaction.InteractionSource
    ): androidx.compose.ui.Modifier.Node = object : androidx.compose.ui.Modifier.Node() {}
    override fun hashCode(): Int = javaClass.hashCode()
    override fun equals(other: Any?): Boolean = other === this
}
