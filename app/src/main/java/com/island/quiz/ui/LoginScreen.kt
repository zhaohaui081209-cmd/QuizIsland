package com.island.quiz.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.quiz.CloudSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** 游客（本地模式）状态：Compose 可观察，与 quiz_settings:localMode 同步 */
object GuestState {
    var isGuest by mutableStateOf(false)
        private set

    fun init(ctx: android.content.Context) {
        isGuest = ctx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
            .getBoolean("localMode", false)
    }

    fun enter(ctx: android.content.Context) {
        isGuest = true
        ctx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("localMode", true).apply()
    }

    /** 登录成功后清除游客标记，退出登录时会重新回到登录页 */
    fun clear(ctx: android.content.Context) {
        isGuest = false
        ctx.getSharedPreferences("quiz_settings", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("localMode", false).apply()
    }
}

/**
 * Morph 放行闸门：登录/注册成功瞬间 CloudSync 会话已建立，主界面门禁会立刻重组。
 * 置 true 期间强制登录页继续显示，让用户先看到「绿色对勾」三段式收尾，复原后再放行。
 */
object LoginMorphGate {
    var hold by mutableStateOf(false)
    // hold 置 true 的时间戳：3s 兜底用，防止动画协程被杀后 hold 永久卡死
    var holdSince by mutableStateOf(0L)
}

/** 提交按钮三段变化：Idle 原状 → Loading 收缩成圆+旋转圆环 → Success 变绿画对勾 → Idle */
private enum class MorphStage { Idle, Loading, Success }

/**
 * 独立登录页：登录 / 注册 果冻双 Tab + 验证码 / 忘记密码分支。
 * 认证全部复用 CloudSync（云端服务），无任何本地模拟账号。
 * 登录成功无需手动跳转：CloudSync 会话变化 + LoginMorphGate 复位触发 MainActivity 门禁重组。
 */
@Composable
fun LoginScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) }              // 0=登录 1=注册
    var subMode by remember { mutableStateOf(0) }          // 登录页内：0=密码 1=验证码 2=忘记密码
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var vid by remember { mutableStateOf("") }
    var isUser by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var morph by remember { mutableStateOf(MorphStage.Idle) }
    // 各密码框小眼睛（明文切换）状态
    var loginPwVisible by remember { mutableStateOf(false) }
    var resetPwVisible by remember { mutableStateOf(false) }
    var regPwVisible by remember { mutableStateOf(false) }
    var regConfirmVisible by remember { mutableStateOf(false) }

    // M11 兜底：hold 置 true 超过 3 秒仍未复位（动画协程被杀/重建残留），强制放行，避免卡死登录页
    LaunchedEffect(LoginMorphGate.hold) {
        if (LoginMorphGate.hold && System.currentTimeMillis() - LoginMorphGate.holdSince > 3000) {
            LoginMorphGate.hold = false
        } else if (LoginMorphGate.hold) {
            delay(3000L - (System.currentTimeMillis() - LoginMorphGate.holdSince).coerceAtLeast(0))
            LoginMorphGate.hold = false
        }
    }

    /** 三段式提交：网络请求与动画时间线并行，失败提前复原，成功spinner≥1.2s→绿勾1s→复原 */
    fun submit(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        morph = MorphStage.Loading
        LoginMorphGate.hold = true
        LoginMorphGate.holdSince = System.currentTimeMillis()
        scope.launch {
            val t0 = System.currentTimeMillis()
            val r = withContext(Dispatchers.IO) { runCatching { work() } }
            val elapsed = System.currentTimeMillis() - t0
            if (r.isFailure) {
                if (elapsed < 800) delay(800 - elapsed)   // 失败也稍作停顿，避免圆环一闪而过
                morph = MorphStage.Idle
                LoginMorphGate.hold = false
                AppToast.show(r.exceptionOrNull()?.message ?: "操作失败")
            } else {
                if (elapsed < 1200) delay(1200 - elapsed) // 圆环至少转 1.2 秒
                morph = MorphStage.Success                // 变绿 + 画出对勾
                delay(1000)                               // 对勾停留 1 秒
                morph = MorphStage.Idle                   // 复原，随后门禁放行进主界面
                LoginMorphGate.hold = false
            }
            busy = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(44.dp))

        // ── 品牌区：岛灵形象 + 软光晕 + 渐入动画 ──
        val brandIn = remember { MutableTransitionState(false) }
        LaunchedEffect(Unit) { brandIn.targetState = true }
        AnimatedVisibility(
            visibleState = brandIn,
            enter = fadeIn(tween(520, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(520, easing = FastOutSlowInEasing)) { it / 4 }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    // 软光晕托底，形象像是浮在光上
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(AccentBlue.copy(alpha = 0.28f), Color.Transparent)
                                )
                            )
                    )
                    BuddyFigure(Modifier.size(76.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("刷题岛", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "愿刷过的每道题，都成为你上岸的台阶",
                    color = TextSecondary, fontSize = 13.sp
                )
            }
        }
        Spacer(Modifier.height(30.dp))

        // ── 表单卡（延迟渐入） ──
        val cardIn = remember { MutableTransitionState(false) }
        LaunchedEffect(Unit) { delay(120); cardIn.targetState = true }
        AnimatedVisibility(
            visibleState = cardIn,
            enter = fadeIn(tween(480, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(480, easing = FastOutSlowInEasing)) { it / 6 }
        ) {
        GlassCard(Modifier.fillMaxWidth(), corner = 24.dp, innerPadding = 20.dp) {
            // 果冻切换：椭圆形滑块滑动途中横向拉长成胶囊，到达终点回弹复原
            JellySegmented(
                listOf("登录", "注册"), selected = tab,
                onSelect = { tab = it; subMode = 0; vid = ""; code = ""; password = ""; confirm = "" }
            )
            Spacer(Modifier.height(20.dp))

            if (tab == 0) {
                // ---------------- 登录 ----------------
                FloatingLabelField(email, "邮箱") { if (it.length <= 64) email = it.trim() }

                // 密码框从注册页切回时弹出
                PopIn(visible = tab == 0 && subMode == 0, delayMs = 40) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        FloatingLabelField(
                            password, "密码", secret = true,
                            secretVisible = loginPwVisible,
                            onToggleSecret = { loginPwVisible = !loginPwVisible }
                        ) { if (it.length <= 32) password = it }
                    }
                }

                when (subMode) {
                    0 -> {
                        Spacer(Modifier.height(18.dp))
                        SubmitMorphButton("登录", enabled = !busy && email.contains('@') && password.isNotBlank(), stage = morph) {
                            submit {
                                val s = CloudSync.signInWithPassword(context, email, password)
                                GuestState.clear(context)
                                AppToast.show("已登录：${s.account}")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            linkText("验证码登录") { subMode = 1; vid = ""; code = "" }
                            Text(" · ", color = TextSecondary.copy(alpha = 0.5f), fontSize = 12.sp)
                            linkText("忘记密码") { subMode = 2; vid = ""; code = ""; password = "" }
                        }
                    }

                    1 -> {
                        Spacer(Modifier.height(12.dp))
                        otpBlock(busy, vid, code, { if (it.length <= 8) code = it.trim() }) {
                            submit {
                                val (v, u) = CloudSync.sendOtp(email)
                                vid = v; isUser = u
                                AppToast.show("验证码已发送，请查收邮箱")
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        SubmitMorphButton("验证并登录", enabled = !busy && vid.isNotEmpty() && code.length >= 4, stage = morph) {
                            submit {
                                val s = CloudSync.verifyAndSignIn(context, email, vid, code, isUser)
                                GuestState.clear(context)
                                AppToast.show("已登录：${s.account}")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            linkText("返回密码登录") { subMode = 0; vid = ""; code = "" }
                        }
                    }

                    else -> {
                        Spacer(Modifier.height(12.dp))
                        otpBlock(busy, vid, code, { if (it.length <= 8) code = it.trim() }, reset = true) {
                            submit {
                                val v = CloudSync.sendResetOtp(email)
                                vid = v.ifBlank { "reset" }
                                AppToast.show("重置验证码已发送，请查收")
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        FloatingLabelField(
                            password, "设置新密码", secret = true,
                            secretVisible = resetPwVisible,
                            onToggleSecret = { resetPwVisible = !resetPwVisible }
                        ) { if (it.length <= 32) password = it }
                        Spacer(Modifier.height(6.dp))
                        HelperText("密码至少 6 位")
                        Spacer(Modifier.height(18.dp))
                        SubmitMorphButton("设新密码并登录", enabled = !busy && vid.isNotEmpty() && code.length >= 4 && password.length >= 6, stage = morph) {
                            submit {
                                val s = CloudSync.resetPassword(context, email, vid, code, password)
                                GuestState.clear(context)
                                AppToast.show("密码已设置：${s.account}")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            linkText("返回密码登录") { subMode = 0; vid = ""; code = ""; password = "" }
                        }
                    }
                }
            } else {
                // ---------------- 注册 ----------------
                FloatingLabelField(email, "邮箱（用于登录与找回密码）") { if (it.length <= 64) email = it.trim() }

                // 以下三个块为注册页独有：从登录页切换过来时依次弹出
                PopIn(visible = tab == 1, delayMs = 30) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        otpBlock(busy, vid, code, { if (it.length <= 8) code = it.trim() }) {
                            submit {
                                val (v, u) = CloudSync.sendOtp(email)
                                vid = v; isUser = u
                                if (u) AppToast.show("该邮箱已注册，请直接登录")
                                else AppToast.show("验证码已发送，请查收邮箱")
                            }
                        }
                    }
                }
                PopIn(visible = tab == 1, delayMs = 100) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        FloatingLabelField(
                            password, "设置密码", secret = true,
                            secretVisible = regPwVisible,
                            onToggleSecret = { regPwVisible = !regPwVisible }
                        ) { if (it.length <= 32) password = it }
                        Spacer(Modifier.height(6.dp))
                        HelperText("密码至少 6 位")
                    }
                }
                PopIn(visible = tab == 1, delayMs = 170) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        FloatingLabelField(
                            confirm, "确认密码", secret = true,
                            secretVisible = regConfirmVisible,
                            onToggleSecret = { regConfirmVisible = !regConfirmVisible }
                        ) { if (it.length <= 32) confirm = it }
                        if (password.isNotBlank() && confirm.isNotBlank() && password != confirm) {
                            Spacer(Modifier.height(6.dp))
                            Text("两次输入的密码不一致", color = AccentRed, fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                SubmitMorphButton("注册并登录", enabled = !busy && vid.isNotEmpty() && code.length >= 4 &&
                        password.length >= 6 && password == confirm, stage = morph) {
                    submit {
                        val s = CloudSync.verifyAndSignIn(context, email, vid, code, isUser, password)
                        GuestState.clear(context)
                        AppToast.show("注册成功：${s.account}")
                    }
                }
            }
        }
        }

        Spacer(Modifier.height(24.dp))
        // 游客入口：文字链接，克制
        Text(
            "暂不登录，先本地刷题",
            color = TextSecondary, fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    if (!busy) {
                        GuestState.enter(context)
                        AppToast.show("已进入本地模式，可随时在设置里登录")
                    }
                }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "账号由云端服务托管；未登录时仅使用本地题库。",
            color = TextSecondary.copy(alpha = 0.65f), fontSize = 11.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(40.dp))
    }
}

// ================= 登录页内部组件 =================

/** 常驻灰色帮助文字（如：密码至少 6 位），输入时不消失 */
@Composable
private fun HelperText(text: String) {
    Text(
        text,
        color = TextSecondary.copy(alpha = 0.6f),
        fontSize = 11.5.sp,
        modifier = Modifier.padding(start = 4.dp)
    )
}

/**
 * 浮动标签输入框：未输入且未聚焦时标签居中显示在框内（代替占位符）；
 * 聚焦或有内容后标签缩小上移到框内顶部并一直显示。secret 时右侧带小眼睛。
 */
@Composable
private fun FloatingLabelField(
    value: String,
    label: String,
    secret: Boolean = false,
    secretVisible: Boolean = false,
    onToggleSecret: (() -> Unit)? = null,
    onChange: (String) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val floated = focused || value.isNotEmpty()
    val float by animateFloatAsState(
        targetValue = if (floated) 1f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "labelFloat"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(GlassFill.copy(alpha = 0.06f))
            .border(
                1.dp,
                if (focused) AccentBlue.copy(alpha = 0.5f) else GlassFill.copy(alpha = 0.13f),
                RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 15.dp)
    ) {
        // 浮动标签：聚焦/有内容 → 缩小上移到框内顶部，始终可见
        Text(
            label,
            color = when {
                floated && focused -> AccentBlue
                floated -> TextSecondary
                else -> TextSecondary.copy(alpha = 0.8f)
            },
            fontSize = 14.sp,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    translationY = -float * 14.dp.toPx()
                    scaleX = 1f - 0.24f * float
                    scaleY = 1f - 0.24f * float
                }
        )
        // 输入文字：浮动后略微下移，给顶部标签让位
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            visualTransformation = if (secret && !secretVisible) PasswordVisualTransformation()
            else VisualTransformation.None,
            textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .padding(end = if (onToggleSecret != null) 40.dp else 0.dp)
                .onFocusChanged { focused = it.isFocused }
                .graphicsLayer { translationY = float * 7.dp.toPx() }
        )
        // 小眼睛：明文/密文切换
        if (onToggleSecret != null) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onToggleSecret() },
                contentAlignment = Alignment.Center
            ) {
                TabIcon(
                    kind = if (secretVisible) "eye" else "eyeOff",
                    active = false,
                    size = 20.dp,
                    tint = if (secretVisible) AccentBlue else TextSecondary
                )
            }
        }
    }
}

/**
 * 注册页独有输入块的弹出动画：缩放 0.82 → 1（带回弹弹簧）+ 渐显，
 * 按 delayMs 依次错峰弹出；退出时快速缩小渐隐。
 */
@Composable
private fun PopIn(visible: Boolean, delayMs: Int = 0, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) {
        if (visible) {
            if (delayMs > 0) delay(delayMs.toLong())
            state.targetState = true
        } else {
            state.targetState = false
        }
    }
    AnimatedVisibility(
        visibleState = state,
        enter = fadeIn(tween(180)) + scaleIn(
            initialScale = 0.82f,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = 320f)
        ),
        exit = fadeOut(tween(140)) + scaleOut(
            targetScale = 0.94f,
            animationSpec = tween(140)
        )
    ) { content() }
}

/** 验证码行：输入框 + 发送按钮（同一行，高度对齐） */
@Composable
private fun otpBlock(
    busy: Boolean,
    vid: String,
    code: String,
    onCode: (String) -> Unit,
    reset: Boolean = false,
    onSend: () -> Unit
) {
    val sent = vid.isNotEmpty()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            FloatingLabelField(
                code, if (sent) "邮箱收到的验证码" else "验证码", onChange = onCode
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .height(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (!busy && !sent) AccentBlue.copy(alpha = 0.14f) else GlassFill.copy(alpha = 0.05f))
                .border(
                    1.dp,
                    if (!busy && !sent) AccentBlue.copy(alpha = 0.32f) else GlassFill.copy(alpha = 0.10f),
                    RoundedCornerShape(14.dp)
                )
                .clickable { if (!busy && !sent) onSend() }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when {
                    sent -> "已发送"
                    busy -> "发送中…"
                    reset -> "发送重置码"
                    else -> "发送验证码"
                },
                color = if (!busy && !sent) AccentBlue else TextSecondary,
                fontSize = 13.sp, fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * 提交按钮三段变化（Submit Morph）：
 * Idle：全宽按钮显示文字 →
 * 点击后文字快速淡出，宽度约 300ms（ease-in-out）收缩成圆形，圆心出现旋转加载圆环 →
 * 成功后变绿并描画白色对勾 → 对勾停留 1 秒后复原为原状。
 * 失败时圆环复原并弹 toast。
 */
@Composable
private fun SubmitMorphButton(text: String, enabled: Boolean, stage: MorphStage, onClick: () -> Unit) {
    val view = LocalView.current
    val running = stage != MorphStage.Idle
    val shrink by animateFloatAsState(
        targetValue = if (running) 1f else 0f,
        animationSpec = tween(if (running) 300 else 240, easing = FastOutSlowInEasing),
        label = "morphShrink"
    )
    val bg by animateColorAsState(
        targetValue = when {
            stage == MorphStage.Success -> AccentGreen
            enabled -> Pal.primaryBtnBg
            else -> GlassFill.copy(alpha = 0.06f)
        },
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "morphBg"
    )
    // 对勾描画进度：进入 Success 时从 0 画到 1
    val checkProg by animateFloatAsState(
        targetValue = if (stage == MorphStage.Success) 1f else 0f,
        animationSpec = tween(if (stage == MorphStage.Success) 420 else 180, easing = FastOutSlowInEasing),
        label = "morphCheck"
    )
    val spin = rememberInfiniteTransition(label = "morphSpin")
    val spinAngle by spin.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing)),
        label = "morphSpinAngle"
    )
    val contentColor = if (stage == MorphStage.Success) Color.White
    else if (enabled) Pal.primaryBtnText else TextSecondary

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(52.dp),
        contentAlignment = Alignment.Center
    ) {
        val btnW = maxWidth - (maxWidth - 52.dp) * shrink
        val corner = 14.dp + 12.dp * shrink
        Box(
            Modifier
                .width(btnW)
                .height(52.dp)
                .clip(RoundedCornerShape(corner))
                .background(bg)
                .clickable {
                    if (!running && enabled) {
                        view.hapticTick()
                        onClick()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // 阶段一：文字淡出
            Text(
                text,
                color = contentColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.graphicsLayer { alpha = (1f - shrink * 2f).coerceIn(0f, 1f) }
            )
            // 阶段二：旋转加载圆环
            if (shrink > 0.5f && stage != MorphStage.Success) {
                Canvas(
                    Modifier
                        .size(22.dp)
                        .graphicsLayer { alpha = ((shrink - 0.5f) * 2f).coerceIn(0f, 1f) }
                ) {
                    drawArc(
                        color = contentColor,
                        startAngle = spinAngle,
                        sweepAngle = 270f,
                        useCenter = false,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = 2.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    )
                }
            }
            // 阶段三：绿色底上描画白色对勾
            if (stage == MorphStage.Success) {
                Canvas(Modifier.size(24.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.16f, size.height * 0.52f)
                        lineTo(size.width * 0.42f, size.height * 0.78f)
                        lineTo(size.width * 0.84f, size.height * 0.24f)
                    }
                    val measure = PathMeasure().apply { setPath(path, false) }
                    val seg = Path()
                    measure.getSegment(0f, measure.length * checkProg, seg, true)
                    drawPath(
                        seg,
                        Color.White,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = 2.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun linkText(text: String, onClick: () -> Unit) {
    Text(
        text, color = AccentBlue, fontSize = 12.5.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 4.dp)
    )
}
