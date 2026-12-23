package com.island.quiz.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.island.quiz.AiClient
import com.island.quiz.OfflineAsr
import com.island.quiz.SpeechApi
import com.island.quiz.VoiceRecorder
import com.island.quiz.VoiceInput
import com.island.quiz.data.AnswerGrader
import com.island.quiz.data.QuestionDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 练习页挂上的当前题上下文，供学习搭档「讲讲这道题」使用 */
object AssistantContext {
    var question by mutableStateOf<QuestionDto?>(null)
}

/** 岛灵总开关（设置里控制，默认关闭）：关闭时悬浮搭档与朗读辅助全部隐藏 */
object DaoLingState {
    var enabled by mutableStateOf(false)
}

private data class ChatMsg(val role: String, val text: String, val pending: Boolean = false)

/**
 * 学习搭档「岛灵」：
 * - 形象：原创圆润小豆子 + 头顶嫩叶，Canvas 手绘（呼吸、眨眼、叶子摇摆），不依赖任何图片资源
 * - 单击：打开对话面板，用系统键盘打字
 * - 长按：亮起「光幕」，系统语音识别边说边出字，说完自动结束
 * - 可拖拽，松手吸附屏幕左右边缘，位置记忆
 * - 不走 OverlayBus，避免触发全局背景模糊
 */
@Composable
fun StudyBuddyHost() {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE) }

    var open by remember { mutableStateOf(false) }
    var cfg by remember { mutableStateOf(AiClient.load(ctx)) }
    LaunchedEffect(open) { if (open) cfg = AiClient.load(ctx) }

    // ---- 语音 ----
    val voice = remember { VoiceInput(ctx) }
    val recorder = remember { VoiceRecorder(ctx) }
    var usingRecorder by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var lastWav by remember { mutableStateOf<java.io.File?>(null) }
    var voiceStage by remember { mutableStateOf<String?>(null) }
    var voiceOn by remember { mutableStateOf(false) }
    var voiceLive by remember { mutableStateOf("") }
    var voiceBusy by remember { mutableStateOf(false) }
    var micLevel by remember { mutableStateOf(0f) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableStateOf<String?>(null) }
    var seedAutoSend by remember { mutableStateOf(false) }
    // 对讲机模式（设置里关掉「全屏展开语音界面」后）：球体局部光效，按住说话、松手识别
    var walkieActive by remember { mutableStateOf(false) }
    var pendingWalkie by remember { mutableStateOf(false) }
    // 全屏光幕的展开锚点：长按瞬间悬浮球中心的归一化坐标（随球位置动态更新）
    var voicePivot by remember { mutableStateOf(TransformOrigin.Center) }

    // 语音识别出字的统一入口：按「语音自动发送」开关决定回填确认还是直接发送
    val deliverSeed: (String) -> Unit = { text ->
        seedAutoSend = prefs.getBoolean("voiceAutoSend", false)
        seed = text
        open = true
    }

    // 授权通过后自动续跑一次，用户不用再长按
    var pendingVoice by remember { mutableStateOf(false) }
    var voiceFailures by remember { mutableStateOf(0) }
    val startVoiceRef = remember { mutableStateOf<(() -> Unit)?>(null) }
    val systemVoiceRef = remember { mutableStateOf<(() -> Unit)?>(null) }
    val walkieStartRef = remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(Unit) {
        voice.onPartial = { if (voiceOn) voiceLive = it }
        voice.onLevel = { if (voiceOn) micLevel = it }
        voice.onResult = { text ->
            voiceBusy = false
            voiceOn = false
            micLevel = 0f
            deliverSeed(text)
        }
        voice.onError = { msg ->
            // 不立刻关光幕：把原因显示在光幕上，用户可以选择重试或改用系统语音输入
            voiceBusy = false
            micLevel = 0f
            voiceError = msg
            voiceFailures += 1
            if (voiceFailures >= 2) {
                // 连续失败说明本机这套识别链路不可用，直接切系统语音输入
                voiceOn = false
                systemVoiceRef.value?.invoke()
            }
        }
        onDispose {
            voice.release()
            recorder.release()
            OfflineAsr.release()
        }
    }

    // 兜底：走系统「语音输入」界面（ACTION_RECOGNIZE_SPEECH）。
    // 很多国产 ROM 不提供可编程的 SpeechRecognizer，但都带一个能用的语音输入弹窗。
    val systemVoice = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        voiceOn = false
        voiceBusy = false
        micLevel = 0f
        voiceError = null
        val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.trim()
        if (res.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) {
            deliverSeed(text)
        } else {
            AppToast.show("没有识别到内容，可以改用键盘上的语音键")
        }
    }

    fun launchSystemVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说出你想问的问题")
        }
        val ok = runCatching { systemVoice.launch(intent) }.isSuccess
        if (!ok) AppToast.show("系统没有语音输入界面，请用键盘上的麦克风键")
        voiceOn = false
        voiceBusy = false
    }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (pendingVoice) {
                pendingVoice = false
                // 授权即续跑：按按下时的模式分流（全屏光幕 / 对讲机）
                if (pendingWalkie) {
                    pendingWalkie = false
                    walkieStartRef.value?.invoke()
                } else {
                    startVoiceRef.value?.invoke()
                }
            }
        } else {
            pendingVoice = false
            pendingWalkie = false
            AppToast.show("没有麦克风权限，无法语音输入")
        }
    }

    fun startVoice() {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) {
            pendingVoice = true
            micPerm.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!voice.available() || voiceFailures >= 2) {
            // 没有内置识别服务，或已经连续失败两次：直接交给系统语音输入界面
            AppToast.show("改用系统语音输入")
            launchSystemVoice()
            return
        }
        voiceLive = ""
        voiceError = null
        // 主路径：自己录音 + 云端 ASR（不依赖系统识别服务）
        if (usingRecorder) {
            runCatching { recorder.cancel() }
            usingRecorder = false
        }
        recorder.onLevel = { if (voiceOn) micLevel = it }
        if (recorder.start()) {
            usingRecorder = true
            voiceBusy = true
            voiceOn = true
            return
        }
        // 录音机都起不来（极少见）：退回系统 SpeechRecognizer
        usingRecorder = false
        if (!voice.available()) {
            launchSystemVoice()
            return
        }
        voiceBusy = true
        voiceOn = true
        voice.start()
        // 兜底：部分机型的识别器不会自动收尾，15 秒强制结束
        scope.launch {
            delay(15_000)
            if (voiceBusy) {
                voiceBusy = false
                voice.stop()
            }
        }
    }

    fun finishVoice() {
        if (!usingRecorder) {
            voiceBusy = false
            voice.stop()
            return
        }
        voiceBusy = false
        val wav = recorder.stop()
        usingRecorder = false
        val seconds = recorder.lastDurationMs / 1000f
        val peak = (recorder.lastPeak * 100).toInt()
        if (wav == null) {
            voiceError = "没录到有效的音频（${"%.1f".format(seconds)} 秒）\n" +
                    "峰值音量 $peak%：如果接近 0，说明麦克风没采到声音（权限/占用/静音）"
            return
        }
        lastWav = wav
        uploading = true
        voiceStage = "本地识别中…"
        scope.launch {
            try {
                // 本地优先：完全离线，不依赖任何接口
                val local = withContext(Dispatchers.IO) {
                    if (OfflineAsr.prepare(ctx)) OfflineAsr.recognize(wav) else ""
                }
                val text = if (local.isNotBlank()) {
                    local
                } else {
                    // 本地没识别出来（多见于英文术语/方言），走云端兜底
                    voiceStage = "云端识别中…"
                    SpeechApi.transcribe(ctx, wav)
                }
                voiceStage = null
                voiceOn = false
                micLevel = 0f
                deliverSeed(text)
                runCatching { wav.delete() }
                lastWav = null
            } catch (e: Exception) {
                voiceError = "${e.message}\n— 录音 ${"%.1f".format(seconds)} 秒 · 峰值 $peak%"
                voiceFailures += 1
                // M13：识别失败也要删临时 wav，否则失败录音持续累积占空间
                runCatching { wav.delete() }
                lastWav = null
            } finally {
                uploading = false
                voiceStage = null
            }
        }
    }

    // ---- 对讲机模式：不开全屏光幕，悬浮球局部光效，按住说话、松手识别 ----
    fun startWalkieVoice() {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) {
            pendingVoice = true
            pendingWalkie = true
            micPerm.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (usingRecorder) {
            runCatching { recorder.cancel() }
            usingRecorder = false
        }
        recorder.onLevel = { if (walkieActive) micLevel = it }
        if (recorder.start()) {
            usingRecorder = true
            walkieActive = true
        } else {
            AppToast.show("麦克风被占用了，稍后再试")
        }
    }

    fun finishWalkieVoice() {
        if (!walkieActive) return
        walkieActive = false
        micLevel = 0f
        val wav = recorder.stop()
        usingRecorder = false
        if (wav == null) {
            AppToast.show("没录到声音，按住球久一点再试")
            return
        }
        scope.launch {
            try {
                // 与全屏模式同一条识别链路：本地 Vosk 优先，云端兜底
                val local = withContext(Dispatchers.IO) {
                    if (OfflineAsr.prepare(ctx)) OfflineAsr.recognize(wav) else ""
                }
                val text = if (local.isNotBlank()) local else SpeechApi.transcribe(ctx, wav)
                deliverSeed(text)
                runCatching { wav.delete() }
            } catch (e: Exception) {
                AppToast.show("识别失败：${e.message ?: "未知原因"}")
            }
        }
    }

    // 关闭光幕并停止一切收音/识别：点击空白、取消按钮共用
    fun cancelVoice() {
        recorder.cancel()
        usingRecorder = false
        lastWav?.let { runCatching { it.delete() } }
        lastWav = null
        voice.cancel()
        voiceBusy = false
        uploading = false
        voiceOn = false
        micLevel = 0f
        voiceError = null
    }

    SideEffect {
        startVoiceRef.value = { startVoice() }
        systemVoiceRef.value = { launchSystemVoice() }
        walkieStartRef.value = { startWalkieVoice() }
    }

    // 录音最长 30 秒，防止忘记松手
    LaunchedEffect(voiceOn, usingRecorder) {
        if (voiceOn && usingRecorder) {
            delay(30_000)
            if (voiceOn && usingRecorder && !uploading) finishVoice()
        }
    }

    // 对讲机模式同样最长 30 秒强制收尾
    LaunchedEffect(walkieActive) {
        if (walkieActive) {
            delay(30_000)
            if (walkieActive) finishWalkieVoice()
        }
    }

    // 看门狗：停止收音后 4 秒仍未拿到结果 → 判失败并给出退路
    LaunchedEffect(voiceOn, voiceBusy, usingRecorder, uploading) {
        if (voiceOn && !voiceBusy && !usingRecorder && !uploading) {
            delay(4000)
            if (voiceOn && voiceError == null) {
                voice.cancel()
                voiceOn = false
                voiceError = "没有拿到识别结果：本机的语音识别可能不可用。点「系统语音输入」再试一次"
                voiceFailures += 1
            }
        }
    }

    // 返回优先级：对讲机 → 光幕 → 对话面板 → 页面栈（StudyBuddy 在 App 之后组合，BackHandler 后注册者优先）
    BackHandler(enabled = voiceOn || open || walkieActive) {
        when {
            walkieActive -> {
                recorder.cancel()
                usingRecorder = false
                walkieActive = false
                micLevel = 0f
            }
            voiceOn -> {
                voice.cancel()
                voiceBusy = false
                voiceOn = false
                micLevel = 0f
            }
            else -> open = false
        }
        voiceError = null
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        val buddyPx = with(density) { 64.dp.toPx() }
        val margin = with(density) { 14.dp.toPx() }
        val animX = remember { Animatable(-1f) }
        val animY = remember { Animatable(-1f) }

        LaunchedEffect(maxW, maxH) {
            if (maxW <= 0f || maxH <= 0f) return@LaunchedEffect
            if (animX.value < 0f) {
                val fx = prefs.getFloat("buddyX", prefs.getFloat("ballX", -1f))
                val fy = prefs.getFloat("buddyY", prefs.getFloat("ballY", -1f))
                animX.snapTo(if (fx >= 0f) fx * maxW else maxW - buddyPx - margin)
                animY.snapTo(if (fy >= 0f) fy * maxH else maxH - buddyPx - with(density) { 200.dp.toPx() })
            }
            animX.snapTo(animX.value.coerceIn(margin, (maxW - buddyPx - margin).coerceAtLeast(margin)))
            animY.snapTo(animY.value.coerceIn(margin, (maxH - buddyPx - margin).coerceAtLeast(margin)))
        }

        fun savePos() {
            if (maxW > 0 && maxH > 0) prefs.edit()
                .putFloat("buddyX", animX.value / maxW)
                .putFloat("buddyY", animY.value / maxH)
                .apply()
        }

        // 对讲机局部光效容器：116dp 圆形，居中包裹 64dp 悬浮球。
        // 光效常驻组合，用透明度 + 缩放做渐入渐出（不再瞬现瞬灭），范围也收得更克制。
        val haloPadPx = with(density) { 26.dp.toPx() }   // (116 - 64) / 2，保证球的视觉位置不变
        val haloAlpha by animateFloatAsState(
            targetValue = if (walkieActive) 1f else 0f,
            animationSpec = tween(240, easing = EaseNav),
            label = "haloAlpha"
        )
        val haloScale by animateFloatAsState(
            targetValue = if (walkieActive) 1f else 0.55f,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            label = "haloScale"
        )
        val ballScale by animateFloatAsState(
            targetValue = if (walkieActive) 1.08f else 1f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
            label = "ballScale"
        )
        Box(
            Modifier
                .offset { IntOffset((animX.value - haloPadPx).roundToInt(), (animY.value - haloPadPx).roundToInt()) }
                .size(116.dp)
        ) {
            // 光晕层：只有它随透明度/缩放动画，绝不能罩住球本体（否则平时球也被隐形）
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = haloAlpha; scaleX = haloScale; scaleY = haloScale }
                    .clip(CircleShape)
                    .background(Color(0xB3090C12))
                    .aiVoiceGlow(
                        level = { micLevel },
                        thinking = false,
                        glowWidth = 14.dp,
                        cornerRadius = 58.dp
                    )
                    .particleGlow(count = 16, band = 28.dp, rise = 22.dp)
            )
            // 球本体：与光晕层同级、位于上层，任何时候都可见可点
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .graphicsLayer { scaleX = ballScale; scaleY = ballScale }
                    .pointerInput(maxW, maxH) {
                        // 单通道手势：位移小且未触发长按 → 单击；位移大 → 拖拽；按住 520ms → 语音
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var moved = 0f
                            var dragging = false
                            var longFired = false
                            var pressed = true
                            val longJob = scope.launch {
                                delay(520)
                                if (pressed && !dragging && !longFired) {
                                    longFired = true
                                    // 锚点：记录此刻球心的归一化坐标，全屏光幕从这里炸开
                                    voicePivot = TransformOrigin(
                                        ((animX.value + buddyPx / 2f) / maxW).coerceIn(0f, 1f),
                                        ((animY.value + buddyPx / 2f) / maxH).coerceIn(0f, 1f)
                                    )
                                    // 双模式分流：全屏光幕 / 对讲机（球体局部光效）
                                    if (prefs.getBoolean("is_full_screen_voice", true)) startVoice()
                                    else startWalkieVoice()
                                }
                            }
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                val delta = change.position - change.previousPosition
                                moved += delta.getDistance()
                                // 阈值必须用 dp 换算：原来写死 16px（约 5dp），手指微抖就变成拖拽，
                                // 长按永远等不到触发，语音自然「没反应」
                                val slop = with(density) { 14.dp.toPx() }
                                if (moved > slop && !longFired) dragging = true
                                if (!change.pressed) {
                                    pressed = false
                                    longJob.cancel()
                                    when {
                                        // 对讲机：松手 = 说完了，结束收音并识别
                                        walkieActive -> finishWalkieVoice()
                                        dragging -> {
                                            val target = if (animX.value + buddyPx / 2 > maxW / 2)
                                                maxW - buddyPx - margin else margin
                                            scope.launch {
                                                animX.animateTo(
                                                    target,
                                                    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
                                                )
                                                savePos()
                                            }
                                        }
                                        !longFired -> open = true
                                    }
                                    change.consume()
                                    break
                                }
                                if (dragging) {
                                    scope.launch {
                                        animX.snapTo(
                                            (animX.value + delta.x).coerceIn(margin, maxW - buddyPx - margin)
                                        )
                                        animY.snapTo(
                                            (animY.value + delta.y).coerceIn(margin, maxH - buddyPx - margin)
                                        )
                                    }
                                    change.consume()
                                }
                            }
                        }
                    }
            ) {
                BuddyFigure(Modifier.fillMaxSize(), listening = voiceOn || walkieActive)
            }
        }

        // 聊天面板：点外部关闭
        if (open) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { open = false } }
            )
        }
        // 键盘处理：padding 加在「铺满全屏的容器」上，面板只做底部对齐。
        // 之前把 imePadding 加在面板自己身上，等于先把面板撑高再整体上推，才会出现大空隙。
        val imeBottomPx = WindowInsets.ime.getBottom(density)
        val availablePx = (maxH - imeBottomPx).coerceAtLeast(with(density) { 220.dp.toPx() })
        val panelMax = with(density) { (availablePx * 0.94f).toDp() }.coerceAtMost(470.dp)
        Box(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = open,
                enter = slideInVertically(initialOffsetY = { it / 3 }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut()
            ) {
                BuddyPanel(
                    ready = cfg.ready,
                    model = cfg.model,
                    seed = seed,
                    autoSend = seedAutoSend,
                    maxHeight = panelMax,
                    onSeedConsumed = { seed = null; seedAutoSend = false },
                    onVoice = { startVoice() },
                    onClose = { open = false }
                )
            }
        }

        // 光幕：长按说话。
        // 入场改为「原地弹簧展开」（scaleIn 0.8 + 轻微回弹 + 渐显 300ms），替代生硬的底部滑入；
        // 深色背景随渐显柔和浮出，等效于方案里的 scrim 0→0.6 呼吸。
        // 外层 Box 先铺一层全屏触摸拦截：挡住底层页面 + 点击空白关闭并停止对话；
        // 内部按钮在更上层，不受影响。
        AnimatedVisibility(
            visible = voiceOn,
            enter = scaleIn(
                initialScale = 0.2f,
                animationSpec = spring(
                    dampingRatio = 0.82f,           // 只留一点点回弹，不再硬弹
                    stiffness = Spring.StiffnessMediumLow
                ),
                transformOrigin = voicePivot   // 从悬浮球位置「爆炸」展开，而非屏幕中心
            ) + fadeIn(tween(320, easing = EaseNav)),
            exit = scaleOut(
                targetScale = 0.2f,
                animationSpec = tween(260, easing = EaseNav),
                transformOrigin = voicePivot   // 收拢回球的位置
            ) + fadeOut(tween(200, easing = EaseNav))
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { cancelVoice() } }
                )
                VoiceLightScreen(
                    live = voiceLive,
                    busy = voiceBusy,
                    level = micLevel,
                    error = voiceError,
                    stage = voiceStage,
                    canSaveRecording = lastWav != null,
                    onSaveRecording = {
                        val f = lastWav
                        if (f == null) AppToast.show("没有可保存的录音")
                        else {
                            val saved = recorder.saveCopy(f)
                            AppToast.show(
                                if (saved != null) "录音已保存：${saved.absolutePath}"
                                else "保存失败（存储不可写）"
                            )
                        }
                    },
                    onRetry = { startVoice() },
                    onSystemVoice = { launchSystemVoice() },
                    onDone = { finishVoice() },
                    onCancel = { cancelVoice() }
                )
            }
        }
    }
}

// ==================== 形象：原创「岛灵」 ====================

@Composable
fun BuddyFigure(
    modifier: Modifier = Modifier,
    listening: Boolean = false
) {
    val idle = rememberInfiniteTransition(label = "buddy")
    val breathe by idle.animateFloat(
        initialValue = 0.985f, targetValue = 1.025f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe"
    )
    val sway by idle.animateFloat(
        initialValue = -0.10f, targetValue = 0.12f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "sway"
    )
    // 听的时候眼睛睁大一点
    val glow by idle.animateFloat(
        initialValue = 0.20f, targetValue = 0.42f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow"
    )

    var blink by remember { mutableStateOf(1f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2600L + (0..2000).random())
            blink = 0.08f
            delay(90)
            blink = 1f
        }
    }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val bodyR = w * 0.385f * breathe
        val cy = h * 0.60f

        // 地面柔影
        drawOval(
            color = Color(0x33000000),
            topLeft = Offset(cx - bodyR * 0.8f, cy + bodyR * 0.86f),
            size = Size(bodyR * 1.6f, bodyR * 0.30f)
        )

        // 语音时的呼吸光晕
        if (listening) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(AccentBlue.copy(alpha = glow), Color.Transparent),
                    center = Offset(cx, cy), radius = bodyR * 1.85f
                ),
                radius = bodyR * 1.85f, center = Offset(cx, cy)
            )
        }

        // 身体
        drawCircle(
            brush = Brush.verticalGradient(
                listOf(Color(0xFFFFFBF2), Color(0xFFF3E2C6)),
                startY = cy - bodyR, endY = cy + bodyR
            ),
            radius = bodyR, center = Offset(cx, cy)
        )
        drawCircle(
            color = Color(0x38A9825A), radius = bodyR, center = Offset(cx, cy),
            style = Stroke(width = w * 0.014f)
        )

        // 头顶嫩叶
        val leafBase = Offset(cx, cy - bodyR * 0.98f)
        rotate(degrees = sway * 100f, pivot = leafBase) {
            drawLine(
                color = Color(0xFF4E9E5A),
                start = leafBase,
                end = Offset(leafBase.x, leafBase.y - h * 0.055f),
                strokeWidth = w * 0.012f,
                cap = StrokeCap.Round
            )
            drawOval(
                color = Color(0xFF74C77B),
                topLeft = Offset(leafBase.x - w * 0.052f, leafBase.y - h * 0.135f),
                size = Size(w * 0.104f, h * 0.145f)
            )
            drawLine(
                color = Color(0xFF3F8A4B),
                start = Offset(leafBase.x, leafBase.y - h * 0.012f),
                end = Offset(leafBase.x, leafBase.y - h * 0.115f),
                strokeWidth = w * 0.008f,
                cap = StrokeCap.Round
            )
        }

        // 眼睛（豆豆眼 + 眨眼）
        val eyeY = cy - bodyR * 0.10f
        val eyeDx = bodyR * 0.36f
        val eyeR = bodyR * 0.085f
        val eyeH = (eyeR * 2f * blink).coerceAtLeast(w * 0.008f)
        drawOval(
            Color(0xFF3A2E22),
            topLeft = Offset(cx - eyeDx - eyeR, eyeY - eyeH / 2f),
            size = Size(eyeR * 2f, eyeH)
        )
        drawOval(
            Color(0xFF3A2E22),
            topLeft = Offset(cx + eyeDx - eyeR, eyeY - eyeH / 2f),
            size = Size(eyeR * 2f, eyeH)
        )

        // 腮红
        drawCircle(
            Color(0x4DF08A8A), radius = bodyR * 0.125f,
            center = Offset(cx - eyeDx * 1.55f, eyeY + bodyR * 0.30f)
        )
        drawCircle(
            Color(0x4DF08A8A), radius = bodyR * 0.125f,
            center = Offset(cx + eyeDx * 1.55f, eyeY + bodyR * 0.30f)
        )

        // 嘴（听的时候张成小圆）
        if (listening) {
            drawCircle(
                Color(0xFF3A2E22), radius = bodyR * 0.085f,
                center = Offset(cx, eyeY + bodyR * 0.30f)
            )
        } else {
            drawArc(
                color = Color(0xFF3A2E22),
                startAngle = 25f, sweepAngle = 130f, useCenter = false,
                topLeft = Offset(cx - bodyR * 0.19f, eyeY + bodyR * 0.12f),
                size = Size(bodyR * 0.38f, bodyR * 0.26f),
                style = Stroke(width = w * 0.013f, cap = StrokeCap.Round)
            )
        }
    }
}

// ==================== 光幕：长按语音 ====================

@Composable
private fun VoiceLightScreen(
    live: String,
    busy: Boolean,
    level: Float,
    error: String?,
    stage: String?,
    canSaveRecording: Boolean,
    onSaveRecording: () -> Unit,
    onRetry: () -> Unit,
    onSystemVoice: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit
) {
    val dark = Pal.dark

    // 三层结构（边缘流光方案）：深色底 → aiVoiceGlow 边缘流光（画在内容后，不拦截触摸）→ 岛灵 UI。
    // 中心完全镂空透明，只有屏幕四边发紫蓝流光。
    Box(
        Modifier
            .fillMaxSize()
            .background(if (dark) Color(0xF0090C12) else Color(0xF4F3F7FD))
            .aiVoiceGlow(
                level = { level },
                thinking = !busy,
                glowWidth = 48.dp,
                cornerRadius = 26.dp
            )
            // 边缘流光之上叠一层细碎粒子：上飘 + 摇摆 + 闪烁（蓝心小V 的灵动感）
            .particleGlow()
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(196.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r1 = size.minDimension * 0.48f
                    drawCircle(
                        color = Color.White.copy(alpha = if (dark) 0.10f else 0.22f),
                        radius = r1, style = Stroke(width = 1.dp.toPx())
                    )
                    drawCircle(
                        color = AccentBlue.copy(alpha = if (dark) 0.20f else 0.26f),
                        radius = r1 * 0.82f, style = Stroke(width = 1.dp.toPx())
                    )
                }
                // 「能量体」质感：背后一层软光，身上叠一点高光
                Box(
                    Modifier
                        .size(120.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Color.White.copy(alpha = if (dark) 0.16f else 0.30f),
                                    Color.Transparent
                                )
                            ),
                            shape = CircleShape
                        )
                )
                BuddyFigure(Modifier.size(104.dp), listening = busy)
            }
            Spacer(Modifier.height(18.dp))
            Text(
                when {
                    error != null -> "语音识别没成功"
                    busy -> "正在听…说完了会自动结束"
                    stage != null -> stage
                    else -> "识别中…"
                },
                color = if (error != null) AccentRed else TextSecondary, fontSize = 13.sp
            )
            Spacer(Modifier.height(10.dp))
            if (error != null) {
                Text(
                    error, color = TextSecondary, fontSize = 12.sp,
                    textAlign = TextAlign.Center, lineHeight = 18.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                live.ifBlank { if (error != null) "也可以改用系统语音输入" else "长按说话，我在听" },
                color = if (live.isBlank()) TextSecondary else TextPrimary,
                fontSize = 18.sp, lineHeight = 28.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.weight(1f))
            if (error != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassCard(corner = 50.dp, innerPadding = 0.dp, baseAlpha = 0.12f, onClick = onRetry) {
                        Box(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                            Text("重试", color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    GlassCard(corner = 50.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = onSystemVoice) {
                        Box(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                            Text("系统语音输入", color = AccentGreen, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (canSaveRecording) {
                        GlassCard(corner = 50.dp, innerPadding = 0.dp, baseAlpha = 0.08f, onClick = onSaveRecording) {
                            Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                                Text("保存录音", color = AccentGold, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(corner = 50.dp, innerPadding = 0.dp, baseAlpha = 0.05f, onClick = onCancel) {
                    Box(Modifier.padding(horizontal = 26.dp, vertical = 12.dp)) {
                        Text("取消", color = TextSecondary, fontSize = 14.sp)
                    }
                }
                if (busy) {
                    GlassCard(corner = 50.dp, innerPadding = 0.dp, baseAlpha = 0.12f, onClick = onDone) {
                        Box(Modifier.padding(horizontal = 26.dp, vertical = 12.dp)) {
                            Text("说完了", color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(46.dp))
        }
    }
}

// ==================== 对话面板 ====================

@Composable
private fun BuddyPanel(
    ready: Boolean,
    model: String,
    seed: String?,
    autoSend: Boolean = false,
    maxHeight: androidx.compose.ui.unit.Dp,
    onSeedConsumed: () -> Unit,
    onVoice: () -> Unit,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val msgs = remember { mutableStateListOf<ChatMsg>() }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    // 实际生效的模型（可能因为代号不可用被自动替换）
    var usedModel by remember { mutableStateOf<String?>(null) }
    // 实际生效的服务商（多 API 自动切换时会变）
    var usedProvider by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || sending || !ready) return
        msgs.add(ChatMsg("user", t))
        input = ""
        sending = true
        scope.launch {
            val history = msgs.filter { !it.pending }.map { AiClient.Msg(it.role, it.text) }
            msgs.add(ChatMsg("assistant", "", pending = true))
            try {
                val reply = AiClient.chat(ctx, history)
                usedModel = reply.model
                val switched = reply.provider.isNotBlank() && reply.provider != usedProvider
                usedProvider = reply.provider.ifBlank { null }
                if (reply.model != model) AppToast.show("已自动改用可用模型：${reply.model}")
                else if (switched && usedProvider != null) AppToast.show("已自动切换至 ${reply.provider}")
                val i = msgs.indexOfFirst { it.pending }
                if (i >= 0) msgs[i] = ChatMsg("assistant", reply.text)
            } catch (e: Exception) {
                val i = msgs.indexOfFirst { it.pending }
                if (i >= 0) msgs[i] = ChatMsg("assistant", "出错了：${e.message}")
            }
            sending = false
        }
    }

    fun askCurrent() {
        val q = AssistantContext.question ?: return
        val sb = StringBuilder("给我讲讲这道题。\n题目：").append(q.stem)
        if (q.options.isNotEmpty()) {
            sb.append("\n选项：").append(q.options.joinToString("  ") { "${it.k}. ${it.t}" })
        }
        val refs = AnswerGrader.answersOf(q.answer, q.answers, q.analysis)
        if (refs.isNotEmpty()) sb.append("\n参考答案：").append(refs.joinToString(" / "))
        send(sb.toString())
    }

    // 语音识别出字：默认回填到输入框、确认后再发；开启「语音自动发送」则直接发出
    LaunchedEffect(seed) {
        if (seed != null) {
            if (autoSend) send(seed) else input = seed
            onSeedConsumed()
        }
    }

    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
    }

    Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        GlassPopoverCard(
            Modifier.fillMaxWidth().heightIn(max = maxHeight),
            corner = 24.dp, innerPadding = 14.dp
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                    if (sending) {
                        FluidOrb(Modifier.fillMaxSize(), level = 0.5f, mode = OrbMode.THINKING)
                    }
                    BuddyFigure(Modifier.size(22.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("岛灵", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(usedProvider, usedModel ?: model).joinToString(" · "),
                    color = TextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .pointerInput(Unit) { detectTapGestures { onClose() } }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) { TabIcon("close", active = true, size = 14.dp, tint = TextSecondary) }
            }
            Spacer(Modifier.height(8.dp))

            if (!ready) {
                Text(
                    "还没接入大模型。\n去「我的 → 设置 → 接入 API」填好 Base URL 和 Key（例如智谱 GLM-4.5），回来就能直接聊。",
                    color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp
                )
                return@GlassPopoverCard
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = (maxHeight - 190.dp).coerceAtLeast(80.dp)),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (msgs.isEmpty()) {
                    item {
                        Text(
                            "点我打字，长按我说话。学习上的问题都可以问，也可以让我讲讲正在做的这道题。",
                            color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
                        )
                    }
                }
                itemsIndexed(msgs) { _, m ->
                    val isUser = m.role == "user"
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.88f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isUser) AccentBlue.copy(alpha = 0.16f)
                                    else GlassFill.copy(alpha = 0.08f)
                                )
                                .border(
                                    1.dp,
                                    if (isUser) AccentBlue.copy(alpha = 0.32f)
                                    else GlassFill.copy(alpha = 0.12f),
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                if (m.pending) "岛灵正在想…" else m.text,
                                color = if (m.pending) TextSecondary else TextPrimary,
                                fontSize = 13.sp, lineHeight = 20.sp
                            )
                        }
                    }
                }
            }

            if (AssistantContext.question != null) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GhostChip("讲讲这道题") { askCurrent() }
                    GhostChip("我错哪了") {
                        val q = AssistantContext.question ?: return@GhostChip
                        send("这道题我错在哪？题目：${q.stem}")
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 语音入口（和长按球等效）
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(AccentBlue.copy(alpha = 0.14f))
                        .border(1.dp, AccentBlue.copy(alpha = 0.30f), CircleShape)
                        .pointerInput(Unit) { detectTapGestures { onVoice() } },
                    contentAlignment = Alignment.Center
                ) { TabIcon("mic", active = true, size = 20.dp, tint = AccentBlue) }
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("问点什么…", color = TextSecondary, fontSize = 13.sp) },
                    textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                    shape = RoundedCornerShape(18.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = GlassFill.copy(alpha = 0.06f),
                        unfocusedContainerColor = GlassFill.copy(alpha = 0.04f),
                        focusedIndicatorColor = AccentBlue.copy(alpha = 0.5f),
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = AccentBlue
                    ),
                    maxLines = 3
                )
                Spacer(Modifier.width(8.dp))
                GlassCard(
                    corner = 16.dp, innerPadding = 0.dp,
                    baseAlpha = if (sending) 0.03f else 0.10f,
                    onClick = { send(input) }
                ) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                        Text(
                            if (sending) "…" else "发送",
                            color = if (sending) TextSecondary else AccentBlue,
                            fontSize = 14.sp, fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GhostChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(AccentBlue.copy(alpha = 0.14f))
            .border(1.dp, AccentBlue.copy(alpha = 0.30f), RoundedCornerShape(50))
            .pointerInput(Unit) { detectTapGestures { onClick() } }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { Text(label, color = AccentBlue, fontSize = 12.sp) }
}
