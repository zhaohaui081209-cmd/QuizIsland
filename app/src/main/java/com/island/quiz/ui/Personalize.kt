package com.island.quiz.ui

import androidx.compose.ui.graphics.Color
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 个性化：自定义背景图 + 科目列表。
 * 背景图压缩后存 filesDir/custom_bg.jpg，改完通过 [version] 通知 AuroraBackground 刷新。
 */
object Personalize {
    private const val PREFS = "quiz_settings"
    private const val KEY_SUBJECTS = "subjects"
    private const val KEY_HIDDEN = "subjectsHidden"
    private const val KEY_BG_ON = "customBgOn"

    /** 默认科目；用户可在设置里增删、排序、隐藏（钉考题库全科目） */
    val DEFAULT_SUBJECTS = listOf("语文", "数学", "信息技术", "物理", "地理", "职业适应性测试")
    private val LEGACY_DEFAULT = "语文,数学,计算机"

    /** 背景变更计数器：非 0 变化时 AuroraBackground 重新读取 */
    var version by mutableIntStateOf(0)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 全部科目（含隐藏的），按用户排序 */
    fun subjects(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY_SUBJECTS, null)
        if (raw == null || raw.trim() == LEGACY_DEFAULT) return DEFAULT_SUBJECTS  // 旧默认自动升级为新全科目
        val list = raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return list.ifEmpty { DEFAULT_SUBJECTS }
    }

    /** 隐藏的科目名集合：隐藏后首页胶囊不显示、对应题库不出现在首页（数据保留） */
    fun hiddenSubjects(ctx: Context): Set<String> {
        val raw = prefs(ctx).getString(KEY_HIDDEN, "") ?: return emptySet()
        return raw.split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
    }

    /** 首页科目胶囊的数据源：排序后的可见科目 */
    fun visibleSubjects(ctx: Context): List<String> =
        subjects(ctx).filter { it !in hiddenSubjects(ctx) }

    fun setSubjects(ctx: Context, list: List<String>) {
        prefs(ctx).edit().putString(KEY_SUBJECTS, list.joinToString(",")).apply()
        version++
    }

    fun setHiddenSubjects(ctx: Context, hidden: Set<String>) {
        prefs(ctx).edit().putString(KEY_HIDDEN, hidden.joinToString(",")).apply()
        version++
    }

    /** 科目排序 + 可见性变更后调用，通知首页刷新 */
    fun notifyChanged() { version++ }

    fun bgFile(ctx: Context): File = File(ctx.filesDir, "custom_bg.jpg")

    fun customBgEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_BG_ON, false) && bgFile(ctx).exists()

    fun setBgEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BG_ON, on).apply()
        version++
    }

    /** 把用户选的图压到合适尺寸后落盘（4~6MB 原图 → 通常几百 KB） */
    fun saveBg(ctx: Context, uri: Uri): Boolean = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        val maxSide = maxOf(opts.outWidth, opts.outHeight)
        while (maxSide / sample > 1600) sample *= 2

        val dec = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, dec)
        } ?: return false

        bgFile(ctx).outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
        }
        bmp.recycle()
        prefs(ctx).edit().putBoolean(KEY_BG_ON, true).apply()
        version++
        true
    }.getOrDefault(false)

    fun clearBg(ctx: Context) {
        runCatching { bgFile(ctx).delete() }
        prefs(ctx).edit().putBoolean(KEY_BG_ON, false).apply()
        version++
    }

    fun bgBitmap(ctx: Context): Bitmap? {
        if (!customBgEnabled(ctx)) return null
        return runCatching { BitmapFactory.decodeFile(bgFile(ctx).absolutePath) }.getOrNull()
    }
}

// ================= 设置 → 个性化 =================

@Composable
fun PersonalizeSection(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var subjects by remember { mutableStateOf(Personalize.subjects(context)) }
    var hidden by remember { mutableStateOf(Personalize.hiddenSubjects(context)) }
    var bgOn by remember { mutableStateOf(Personalize.customBgEnabled(context)) }
    var newSubject by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        GlobalBusy.show("正在处理背景图…")
        scope.launch {
            val ok = withContext(Dispatchers.IO) { Personalize.saveBg(context, uri) }
            GlobalBusy.hide()
            bgOn = ok
            AppToast.show(if (ok) "背景已更换" else "这张图读不出来，换一张试试")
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
        TopBar("个性化", onBack)
        Spacer(Modifier.height(16.dp))

        // ---- 背景图 ----
        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp) {
            Text("背景图", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "用自己的照片当底色，玻璃卡片会浮在上面",
                color = TextSecondary, fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Text(
                        if (bgOn) "换一张" else "选择图片",
                        color = AccentBlue, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                if (bgOn) {
                    GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = {
                        Personalize.clearBg(context); bgOn = false; AppToast.show("已恢复默认背景")
                    }) {
                        Text(
                            "恢复默认", color = AccentRed, fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 科目排序（原「科目编辑」）----
        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp) {
            Text("科目排序", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "长按 ⠿ 上下拖动排序，顺序即首页科目胶囊顺序；关闭开关可隐藏科目（题库数据保留，只是不在首页显示）",
                color = TextSecondary, fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))

            // 拖动排序：记录每行中心 Y，拖动越行时实时换位
            val rowCenters = remember { mutableStateMapOf<String, Float>() }
            var dragName by remember { mutableStateOf<String?>(null) }
            var dragTotal by remember { mutableFloatStateOf(0f) }

            subjects.forEach { s ->
                val isHidden = s in hidden
                Row(
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { pos ->
                            rowCenters[s] = pos.positionInRoot().y + pos.size.height / 2f
                        }
                        .graphicsLayer {
                            if (dragName == s) translationY = dragTotal
                            alpha = if (dragName == s) 0.75f else 1f
                        }
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 拖动手柄：长按上下拖
                    Text(
                        "⠿",
                        color = TextSecondary.copy(alpha = 0.7f),
                        fontSize = 16.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .pointerInput(s, subjects.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragName = s; dragTotal = 0f
                                    },
                                    onDrag = { ch, _ ->
                                        dragTotal += ch.positionChange().y
                                        ch.consume()
                                        val startCenter = rowCenters[s] ?: return@detectDragGesturesAfterLongPress
                                        val target = startCenter + dragTotal
                                        var newIdx = 0
                                        subjects.forEachIndexed { i, name ->
                                            if (name != s && (rowCenters[name] ?: 0f) < target) newIdx++
                                        }
                                        val curIdx = subjects.indexOf(s)
                                        if (newIdx != curIdx && newIdx in subjects.indices) {
                                            val l = subjects.toMutableList()
                                            l.removeAt(curIdx); l.add(newIdx, s)
                                            subjects = l
                                            dragTotal += (rowCenters[s] ?: startCenter) - startCenter
                                        }
                                    },
                                    onDragEnd = {
                                        if (dragName == s) {
                                            dragName = null; dragTotal = 0f
                                            Personalize.setSubjects(context, subjects)
                                        }
                                    },
                                    onDragCancel = { dragName = null; dragTotal = 0f }
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Text(
                        s, color = if (isHidden) TextSecondary else TextPrimary,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = if (isHidden) 0.5f else 1f }
                    )
                    Text("隐藏", color = TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    // 开关：关=隐藏
                    Box(
                        Modifier
                            .size(width = 34.dp, height = 20.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (!isHidden) AccentBlue.copy(alpha = 0.55f) else GlassFill.copy(alpha = 0.12f))
                            .clickable {
                                val next = if (isHidden) hidden - s else hidden + s
                                hidden = next
                                Personalize.setHiddenSubjects(context, next)
                            }
                    ) {
                        Box(
                            Modifier
                                .align(if (!isHidden) Alignment.CenterEnd else Alignment.CenterStart)
                                .padding(horizontal = 3.dp)
                                .size(14.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (!isHidden) Color.White else TextSecondary)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassCard(corner = 12.dp, innerPadding = 0.dp, baseAlpha = 0.08f, onClick = {
                        val next = subjects - s
                        if (next.isEmpty()) {
                            AppToast.show("至少保留一个科目")
                        } else {
                            subjects = next
                            val h2 = hidden - s
                            hidden = h2
                            Personalize.setSubjects(context, next)
                            Personalize.setHiddenSubjects(context, h2)
                        }
                    }) {
                        Text(
                            "删除", color = AccentRed, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GlassFill.copy(alpha = 0.07f))
                        .border(1.dp, GlassFill.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (newSubject.isEmpty()) {
                        Text("新增科目，如「英语」", color = TextSecondary.copy(alpha = 0.7f), fontSize = 13.sp)
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = newSubject,
                        onValueChange = { if (it.length <= 8) newSubject = it },
                        textStyle = androidx.compose.ui.text.TextStyle(
                            color = TextPrimary, fontSize = 13.sp
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(10.dp))
                GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = {
                    val n = newSubject.trim()
                    when {
                        n.isEmpty() -> AppToast.show("先输入科目名")
                        subjects.contains(n) -> AppToast.show("这个科目已经有了")
                        else -> {
                            subjects = subjects + n
                            Personalize.setSubjects(context, subjects)
                            newSubject = ""
                        }
                    }
                }) {
                    Text(
                        "添加", color = AccentGreen, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "注意：题库筛选按导入时选择的科目归属匹配，未归属的题库按标题包含科目名匹配。",
                color = TextSecondary.copy(alpha = 0.75f), fontSize = 11.sp, lineHeight = 17.sp
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- 字体大小（全局缩放，新增）----
        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp) {
            Text("字体大小", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "全局缩放 App 内所有文字（当前 ${(UiPrefs.fontScale * 100).toInt()}%）",
                color = TextSecondary, fontSize = 12.sp
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("小", color = TextSecondary, fontSize = 12.sp)
                Slider(
                    value = UiPrefs.fontScale,
                    onValueChange = { UiPrefs.setFontScale(context, (it * 20).toInt() / 20f) },
                    valueRange = 0.85f..1.25f,
                    steps = 7,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                Text("大", color = TextPrimary, fontSize = 15.sp)
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 界面语言（新增：偏好记录，翻译随版本逐步覆盖）----
        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp) {
            Text("界面语言", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "当前：" + when (UiPrefs.language) {
                    "zh-CN" -> "简体中文"
                    "zh-TW" -> "繁體中文（台灣）"
                    "zh-HK" -> "繁體中文（香港）"
                    "en" -> "English"
                    "ko" -> "한국어"
                    "ja" -> "日本語"
                    "fr" -> "Français"
                    "ru" -> "Русский"
                    "th" -> "ไทย"
                    "ug" -> "維吾爾語"
                    "bo" -> "藏語"
                    else -> UiPrefs.language
                },
                color = TextSecondary, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            var langOpen by remember { mutableStateOf(false) }
            GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = { langOpen = true }) {
                Text(
                    "选择语言", color = AccentBlue, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            if (langOpen) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { langOpen = false },
                    title = { Text("选择界面语言", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
                    text = {
                        Column {
                            val langs = listOf(
                                "zh-CN" to "简体中文", "zh-TW" to "繁體中文（台灣）",
                                "zh-HK" to "繁體中文（香港）", "en" to "English",
                                "ko" to "한국어", "ja" to "日本語", "fr" to "Français",
                                "ru" to "Русский", "th" to "ไทย",
                                "ug" to "維吾爾語", "bo" to "藏語"
                            )
                            langs.forEach { (code, label) ->
                                Text(
                                    label + if (UiPrefs.language == code) "  ✓" else "",
                                    color = if (UiPrefs.language == code) AccentBlue else TextPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            UiPrefs.setLanguage(context, code)
                                            langOpen = false
                                        }
                                        .padding(vertical = 9.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "说明：语言偏好即刻保存，各语言翻译将随版本更新逐步覆盖。",
                                color = TextSecondary, fontSize = 11.sp
                            )
                        }
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = { langOpen = false }) {
                            Text("关闭", color = AccentBlue)
                        }
                    },
                    containerColor = if (Pal.dark) Color(0xFF1B212C) else Color(0xFFFCFCFE)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 全屏背景：有自定义图就用图，没有就走原来的极光渐变 */
@Composable
fun CustomBackgroundLayer(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // version 变化时重新读图
    val v = Personalize.version
    val bmp = remember(v) { Personalize.bgBitmap(context) }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize()
        )
    }
}
