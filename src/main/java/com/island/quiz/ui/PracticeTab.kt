package com.island.quiz.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import com.island.quiz.DownloadMiniBars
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
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ================= 通用空状态（简约插画 + 引导文案，玻璃卡片包裹） =================

@Composable
fun PracticeTab(
    onStart: (paperId: String, category: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { refresh++ }
        Store.addListener(l)
        onDispose { Store.removeListener(l) }
    }
    var selected by remember { mutableStateOf<PaperDto?>(null) }
    var infoOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf(PaperSource.ALL) }
    var sortMode by remember { mutableStateOf(PaperSort.FAV) }
    var onlyFav by remember { mutableStateOf(false) }
    val subjects = remember(refresh, Personalize.version) { Personalize.visibleSubjects(context) }
    val hiddenSubjects = remember(refresh, Personalize.version) { Personalize.hiddenSubjects(context) }
    var subjectFilter by remember { mutableStateOf("全部") }

    // 题库 → 命中题目数（搜索时显示）
    fun hits(p: PaperDto, q: String): Int =
        if (q.isBlank()) 0 else p.questions.count {
            it.stem.contains(q, true) || it.options.any { o -> o.t.contains(q, true) }
        }

    val visible = remember(refresh, query, sourceFilter, sortMode, onlyFav, subjectFilter, subjects, hiddenSubjects) {
        val q = query.trim()
        var list = when (sourceFilter) {
            PaperSource.ALL -> Store.papers
            PaperSource.BUILTIN -> Store.papers.filter { Store.isBuiltin(it.id) }
            PaperSource.IMPORTED -> Store.papers.filter { !Store.isBuiltin(it.id) }
            PaperSource.ONLINE -> emptyList()
        }
        // 隐藏科目的题库不在首页出现（数据保留在 Store.imported 里）
        list = list.filter { it.subject.isBlank() || it.subject !in hiddenSubjects }
        // 科目：优先按导入时选择的科目归属匹配；未归属的按标题包含匹配
        if (subjectFilter != "全部") {
            list = list.filter { it.subject == subjectFilter || it.title.contains(subjectFilter) }
        }
        if (onlyFav) list = list.filter { Store.isFavPaper(it.id) }
        if (q.isNotEmpty()) list = list.filter {
            it.title.contains(q, true) || it.displaySource.contains(q, true) ||
                    it.questions.any { x -> x.stem.contains(q, true) || x.options.any { o -> o.t.contains(q, true) } }
        }
        when (sortMode) {
            PaperSort.FAV -> list.sortedByDescending { Store.isFavPaper(it.id) }
            PaperSort.SIZE -> list.sortedByDescending { it.questions.size }
            PaperSort.NAME -> list.sortedBy { it.title }
        }
    }

    // 导入题库：选文件 → 解析中 Loading 弹窗 → 成功/失败 Toast
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        GlobalBusy.show("正在解析题库…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    var name = "导入题库"
                    context.contentResolver.query(
                        uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
                    )?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0) ?: name
                    }
                    val paragraphs = context.contentResolver.openInputStream(uri)!!.use { ins ->
                        if (name.endsWith(".docx", true)) DocxParser.paragraphsFromDocx(ins)
                        else ins.bufferedReader().readLines().map { it.trim() }.filter { it.isNotBlank() }
                    }
                    val cleanName = cleanFileName(name)
                    QuestionParser.parse(
                        paragraphs,
                        // 题库 id 由文件名推导（稳定），同一份文件重复导入 = 覆盖原题库，
                        // 而不是每次新增一份重复题库、让历史记录断链
                        paperId = "imp-" + cleanName.hashCode().toUInt().toString(16),
                        title = cleanName.removeSuffix(".docx").removeSuffix(".txt"),
                        source = cleanName
                    )
                }
            }
            GlobalBusy.hide()
            result.onSuccess { paper ->
                if (paper.questions.isEmpty()) {
                    AppToast.show("没有识别到题目，请检查文档格式")
                } else {
                    // 导入成功后先选科目归属（可选已有科目 / 新建），确认后才落库
                    val subs = Personalize.subjects(context)
                    OverlayBus.show { dismiss ->
                        SubjectPickerCard(
                            subjects = subs,
                            onCancel = { dismiss() },
                            onConfirm = { subject ->
                                // 新建科目：加入科目清单后再落库
                                if (subject.isNotBlank() && subject !in Personalize.subjects(context)) {
                                    Personalize.setSubjects(context, Personalize.subjects(context) + subject)
                                }
                                Store.addPaper(paper.copy(subject = subject))
                                AppToast.show(
                                    "导入成功：共 ${paper.questions.size} 题" +
                                            (if (subject.isNotBlank()) " · $subject" else "")
                                )
                                dismiss()
                            }
                        )
                    }
                }
            }.onFailure {
                AppToast.show("导入失败：${it.message ?: "未知错误"}")
            }
        }
    }

    val sel = selected
    androidx.compose.animation.AnimatedContent(
        targetState = sel,
        transitionSpec = {
            val fwd = targetState != null
            (
                androidx.compose.animation.slideInHorizontally(tween(300, easing = EaseNav)) { f -> if (fwd) f / 4 else -f / 4 } +
                    fadeIn(tween(300, easing = EaseNav))
                ) togetherWith (
                androidx.compose.animation.slideOutHorizontally(tween(240, easing = EaseNav)) { f -> if (fwd) -f / 4 else f / 4 } +
                    fadeOut(tween(150))
                )
        },
        label = "paperDetail"
    ) { page ->
        if (page == null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(24.dp))
                Text("刷题岛", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("今天多刷一题 · 明天少错一题", color = TextSecondary, fontSize = 13.sp)
                DownloadMiniBars()
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 筛选：紧贴按钮右下方的浮层，无遮罩、不虚化
                    val density = LocalDensity.current
                    var filterOpen by remember { mutableStateOf(false) }
                    var filterMounted by remember { mutableStateOf(false) }
                    var btnHeight by remember { mutableStateOf(0) }
                    Box(Modifier.onGloballyPositioned { btnHeight = it.size.height }) {
                        GlassCard(
                            corner = 50.dp,
                            innerPadding = 0.dp,
                            baseAlpha = if (filterOpen) 0.13f else 0.05f,
                            onClick = {
                                if (filterOpen) filterOpen = false
                                else { filterOpen = true; filterMounted = true }
                            }
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    sourceFilter.label + if (onlyFav) " · 收藏" else "",
                                    color = TextPrimary, fontSize = 13.sp
                                )
                                Spacer(Modifier.width(5.dp))
                                TabIcon(
                                    if (filterOpen) "chevronUp" else "chevronDown",
                                    active = true, size = 12.dp,
                                    tint = if (filterOpen) AccentBlue else TextSecondary
                                )
                            }
                        }
                        if (filterMounted) {
                            Popup(
                                alignment = Alignment.TopStart,
                                offset = IntOffset(0, btnHeight + with(density) { 6.dp.roundToPx() }),
                                onDismissRequest = { filterOpen = false },
                                properties = PopupProperties(focusable = true)
                            ) {
                                FilterPopoverContent(
                                    playEnter = filterOpen,
                                    source = sourceFilter,
                                    sort = sortMode,
                                    onlyFav = onlyFav,
                                    onSource = { sourceFilter = it },
                                    onSort = { sortMode = it },
                                    onOnlyFav = { onlyFav = it }
                                )
                            }
                        }
                        LaunchedEffect(filterOpen) {
                            if (!filterOpen) {
                                delay(280)   // ≥ 退场动画 240ms，避免退场被硬切
                                filterMounted = false
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassSearchField(
                        value = query,
                        onValueChange = { query = it },
                        hint = "搜索题库或题目…",
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                // 科目筛选（主筛选）：平常只显示这一行
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KindChip("全部科目", subjectFilter == "全部") {
                        subjectFilter = "全部"
                    }
                    subjects.forEach { s ->
                        KindChip(s, subjectFilter == s) {
                            if (subjectFilter != s) subjectFilter = s
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                SectionTitle("全部题库")
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 110.dp) // 留出 Dock 高度：末项可完整露出，滚动时内容从玻璃下方掠过
                ) {
                    if (sourceFilter == PaperSource.ONLINE) {
                        item {
                            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f) {
                                Text("联网题库还没接入", color = TextPrimary, fontSize = 15.sp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "入口已预留，接入后可在这里搜索网络题库；当前只支持本地题库。",
                                    color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
                                )
                            }
                        }
                    }
                    if (visible.isEmpty() && sourceFilter != PaperSource.ONLINE) {
                        item {
                            GlassCard(Modifier.fillMaxWidth(), baseAlpha = 0.05f) {
                                Text(
                                    if (query.isNotBlank()) "没有匹配「$query」的题库或题目"
                                    else if (onlyFav) "还没有收藏的题库"
                                    else "这个筛选下没有题库",
                                    color = TextSecondary, fontSize = 14.sp
                                )
                            }
                        }
                    }
                    items(visible, key = { it.id }) { p ->
                        val fav = Store.isFavPaper(p.id)
                        GlassCard(
                            Modifier.fillMaxWidth(),
                            onClick = { selected = p },
                            onLongClick = if (Store.isBuiltin(p.id)) null else {
                                {
                                    OverlayBus.show { dismiss ->
                                        GlassConfirmCard(
                                            "删除题库",
                                            "确定删除「${p.title}」吗？\n删除后不可恢复。",
                                            "删除",
                                            onConfirm = {
                                                Store.removePaper(p.id)
                                                AppToast.show("已删除「${p.title}」")
                                            },
                                            onDismiss = { dismiss() }
                                        )
                                    }
                                }
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(p.title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                        if (fav) {
                                            Spacer(Modifier.width(6.dp))
                                            TabIcon("starFill", active = true, size = 12.dp, tint = AccentGold)
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    val src = p.displaySource
                                    val hit = hits(p, query.trim())
                                    Text(
                                        "总题量 ${p.questions.size} 题" +
                                                (if (src.isNotBlank()) " · $src" else "") +
                                                (if (hit > 0) " · 命中 $hit 题" else ""),
                                        color = if (hit > 0) AccentBlue else TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                run {
                                    GlassCard(corner = 16.dp, innerPadding = 8.dp, onClick = { Store.toggleFavPaper(p.id) }) {
                                        LikeBurstStar(fav)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Pill(if (Store.isBuiltin(p.id)) "内置" else "导入")
                            }
                        }
                    }
                    item { InfoBox("长按导入的题库可删除；点右侧 ☆ 收藏题库，收藏的会置顶；搜索框可按标题或题干内容查找。") }
                    item {
                        GlassCard(
                            Modifier.fillMaxWidth(), baseAlpha = 0.05f,
                            onClick = {
                                importLauncher.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "text/plain"
                                    )
                                )
                            }
                        ) {
                            Text("＋ 导入题库（docx / txt）", color = AccentBlue, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text("选择文件后自动识别题目、选项与解析", color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            val cats = remember(page) { listOf("全部") + page.questions.map { it.category }.distinct() }
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(20.dp))
                TopBar(page.title, { selected = null })
                Spacer(Modifier.height(10.dp))
                Text("选择要练习的知识点", color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                GlassCard(
                    Modifier.fillMaxWidth(), corner = 18.dp, baseAlpha = 0.05f,
                    onClick = { Store.toggleStrictPaper(page.id) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("主观题严格判分", color = TextPrimary, fontSize = 15.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                if (Store.isStrictPaper(page.id)) "大小写与标点都要一致（可按题单独改）"
                                else "默认忽略大小写、空格与首尾标点（可按题单独改）",
                                color = TextSecondary, fontSize = 11.sp
                            )
                        }
                        Pill(if (Store.isStrictPaper(page.id)) "已开启" else "已关闭",
                            if (Store.isStrictPaper(page.id)) AccentPurple else TextSecondary)
                    }
                }
                Spacer(Modifier.height(14.dp))
                cats.forEach { c ->
                    val count = if (c == "全部") page.questions.size else page.questions.count { it.category == c }
                    GlassCard(
                        Modifier.fillMaxWidth(), corner = 20.dp,
                        onClick = { onStart(page.id, c) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c, Modifier.weight(1f), color = TextPrimary, fontSize = 16.sp)
                            Text("$count 题", color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(120.dp))
            }
        }
    }
}

/** 可收起的使用提示框（替代常驻提示文字） */

@Composable
internal fun InfoBox(text: String) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GlassFill.copy(alpha = 0.05f))
            .border(1.dp, GlassFill.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .clickable { open = !open }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("ⓘ", color = AccentBlue, fontSize = 13.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            if (open) text else "使用提示",
            Modifier.weight(1f),
            color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
        )
        Text(if (open) "收起 ▴" else "展开 ▾", color = TextSecondary.copy(alpha = 0.6f), fontSize = 11.sp)
    }
}

@Composable
internal fun PaperFilterSheet(
    source: PaperSource,
    sort: PaperSort,
    onlyFav: Boolean,
    onSource: (PaperSource) -> Unit,
    onSort: (PaperSort) -> Unit,
    onOnlyFav: (Boolean) -> Unit
) {
    // 外层留 8dp 给投影，Popup 窗口按内容裁剪，不留余量阴影会被切掉
    Box(Modifier.width(266.dp).padding(8.dp)) {
        GlassPopoverCard(Modifier.fillMaxWidth(), corner = 20.dp, innerPadding = 14.dp) {
            Text("筛选题库", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Text("来源", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            val sources = PaperSource.values().toList()
            sources.chunked(2).forEachIndexed { rowIdx, row ->
                if (rowIdx > 0) Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { item ->
                        FilterCell(
                            item.label,
                            active = item == source,
                            modifier = Modifier.weight(1f)
                        ) { onSource(item) }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("排序", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PaperSort.values().forEach { item ->
                    FilterCell(
                        item.label,
                        active = item == sort,
                        modifier = Modifier.weight(1f)
                    ) { onSort(item) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().pointerInput(onlyFav) {
                    detectTapGestures { onOnlyFav(!onlyFav) }
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("只看收藏", Modifier.weight(1f), color = TextPrimary, fontSize = 13.sp)
                Box(
                    Modifier
                        .size(width = 34.dp, height = 20.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (onlyFav) AccentBlue.copy(alpha = 0.55f) else GlassFill.copy(alpha = 0.12f))
                ) {
                    Box(
                        Modifier
                            .align(if (onlyFav) Alignment.CenterEnd else Alignment.CenterStart)
                            .padding(horizontal = 3.dp)
                            .size(14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (onlyFav) Color.White else TextSecondary)
                    )
                }
            }
        }
    }
}

/** 浮层内的小格子选项 */

@Composable
internal fun FilterCell(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(
        modifier, corner = 11.dp, innerPadding = 0.dp,
        baseAlpha = if (active) 0.14f else 0.04f,
        onClick = onClick
    ) {
        Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (active) AccentBlue else TextPrimary,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

/** 浮层进出动画单独成组件：避免在外层 Row/Box 作用域里 AnimatedVisibility 解析到 RowScope 扩展 */

@Composable
internal fun FilterPopoverContent(
    playEnter: Boolean,
    source: PaperSource,
    sort: PaperSort,
    onlyFav: Boolean,
    onSource: (PaperSource) -> Unit,
    onSort: (PaperSort) -> Unit,
    onOnlyFav: (Boolean) -> Unit
) {
    // 关键：首次组合时用 MutableTransitionState(false) 起步，入场动画才会真正播出来
    // （直接传 visible=true 会跳过入场，只有退场有动画——就是"展开僵硬"的原因）
    val vs = remember { MutableTransitionState(false) }.apply { targetState = playEnter }
    // 入场/退场统一走全局 EaseNav 曲线（与页面切换同一条），时长进场略长、出场略短
    AnimatedVisibility(
        visibleState = vs,
        enter = fadeIn(tween(180, easing = EaseNav)) +
                scaleIn(
                    initialScale = 0.92f,
                    animationSpec = tween(200, easing = EaseNav),
                    transformOrigin = TransformOrigin(0.08f, 0f)
                ) +
                slideInVertically(tween(200, easing = EaseNav)) { -it / 8 },
        exit = fadeOut(tween(140, easing = EaseNav)) +
                scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(150, easing = EaseNav),
                    transformOrigin = TransformOrigin(0.08f, 0f)
                )
    ) {
        PaperFilterSheet(
            source = source,
            sort = sort,
            onlyFav = onlyFav,
            onSource = onSource,
            onSort = onSort,
            onOnlyFav = onOnlyFav
        )
    }
}

/** 设置/重置密码浮层：向账号邮箱发验证码 → 校验 → /v1/reset 落库新密码并自动登录 */


// ================= 收藏按钮 Like Burst（v1.12） =================

/**
 * 收藏星星爆发动画：
 * - 点击收藏时：星星先缩小到 0.8 倍，再弹到 1.2 倍（带回弹弹簧），最后回到 1 倍；颜色灰 → 金黄
 * - 星星周围炸开 9 颗小星星，向外飞散并淡出
 * - 总时长约 500ms；取消收藏只做轻微回缩，不爆散
 */
@Composable
private fun LikeBurstStar(fav: Boolean, iconSize: Dp = 15.dp) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val burst = remember { Animatable(0f) }        // 0→1 爆发进度
    var bursting by remember { mutableStateOf(false) }
    val tint by animateColorAsState(
        if (fav) AccentGold else TextSecondary,
        animationSpec = tween(220),
        label = "favTint"
    )
    // 每颗小星星的随机角度偏移（组合期固定，重组不抖动）
    val jitters = remember { List(9) { (Math.random() * 26 - 13).toFloat() } }
    val prev = remember { mutableStateOf(fav) }

    LaunchedEffect(fav) {
        if (fav == prev.value) return@LaunchedEffect   // 首次进入不触发
        prev.value = fav
        if (fav) {
            view.hapticTick()
            bursting = true
            burst.snapTo(0f)
            scale.snapTo(1f)
            launch {
                scale.animateTo(0.8f, tween(90, easing = FastOutSlowInEasing))
                scale.animateTo(1.2f, spring(dampingRatio = 0.32f, stiffness = 720f))
                scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f))
            }
            burst.animateTo(1f, tween(500, easing = LinearEasing))
            bursting = false
        } else {
            scale.snapTo(0.85f)
            scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f))
        }
    }

    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (bursting) {
            Canvas(Modifier.size(48.dp)) {
                val p = burst.value
                val eo = 1f - (1f - p) * (1f - p) * (1f - p)   // easeOutCubic：飞散先快后慢
                val d0 = 5.dp.toPx(); val d1 = 18.dp.toPx()
                for (i in jitters.indices) {
                    val ang = Math.toRadians((i * 360f / jitters.size + jitters[i]).toDouble())
                    val dist = d0 + (d1 - d0) * eo
                    drawMiniStar(
                        center.x + dist * cos(ang).toFloat(),
                        center.y + dist * sin(ang).toFloat(),
                        3.4.dp.toPx() * (1f - 0.45f * p),
                        (1f - p).coerceIn(0f, 1f)
                    )
                }
            }
        }
        Box(
            Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        ) {
            TabIcon(if (fav) "starFill" else "star", active = true, size = iconSize, tint = tint)
        }
    }
}

/** 爆散的小五角星（实心，随进度缩小淡出） */
private fun DrawScope.drawMiniStar(cx: Float, cy: Float, r: Float, alpha: Float) {
    if (alpha <= 0f || r <= 0f) return
    val path = Path()
    for (i in 0 until 10) {
        val a = Math.toRadians((i * 36 - 90).toDouble())
        val rad = if (i % 2 == 0) r else r * 0.45f
        val x = cx + rad * cos(a).toFloat()
        val y = cy + rad * sin(a).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, AccentGold.copy(alpha = alpha))
}

// ================= 导入题库 · 科目归属选择 =================

/**
 * 导入题库时选择科目归属：
 * - 可选已有科目胶囊，或在输入框里新建科目（新建后即加入科目清单并选中）
 * - 「不归属」= 不打科目标签，筛选时按标题包含匹配
 */
@Composable
private fun SubjectPickerCard(
    subjects: List<String>,
    onCancel: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var picked by remember { mutableStateOf<String?>(null) }
    var newSubject by remember { mutableStateOf("") }

    GlassCard(Modifier.fillMaxWidth(), corner = 26.dp, innerPadding = 22.dp) {
        Text("选择科目归属", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "导入的题库将归入所选科目，用于首页科目筛选",
            color = TextSecondary, fontSize = 13.sp
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KindChip("不归属", (picked ?: "").isBlank() && newSubject.isBlank()) { picked = "" }
            subjects.forEach { s ->
                KindChip(s, picked == s) { picked = s; newSubject = "" }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(GlassFill.copy(alpha = 0.07f))
                .border(1.dp, GlassFill.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (newSubject.isEmpty()) {
                Text("或新建科目，如「英语」", color = TextSecondary.copy(alpha = 0.7f), fontSize = 13.sp)
            }
            androidx.compose.foundation.text.BasicTextField(
                value = newSubject,
                onValueChange = {
                    if (it.length <= 8) { newSubject = it; if (it.isNotBlank()) picked = "" }
                },
                textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(
                Modifier.weight(1f).height(46.dp), corner = 16.dp,
                baseAlpha = 0.05f, innerPadding = 0.dp, onClick = onCancel
            ) {
                Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                    Text("取消", color = TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
            GlassCard(
                Modifier.weight(1f).height(46.dp), corner = 16.dp, innerPadding = 0.dp,
                onClick = { onConfirm(newSubject.trim().ifBlank { picked.orEmpty() }) }
            ) {
                Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                    Text("确定导入", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
