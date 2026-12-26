package com.island.quiz.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// ================= 课本数据 =================

data class BookChapter(val id: String, val title: String, val asset: String, val pages: Int)

data class BookInfo(
    val id: String,
    val title: String,
    val subtitle: String,
    val tint: Color,
    val chapters: List<BookChapter>
)

object Textbooks {
    private val CN = listOf(
        "一", "二", "三", "四", "五", "六", "七", "八", "九", "十",
        "十一", "十二", "十三", "十四"
    )

    private fun chapters(code: String, pages: List<Int>): List<BookChapter> =
        pages.mapIndexed { i, p ->
            BookChapter(
                id = "$code${i + 1}",
                title = "第${CN[i]}章",
                asset = "textbooks/$code/${(i + 1).toString().padStart(2, '0')}.pdf",
                pages = p
            )
        }

    val books = listOf(
        BookInfo(
            "yw", "语文", "基础模块 · 全 6 章 · 184 页", Color(0xFFFF9A62),
            chapters("yw", listOf(24, 41, 31, 23, 26, 39))
        ),
        BookInfo(
            "ma", "数学", "基础模块 · 全 14 章 · 183 页", Color(0xFF5AC8FA),
            chapters("ma", listOf(12, 14, 15, 13, 20, 13, 8, 15, 8, 4, 23, 16, 6, 16))
        )
    )

    fun book(id: String): BookInfo? = books.firstOrNull { it.id == id }
    fun chapter(bookId: String, chapterId: String): BookChapter? =
        book(bookId)?.chapters?.firstOrNull { it.id == chapterId }

    fun totalPages(b: BookInfo): Int = b.chapters.sumOf { it.pages }
}

object BookProgress {
    private const val P = "book_progress"
    private const val LAST = "last_chapter"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    fun page(ctx: Context, chapterId: String): Int = prefs(ctx).getInt(chapterId, 0)

    fun save(ctx: Context, chapterId: String, page: Int) {
        prefs(ctx).edit().putInt(chapterId, page).putString(LAST, chapterId).apply()
    }

    fun readCount(ctx: Context, book: BookInfo): Int =
        book.chapters.count { page(ctx, it.id) > 0 }

    fun lastChapter(ctx: Context): String? = prefs(ctx).getString(LAST, null)

    fun ratio(ctx: Context, book: BookInfo): Float {
        val total = Textbooks.totalPages(book).coerceAtLeast(1)
        val read = book.chapters.sumOf { c -> page(ctx, c.id).coerceAtMost(c.pages) }
        return (read.toFloat() / total).coerceIn(0f, 1f)
    }
}

// ================= 课本 Tab（书架） =================

@Composable
fun TextbookTab(
    onOpenBook: (String) -> Unit,
    onOpenNovel: (String) -> Unit = {},
    onOpenNotes: (String) -> Unit = {},
    onOpenTextNovel: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE) }
    var novels by remember { mutableStateOf(NovelLibrary.list(context)) }
    var novelInfos by remember { mutableStateOf(novels.map { NovelUi(it.first, it.second, 320) }) }
    var textNovels by remember { mutableStateOf(TextNovelLibrary.index(context)) }   // 轻量索引：首帧即全量
    var coverVersion by remember { androidx.compose.runtime.mutableIntStateOf(0) }   // 封面更新计数，驱动书架刷新

    var showTutorial by remember {
        mutableStateOf(
            !context.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE)
                .getBoolean("shelf_tutorial_v1", false)
        )
    }

    val pickNovel = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { NovelLibrary.import(context, uri) }
            .onSuccess { n ->
                novels = NovelLibrary.list(context)
                AppToast.show("《$n》已上架")
            }
            .onFailure { AppToast.show(it.message ?: "导入失败") }
    }

    LaunchedEffect(Unit) {
        // 预装内置小说（用户导入的 PDF），然后重新列书架；内置 10 本走文本阅读器
        withContext(Dispatchers.IO) {
            NovelLibrary.seedFromAssets(context)
            // 去重清理只跑一次（升级后删除 filesDir 里的重复内置 PDF）
            val cleaned = prefs.getBoolean("dup_clean_v1", false)
            if (!cleaned) {
                TextNovelLibrary.list(context).forEach { tn ->
                    runCatching { NovelLibrary.file(context, tn.title).delete() }
                    runCatching { NovelLibrary.coverFile(context, tn.title).delete() }
                }
                prefs.edit().putBoolean("dup_clean_v1", true).apply()
            }
            textNovels = TextNovelLibrary.list(context)
            // 第一段：本地设计封面快拷（毫秒级/本，全部书 1 秒内齐）
            textNovels.forEach { tn ->
                if (TextNovelLibrary.ensureCoverLocal(context, tn.id, tn.title)) {
                    coverVersion = coverVersion + 1
                }
            }
        }
        // 第二段：豆瓣官方封面慢速升级（独立协程，网络超时不阻塞本地封面）
        withContext(Dispatchers.IO) {
            textNovels.forEach { tn ->
                if (TextNovelLibrary.fetchCoverOnline(context, tn.id, tn.title)) {
                    coverVersion = coverVersion + 1
                }
            }
        }
        novels = NovelLibrary.list(context)
    }

    LaunchedEffect(novels) {
        novelInfos = novels.map { (n, f) ->
            val pages = withContext(Dispatchers.IO) {
                runCatching {
                    NovelLibrary.ensureCover(context, n)
                    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { r -> r.pageCount }
                    }
                }.getOrDefault(320)
            }
            NovelUi(n, f, pages)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Column {
            Text("书架", color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("课本 · 小说 · 都在架上", color = TextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(28.dp))
        Text("左右滑动选书 · 中间的书突出 · 点一下翻开", color = TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item {
                // remember 固定实例：避免 pointerInput 因列表重建而不停重启吞掉点击
                val allBooks = remember(novelInfos, textNovels, coverVersion) { buildList {
                    add(ShelfBook("yw", "语文", Color(0xFFE8874A), 184, true, "covers/yw.jpg"))
                    add(ShelfBook("ma", "数学", Color(0xFF3E9BD6), 183, true, "covers/ma.jpg"))
                    add(ShelfBook("jsj", "计算机", Color(0xFF8B93A5), 96, false, "covers/jsj.jpg"))
                    textNovels.forEachIndexed { idx, tn ->
                        add(
                            ShelfBook(
                                id = tn.id,
                                title = tn.title.take(6),
                                tint = NovelTints[idx % NovelTints.size],
                                pages = tn.pages,
                                enabled = true,
                                coverPath = TextNovelLibrary.coverFile(context, tn.id)
                                    .takeIf { it.exists() }?.absolutePath,
                                isText = true
                            )
                        )
                    }
                    novelInfos.forEachIndexed { idx, nv ->
                        add(
                            ShelfBook(
                                id = nv.name,
                                title = nv.name.take(6),
                                tint = NovelTints[(idx + textNovels.size) % NovelTints.size],
                                pages = nv.pages,
                                enabled = true,
                                coverPath = NovelLibrary.coverFile(context, nv.name)
                                    .takeIf { it.exists() }?.absolutePath
                            )
                        )
                    }
                }
                }
                Spacer(Modifier.height(10.dp))
                ShelfRow(allBooks) { i ->
                    val b = allBooks[i]
                    when {
                        b.id == "jsj" -> AppToast.show("计算机课本整理中，敬请期待")
                        b.id == "yw" || b.id == "ma" -> onOpenBook(b.id)
                        b.isText -> onOpenTextNovel(b.id)
                        else -> onOpenNovel(b.id)
                    }
                }
                Spacer(Modifier.height(0.dp))
                ShelfRail()
                // 导入是独立按钮，不占书位
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    GlassCard(
                        corner = 14.dp,
                        innerPadding = 0.dp,
                        baseAlpha = 0.06f,
                        onClick = { pickNovel.launch(arrayOf("application/pdf")) }
                    ) {
                        Text(
                            "＋ 导入小说 PDF",
                            color = AccentGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.height(10.dp))
                Text("抄写笔记", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    "按考纲板块整理的知识清单，可整本或分段复制；不依赖课本 PDF",
                    color = TextSecondary, fontSize = 11.5.sp, lineHeight = 17.sp
                )
            }
            items(3) { i ->
                val ids = listOf("yw", "ma", "jsj")
                val id = ids[i]
                val count = BookNotes.of(id).sumOf { it.lines.size }
                GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, innerPadding = 0.dp, onClick = { onOpenNotes(id) }) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TabIcon("doc", active = true, size = 18.dp, tint = AccentGreen)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${BookNotes.titleOf(id)}笔记",
                                color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(2.dp))
                            Text("$count 条 · 可一键复制", color = TextSecondary, fontSize = 11.sp)
                        }
                        TabIcon("chevronRight", active = true, size = 15.dp, tint = TextSecondary)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showTutorial,
            enter = fadeIn(tween(200, easing = TasteMotion.Ease)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(TasteMotion.IN, easing = TasteMotion.Ease)),
            exit = fadeOut(tween(180, easing = TasteMotion.Ease)) +
                    scaleOut(targetScale = 0.94f, animationSpec = tween(TasteMotion.OUT, easing = TasteMotion.Ease))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable { },
                contentAlignment = Alignment.Center
            ) {
                GlassCard(Modifier.fillMaxWidth(), corner = 24.dp) {
                    Text("书架使用教程", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    TutorialStep("1", "左右滑动书架，中间那本会向前凸出，像从真书架上抽出来")
                    TutorialStep("2", "点旁边任何一本书：它自动滑到中间并凸出")
                    TutorialStep("3", "再点一下凸出的那本：直接进入阅读")
                    TutorialStep("4", "下方「＋ 导入小说 PDF」：选自己买的 PDF 小说即可上架（纯本地，不上传不分享）")
                    TutorialStep("5", "下方「抄写笔记」：按考纲整理的知识清单，可整本复制")
                    Spacer(Modifier.height(14.dp))
                    GlassCard(
                        Modifier.fillMaxWidth(),
                        corner = 14.dp,
                        onClick = {
                            context.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE)
                                .edit().putBoolean("shelf_tutorial_v1", true).apply()
                            showTutorial = false
                        }
                    ) {
                        Text(
                            "知道了，开始用",
                            color = AccentGreen, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialStep(no: String, text: String) {
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AccentGreen.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(no, color = AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = TextPrimary, fontSize = 12.5.sp, lineHeight = 19.sp)
    }
}

// ================= 书架轮播 =================

private data class NovelUi(val name: String, val file: java.io.File, val pages: Int)

private fun darkenColor(c: Color, fraction: Float): Color = Color(
    red = c.red * (1f - fraction),
    green = c.green * (1f - fraction),
    blue = c.blue * (1f - fraction),
    alpha = c.alpha
)

// 书脊文字颜色随书脊颜色：浅色书脊用深字，深色用白字
private fun spineInk(c: Color): Color =
    if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue > 0.62f) Color(0xFF3C4150) else Color.White

// 统一书架数据（课本 / 课外书 / 导入卡共用）
// coverPath："covers/xxx.jpg" = assets 内封面；绝对路径 = 本地文件封面（小说 PDF 第一页）
private data class ShelfBook(
    val id: String,
    val title: String,
    val tint: Color,
    val pages: Int,
    val enabled: Boolean,
    val coverPath: String? = null,
    val isText: Boolean = false
)

// 统一尺寸（严格仿轻小说文库：所有书同一厚度、同一高度，只有封面/书名不同）
private fun shelfThick(pages: Int): Dp = 14.dp

private fun shelfBookH(pages: Int): Dp = 168.dp

// 仿轻小说文库立体书架的深度轴投影参数
private val SHELF_COVER_W = 96.dp       // 封面面板宽（沿深度轴）
private val SHELF_DEPTH_X = 0.66f       // 深度轴水平分量
private val SHELF_DEPTH_Y = 0.30f       // 深度轴垂直分量
private val SHELF_RISE = SHELF_COVER_W * SHELF_DEPTH_Y  // 顶面抬起高度 ≈ 28.8dp
private val SHELF_PITCH = 24.dp         // 槽位宽（紧凑挨着：书脊 + 露出的一条封面边）
private val SHELF_DRAW_W = 80.dp        // 单本绘制宽度（封面脸向右溢出画到邻槽上方）
private val SHELF_PULL = 56.dp          // 拉出距离（突出适中，抽出后封面完全露出）

private fun shelfViewportCenter(info: LazyListLayoutInfo): Float =
    (info.viewportStartOffset + info.viewportEndOffset) / 2f

// 拉出权重：0=平放，1=完全抽出（cos² 曲线，作用半径 ±1.5 本，仿轻小说文库）。
// 只在 graphicsLayer 的绘制阶段逐帧调用，滚动全程不触发重组——这是丝滑的关键。
private fun shelfWeight(info: LazyListLayoutInfo, slot: Int): Float {
    val mine = info.visibleItemsInfo.firstOrNull { it.index == slot } ?: return 0f
    val step = (mine.size + info.mainAxisItemSpacing).coerceAtLeast(1).toFloat()
    val c = shelfViewportCenter(info)
    val d = ((mine.offset + mine.size / 2f - c) / step).coerceIn(-3f, 3f)
    val ad = kotlin.math.abs(d)
    return if (ad >= 1.5f) 0f else {
        val v = kotlin.math.cos(ad / 1.5f * 1.5707963f)
        v * v
    }
}

private fun LazyListState.isShelfCentered(index: Int): Boolean {
    val info = layoutInfo
    val mine = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return kotlin.math.abs(mine.offset + mine.size / 2f - shelfViewportCenter(info)) <
            mine.size * 0.45f
}

private fun LazyListState.shelfToCenter(
    index: Int,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val info = layoutInfo
    val mine = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (mine == null) {
        scope.launch { animateScrollToItem(index) }
        return
    }
    val delta = mine.offset + mine.size / 2f - shelfViewportCenter(info)
    scope.launch { animateScrollBy(delta) }
}

// 封面位图缓存（同一路径只解码一次；循环复制多份共用）
// 封面位图缓存（LRU，上限 24 本；键含文件 mtime，封面升级后自动重解码）
private val coverCache = java.util.Collections.synchronizedMap(
    object : java.util.LinkedHashMap<String, android.graphics.Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, android.graphics.Bitmap?>): Boolean =
            size > 24
    }
)

// 唯一的书架行（严格仿轻小说文库）：书少 → 整组居中点选；书多 → 滑动居中。
// 都只有「中间/选中的那本」向前凸出，不循环。
@Composable
private fun ShelfRow(
    books: List<ShelfBook>,
    onCentered: (Int) -> Unit
) {
    val n = books.size
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    // 书少（≤4 本）整组居中点选；5 本及以上必走滑动模式（保证有真实的滑动范围）
    val fits = n <= 4

    if (fits) {
        // 全部可见：整组居中，点谁谁凸出，点凸出的直接打开
        var sel by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(n, books) {
                    detectTapGestures { pos ->
                        val pitchPx = SHELF_PITCH.toPx()
                        val centerPx = size.width / 2f
                        val runPx = (SHELF_COVER_W * SHELF_DEPTH_X).toPx()
                        // 从右往左找「画在最上面」的那本：书脊/封面/顶面 任一处命中都算它（所见即所得）
                        val hit = books.indices.sortedDescending().firstOrNull { i ->
                            val w = if (i == sel) 1f else 0f
                            val tx = -(SHELF_PULL * w * SHELF_DEPTH_X).toPx()
                            val lane = centerPx + (i - (n - 1) / 2f) * pitchPx
                            val left = lane + tx
                            pos.x >= left && pos.x <= left + shelfThick(books[i].pages).toPx() + runPx
                        }
                        val i = hit ?: ((pos.x - centerPx) / pitchPx + (n - 1) / 2f)
                            .roundToInt().coerceIn(0, n - 1)
                        if (i == sel) onCentered(sel) else sel = i
                    }
                }
        ) {
            books.forEachIndexed { idx, b ->
                val wAnim by animateFloatAsState(
                    targetValue = if (idx == sel) 1f else 0f,
                    label = "shelfPull"
                )
                StandingBook(no = idx + 1, book = b, pullWeight = wAnim, isLast = idx == books.lastIndex)
            }
        }
    } else {
        // 两侧居中垫宽：任意一本都能滑到正中间；初始滚动到「从左排满」的位置
        val scope = rememberCoroutineScope()
        val listState = rememberLazyListState()
        val density = LocalDensity.current
        val sidePad = (screenW / 2 - SHELF_PITCH / 2).coerceAtLeast(26.dp)
        // 选中态 = 凸出态：滚动/停稳时实时跟踪居中的书（状态层，必然生效），
        // 叠加 graphicsLayer 的绘制阶段权重（滚动中的实时微凸）——双保险
        var sel by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
        LaunchedEffect(sidePad, listState) {
            snapshotFlow {
                val info = listState.layoutInfo
                val c = shelfViewportCenter(info)
                info.visibleItemsInfo.minByOrNull {
                    kotlin.math.abs(it.offset + it.size / 2f - c)
                }?.index ?: -1
            }.collect { nearest -> if (nearest >= 0) sel = nearest }
        }
        LaunchedEffect(sidePad) {
            listState.scrollToItem(0)
            listState.scrollBy(with(density) { (sidePad - 26.dp).coerceAtLeast(0.dp).roundToPx().toFloat() })
        }
        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState, snapPosition = SnapPosition.Center),
            contentPadding = PaddingValues(horizontal = sidePad),
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(n, books) {
                    detectTapGestures { pos ->
                        val info = listState.layoutInfo
                        val vis = info.visibleItemsInfo
                        if (vis.isEmpty()) return@detectTapGestures
                        // 只认「点在哪本书上」：最近槽位
                        val px = pos.x - sidePad.toPx()
                        val runPx = (SHELF_COVER_W * SHELF_DEPTH_X).toPx()
                        // 点在首书之前 / 末书书脊之后的外部空白 → 忽略（不跳书）
                        val firstVis = vis.minByOrNull { it.offset } ?: return@detectTapGestures
                        val lastVis = vis.maxByOrNull { it.offset } ?: return@detectTapGestures
                        val lastFaceRight = lastVis.offset + shelfThick(books[lastVis.index].pages).toPx() +
                                (SHELF_COVER_W * SHELF_DEPTH_X).toPx()
                        if (px < firstVis.offset || px > lastFaceRight) {
                            return@detectTapGestures
                        }
                        // 从右往左找「画在最上面」的那本（含拉出位移的视觉覆盖范围）
                        val hit = vis.sortedByDescending { it.index }.firstOrNull { item ->
                            val w = maxOf(
                                shelfWeight(info, item.index),
                                if (item.index == sel) 1f else 0f
                            )
                            val tx = -(SHELF_PULL * w * SHELF_DEPTH_X).toPx()
                            val left = item.offset + tx
                            px >= left && px <= left + shelfThick(books[item.index].pages).toPx() + runPx
                        }
                        val i = hit?.index
                            ?: vis.minByOrNull {
                                kotlin.math.abs(it.offset + it.size / 2f - px)
                            }?.index
                            ?: return@detectTapGestures
                        if (i == sel) {
                            onCentered(i)
                        } else {
                            sel = i
                            listState.shelfToCenter(i, scope)
                        }
                    }
                }
        ) {
            items(n) { slot ->
                val selAnim by animateFloatAsState(
                    targetValue = if (slot == sel) 1f else 0f,
                    label = "shelfSel"
                )
                StandingBook(
                    no = slot + 1,
                    book = books[slot],
                    slot = slot,
                    listState = listState,
                    selBoost = selAnim,
                    isLast = slot == n - 1
                )
            }
        }
    }
}

// 立体书（严格仿轻小说文库）：竖面书脊 + 上面页边 + 斜投影封面脸，三面共顶点。
// 槽位宽只有 24dp（紧凑挨着），封面脸向右溢出画到邻槽上方，由右边那本自然压住。
// pullWeight >= 0 → 静态权重（全部可见模式）；否则由 listState 在绘制阶段逐帧计算（零重组）。
@Composable
private fun StandingBook(
    no: Int,
    book: ShelfBook,
    slot: Int = 0,
    listState: LazyListState? = null,
    pullWeight: Float = -1f,
    selBoost: Float = 0f,
    isLast: Boolean = false
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val thick = shelfThick(book.pages)
    val bookH = shelfBookH(book.pages)
    // 封面图：assets 或本地文件，后台解码 + 全局缓存
    val coverKey = book.coverPath?.let { p -> "$p#${java.io.File(p).lastModified()}" } ?: "none"
    val coverBmp by produceState<android.graphics.Bitmap?>(initialValue = null, coverKey) {
        val p = book.coverPath ?: return@produceState
        coverCache[coverKey]?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bmp = when {
                    p.startsWith("covers/") ->
                        context.assets.open(p).use {
                            android.graphics.BitmapFactory.decodeStream(it)
                        }
                    else -> android.graphics.BitmapFactory.decodeFile(p)
                }
                bmp?.let { coverCache[coverKey] = it }
                bmp
            }.getOrNull()
        }
    }
    // 书脊颜色：导入的书从封面图取主色（正面有封面，侧面也配套）
    val spineTint = remember(coverBmp, book.tint, book.coverPath) {
        val b = coverBmp
        if (b != null && book.coverPath != null && !book.coverPath.startsWith("covers/")) {
            val small = android.graphics.Bitmap.createScaledBitmap(b, 1, 1, true)
            val px = small.getPixel(0, 0)
            if (small !== b) small.recycle()
            Color(
                android.graphics.Color.red(px),
                android.graphics.Color.green(px),
                android.graphics.Color.blue(px)
            )
        } else book.tint
    }
    Box(
        Modifier
            .width(SHELF_PITCH)
            .height(SHELF_RISE + bookH)   // 书底与架板顶面同线；选中书放大后自然插入板沿
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    val wPos = if (pullWeight >= 0f) pullWeight
                    else shelfWeight(listState?.layoutInfo ?: return@graphicsLayer, slot)
                    val w = maxOf(wPos, selBoost)
                    val pull = w * SHELF_PULL.value * density.density
                    translationX = -pull * SHELF_DEPTH_X
                    translationY = pull * SHELF_DEPTH_Y - w * 17f * density.density
                    scaleX = 1f + 0.05f * w
                    scaleY = 1f + 0.05f * w
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                }
        ) {
            // 上面（页边）+ 封面脸（斜投影贴封面图，仿轻小说文库；无封面时渐变兜底）
            Canvas(Modifier.size(SHELF_DRAW_W, SHELF_RISE + bookH)) {
                val th = thick.toPx()
                val pw = SHELF_COVER_W.toPx()
                val ph = bookH.toPx()
                val rise = SHELF_RISE.toPx()
                val run = pw * SHELF_DEPTH_X
                // 上面：书脊顶部沿深度轴向右上（页边，奶白色）
                val top = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, rise)
                    lineTo(th, rise)
                    lineTo(th + run, 0f)
                    lineTo(run, 0f)
                    close()
                }
                drawPath(top, color = if (Pal.dark) Color(0xFF2A3040) else Color(0xFFF2F0E9))
                for (k in 1..3) {
                    val fx = th * k / 4f
                    drawLine(
                        color = Color.Gray.copy(alpha = 0.28f),
                        start = Offset(fx, rise - 1f),
                        end = Offset(fx + run, 1f),
                        strokeWidth = 1f
                    )
                }
                // 封面脸
                val face = androidx.compose.ui.graphics.Path().apply {
                    moveTo(th, rise)
                    lineTo(th + run, 0f)
                    lineTo(th + run, ph)
                    lineTo(th, rise + ph)
                    close()
                }
                val bmp = coverBmp
                if (bmp != null) {
                    // 矩阵：u(图宽)→沿深度轴斜伸，v(图高)→竖直向下
                    val m = android.graphics.Matrix()
                    val bw = bmp.width.toFloat()
                    val bh = bmp.height.toFloat()
                    m.setValues(
                        floatArrayOf(
                            SHELF_DEPTH_X * pw / bw, 0f, th,
                            -SHELF_DEPTH_Y * pw / bw, ph / bh, rise,
                            0f, 0f, 1f
                        )
                    )
                    drawIntoCanvas { c ->
                        c.nativeCanvas.drawBitmap(bmp, m, null)
                    }
                } else {
                    drawPath(
                        face,
                        brush = Brush.horizontalGradient(
                            listOf(darkenColor(book.tint, 0.20f), darkenColor(book.tint, 0.06f))
                        )
                    )
                }
                drawPath(
                    face,
                    color = if (Pal.dark) Color.White.copy(alpha = 0.14f)
                    else Color(0xFF111827).copy(alpha = 0.10f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8f)
                )
            }
            // 书脊正面：竖排书名 + 编号 + 底部圆点，像真书架上的书。
            // 阴影只跟书脊轮廓走（之前打在整块透明区域上，像白卡）
            Box(
                Modifier
                    .offset(y = SHELF_RISE)
                    .graphicsLayer {
                        val w2: Float = if (pullWeight >= 0f) pullWeight
                        else shelfWeight(listState?.layoutInfo ?: return@graphicsLayer, slot)
                        shadowElevation = 2f + 15f * w2
                        shape = RoundedCornerShape(
                            topStart = 3.dp, topEnd = 3.dp,
                            bottomStart = 1.dp, bottomEnd = 1.dp
                        )
                    }
                    .width(thick)
                    .height(bookH)
                    .clip(
                        RoundedCornerShape(
                            topStart = 3.dp, topEnd = 3.dp,
                            bottomStart = 1.dp, bottomEnd = 1.dp
                        )
                    )
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                darkenColor(spineTint, 0.12f),
                                spineTint,
                                darkenColor(spineTint, 0.12f)
                            )
                        )
                    )
                    .border(
                        0.6.dp,
                        if (Pal.dark) Color.White.copy(alpha = 0.16f)
                        else Color(0xFF111827).copy(alpha = 0.08f),
                        RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
                    )
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        no.toString().padStart(2, '0'),
                        color = spineInk(spineTint).copy(alpha = 0.8f),
                        fontSize = 6.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            book.title.take(6).toCharArray().joinToString("\n"),
                            color = spineInk(spineTint),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 9.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 8
                        )
                    }
                    Box(
                        Modifier
                            .size(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(spineInk(spineTint).copy(alpha = 0.55f))
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfRail() {
    val dark = Pal.dark
    val shape = RoundedCornerShape(4.dp)
    val shadowColor = if (dark) Color(0x66000000) else Color(0x1F17202A)
    Column(
        Modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
    ) {
        // 哑光薄层板：小圆角、两段明暗和接触暗线，不再模拟塑料圆管或金色木条。
        Box(
            Modifier
                .fillMaxWidth()
                .height(14.dp)
                .shadow(6.dp, shape, spotColor = shadowColor, ambientColor = shadowColor)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        if (dark) {
                            listOf(Color(0xFF434C58), Color(0xFF252D36))
                        } else {
                            listOf(Color(0xFFD8D6D0), Color(0xFFAAA8A2))
                        }
                    )
                )
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = if (dark) 0.22f else 0.12f),
                                if (dark) Color(0xFF3A434E) else Color(0xFFC9C7C1)
                            )
                        )
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.Black.copy(alpha = if (dark) 0.24f else 0.12f))
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(5.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = if (dark) 0.16f else 0.08f),
                            Color.Transparent
                        )
                    )
                )
        )
    }
}

// ================= 书架轮播：课外书 =================

private val NovelTints = listOf(
    Color(0xFF7C6BD6), Color(0xFF3FA98E), Color(0xFFD66B8E),
    Color(0xFFD69B4A), Color(0xFF5B8FD6), Color(0xFF9A6BD6)
)

// ================= 课外书库与阅读器 =================

object NovelLibrary {
    fun dir(ctx: Context): java.io.File =
        java.io.File(ctx.filesDir, "novels").apply { if (!exists()) mkdirs() }

    fun list(ctx: Context): List<Pair<String, java.io.File>> =
        dir(ctx).listFiles { f -> f.isFile && f.extension.equals("pdf", true) }
            ?.sortedBy { it.name }?.map { it.nameWithoutExtension to it }
            ?: emptyList()

    fun file(ctx: Context, id: String): java.io.File = java.io.File(dir(ctx), "$id.pdf")

    fun coverFile(ctx: Context, id: String): java.io.File =
        java.io.File(dir(ctx), "${id}_cover.jpg")

    // 用小说 PDF 第一页生成封面缓存（书架封面显示用）
    fun ensureCover(ctx: Context, id: String) {
        val c = coverFile(ctx, id)
        if (c.exists() && c.length() > 0L) return
        runCatching {
            val f = file(ctx, id)
            if (!f.exists()) return
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    val page = r.openPage(0)
                    try {
                        val scale = 480f / page.width
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(480, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(
                            bmp, null,
                            android.graphics.Matrix().apply { setScale(scale, scale) },
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                        )
                        java.io.FileOutputStream(c).use {
                            bmp.compress(Bitmap.CompressFormat.JPEG, 85, it)
                        }
                        bmp.recycle()
                    } finally {
                        page.close()
                    }
                }
            }
        }
    }

    // 首次启动：把内置在 assets/novels 的书释放到本地书库（幂等）
    fun seedFromAssets(ctx: Context) {
        val names = runCatching { ctx.assets.list("novels") ?: emptyArray() }
            .getOrDefault(emptyArray())
        val textTitles = TextNovelLibrary.ids(ctx).mapNotNull { id ->
            TextNovelLibrary.load(ctx, id)?.title
        }.toSet()
        names.forEach { name ->
            if (name.removeSuffix(".pdf") in textTitles) return@forEach  // 内置书已是文本版，跳过
            val dest = java.io.File(dir(ctx), name)
            if (!dest.exists() || dest.length() == 0L) {
                ctx.assets.open("novels/$name").use { ins ->
                    dest.outputStream().use { ins.copyTo(it) }
                }
            }
        }
    }

    fun import(ctx: Context, uri: Uri): String {
        val raw = runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "课外书"
        val safe = raw.removeSuffix(".pdf").removeSuffix(".PDF")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { "课外书" }
        val f = file(ctx, safe)
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            f.outputStream().use { ins.copyTo(it) }
        } ?: throw Exception("无法读取所选文件")
        if (f.length() == 0L) throw Exception("文件为空")
        return safe
    }
}

// ================= 阅读记录（阅读报告 / 阅读历史） =================

object ReadingLog {
    data class Entry(val id: String, val title: String, val page: Int, val total: Int, val ts: Long)

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("reading_log", Context.MODE_PRIVATE)

    fun record(ctx: Context, id: String, title: String, page: Int, total: Int) {
        val arr = runCatching {
            org.json.JSONArray(prefs(ctx).getString("entries", "[]"))
        }.getOrDefault(org.json.JSONArray())
        val out = org.json.JSONArray()
        for (i in 0 until arr.length()) {
            if (arr.getJSONObject(i).optString("id") != id) out.put(arr.getJSONObject(i))
        }
        val o = org.json.JSONObject()
        o.put("id", id)
        o.put("title", title)
        o.put("page", page.coerceAtLeast(0))
        o.put("total", total.coerceAtLeast(1))
        o.put("ts", System.currentTimeMillis())
        out.put(o)
        prefs(ctx).edit().putString("entries", out.toString()).apply()
    }

    fun list(ctx: Context): List<Entry> = runCatching {
        val arr = org.json.JSONArray(prefs(ctx).getString("entries", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(
                o.optString("id"), o.optString("title"),
                o.optInt("page"), o.optInt("total", 1), o.optLong("ts")
            )
        }
    }.getOrDefault(emptyList()).sortedByDescending { it.ts }

    fun coverOf(ctx: Context, id: String): String? = when {
        id.startsWith("yw") -> "covers/yw.jpg"
        id.startsWith("ma") -> "covers/ma.jpg"
        id.startsWith("jsj") -> "covers/jsj.jpg"
        else -> NovelLibrary.coverFile(ctx, id).takeIf { it.exists() }?.absolutePath
    }
}

@Composable
fun NovelReaderScreen(novelId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val path = remember { NovelLibrary.file(context, novelId).absolutePath }
    var error by remember { mutableStateOf("") }
    val doc by produceState<PdfDoc?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = java.io.File(path)
                if (!f.exists() || f.length() == 0L) error("课外书文件不存在")
                val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                val first = renderer.openPage(0)
                val r = first.height.toFloat() / first.width
                first.close()
                PdfDoc(pfd, renderer, r, renderer.pageCount)
            }.onFailure { e -> error = e.message ?: "打不开这本书" }
                .getOrNull()
        }
    }

    val density = LocalDensity.current
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val pageWidth: Dp = screenW - 24.dp
    val renderW = with(density) { screenW.roundToPx() }
    val scope = rememberCoroutineScope()
    val isDark = Pal.dark
    val bg = if (isDark) Color(0xFF0B0D12) else Color(0xFFF1F2F6)

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
    ) {
        when {
            error.isNotBlank() -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("打不开这本课外书", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(error, color = TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
            doc == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在准备…", color = TextSecondary, fontSize = 13.sp)
            }
            else -> {
                val d = doc!!
                val savedPage = remember(novelId) {
                    ReadingLog.list(context).firstOrNull { it.id == novelId }?.page ?: 1
                }
                val pagerState = rememberPagerState(
                    initialPage = (savedPage - 1).coerceIn(0, d.effCount - 1)
                ) { d.effCount }

                // 阅读进度自动保存（阅读历史 / 阅读报告）
                LaunchedEffect(novelId, d.effCount) {
                    snapshotFlow { pagerState.currentPage }.collectLatest { p ->
                        delay(400)
                        ReadingLog.record(context, novelId, novelId, p + 1, d.effCount)
                    }
                }

                // 横向翻页 + 书页翻动动画（仿轻小说文库）
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // 在绘制阶段读取 fraction：滑动全程零重组
                                val off = if (page == pagerState.currentPage) pagerState.currentPageOffsetFraction else 0f
                                rotationY = -off * 28f
                                cameraDistance = 22f * density.density
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (off > 0f) 1f else 0f, 0.5f)
                                alpha = 1f - 0.35f * kotlin.math.abs(off)
                            }
                            .pointerInput(d.count) {
                                detectTapGestures { pos ->
                                    val w = size.width
                                    val target = when {
                                        pos.x < w / 3f -> pagerState.currentPage - 1
                                        pos.x > w * 2f / 3f -> pagerState.currentPage + 1
                                        else -> -1
                                    }
                                    if (target in 0 until d.effCount) {
                                        scope.launch { pagerState.animateScrollToPage(target) }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        PdfPageItem(doc = d, page = page, renderWpx = renderW)
                    }
                }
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
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassCard(corner = 15.dp, innerPadding = 9.dp, baseAlpha = 0.15f, onClick = onBack) {
                        Text("‹", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    GlassCard(Modifier.weight(1f), corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f) {
                        Text(
                            novelId, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f) {
                        Text(
                            "${(pagerState.currentPage + 1).coerceAtMost(d.effCount)}/${d.effCount}",
                            color = TextSecondary, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }
}

// ================= 章节列表 =================

@Composable
fun ChapterListScreen(
    bookId: String,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onOpenNotes: () -> Unit = {}
) {
    val context = LocalContext.current
    val book = Textbooks.book(bookId)
    if (book == null) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(20.dp))
            TopBar("课本", onBack)
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar(book.title, onBack)
        Spacer(Modifier.height(6.dp))
        Text(book.subtitle, color = TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))

        GlassCard(Modifier.fillMaxWidth(), corner = 16.dp, innerPadding = 0.dp, onClick = onOpenNotes) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TabIcon("doc", active = true, size = 18.dp, tint = AccentGreen)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("抄写笔记", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "共 ${BookNotes.of(bookId).sumOf { it.lines.size }} 条 · 可一键复制",
                        color = TextSecondary, fontSize = 11.sp
                    )
                }
                TabIcon("chevronRight", active = true, size = 15.dp, tint = TextSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            items(book.chapters.size) { i ->
                val c = book.chapters[i]
                val page = BookProgress.page(context, c.id)
                ChapterRow(
                    index = i + 1,
                    chapter = c,
                    readPage = page,
                    tint = book.tint,
                    onClick = { onOpenChapter(c.id) }
                )
            }
        }
    }
}

@Composable
private fun ChapterRow(
    index: Int,
    chapter: BookChapter,
    readPage: Int,
    tint: Color,
    onClick: () -> Unit
) {
    GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, innerPadding = 0.dp, onClick = onClick) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = if (readPage > 0) 0.28f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$index", color = if (readPage > 0) TextPrimary else TextSecondary,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(chapter.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (readPage > 0) "读到第 ${readPage + 1} 页 · 共 ${chapter.pages} 页"
                    else "共 ${chapter.pages} 页 · 未开始",
                    color = TextSecondary, fontSize = 11.sp
                )
            }
            TabIcon("chevronRight", active = true, size = 15.dp, tint = TextSecondary)
        }
    }
}

// ================= PDF 阅读器 =================

private class PdfDoc(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val ratio: Float,
    val count: Int
) {
    private val mutex = Mutex()

    // 横版扫描（跨页拼版）自动拆成左右两半，变成两页竖版页
    val landscape = ratio < 0.95f
    val effCount = if (landscape) count * 2 else count

    suspend fun renderAt(page: Int, targetW: Int): Bitmap? = mutex.withLock {
        if (page !in 0 until effCount || targetW <= 0) return@withLock null
        withContext(Dispatchers.IO) {
            runCatching {
                val fullIdx = if (landscape) page / 2 else page
                val halfIdx = if (landscape) page % 2 else 0
                val p = renderer.openPage(fullIdx)
                try {
                    val scale = targetW.toFloat() / p.width
                    val h = (p.height * scale).toInt().coerceAtLeast(1)
                    val argb = Bitmap.createBitmap(targetW, h, Bitmap.Config.ARGB_8888)
                    argb.eraseColor(android.graphics.Color.WHITE)
                    p.render(
                        argb, null,
                        android.graphics.Matrix().apply { setScale(scale, scale) },
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )
                    val out = if (landscape) {
                        val hw = targetW / 2
                        val x = if (halfIdx == 0) 0 else targetW - hw
                        val half = Bitmap.createBitmap(argb, x, 0, hw, h)
                        val c = half.copy(Bitmap.Config.RGB_565, false)
                        half.recycle(); argb.recycle(); c
                    } else {
                        val c = argb.copy(Bitmap.Config.RGB_565, false)
                        argb.recycle(); c
                    }
                    out
                } finally {
                    p.close()
                }
            }.getOrNull()
        }
    }

    fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
fun BookReaderScreen(
    bookId: String,
    chapterId: String,
    onBack: () -> Unit,
    onOpenNotes: () -> Unit = {}
) {
    val context = LocalContext.current
    val book = Textbooks.book(bookId)
    val chapter = Textbooks.chapter(bookId, chapterId)

    if (book == null || chapter == null) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(20.dp))
            TopBar("课本", onBack)
        }
        return
    }

    var error by remember { mutableStateOf("") }
    val doc by produceState<PdfDoc?>(initialValue = null, chapter.asset) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = try {
                    context.assets.openFd(chapter.asset).parcelFileDescriptor
                } catch (e: Exception) {
                    val cache = java.io.File(context.cacheDir, chapter.asset.replace('/', '_'))
                    if (!cache.exists() || cache.length() == 0L) {
                        context.assets.open(chapter.asset).use { ins ->
                            cache.outputStream().use { ins.copyTo(it) }
                        }
                    }
                    ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY)
                }
                val renderer = PdfRenderer(pfd)
                val first = renderer.openPage(0)
                val r = first.height.toFloat() / first.width
                first.close()
                PdfDoc(pfd, renderer, r, renderer.pageCount)
            }.onFailure { e -> error = e.message ?: "课本文件打不开" }
                .getOrNull()
        }
    }

    val density = LocalDensity.current
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val pageWidth: Dp = screenW - 24.dp
    val pageWpx = with(density) { pageWidth.roundToPx() }

    val saved = remember(chapter.id) { BookProgress.page(context, chapter.id) }
    val renderW = with(density) { screenW.roundToPx() }
    val scope = rememberCoroutineScope()

    val isDark = Pal.dark
    val bg = if (isDark) Color(0xFF0B0D12) else Color(0xFFF1F2F6)

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
    ) {
        if (error.isNotBlank()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("课本打不开", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(error, color = TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        } else if (doc == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在准备课本…（首次需要几秒）", color = TextSecondary, fontSize = 13.sp)
            }
        } else {
            val d = doc!!
            val pagerState = rememberPagerState(
                initialPage = saved.coerceIn(0, (d.effCount - 1).coerceAtLeast(0))
            ) { d.effCount }

            // 阅读进度自动保存（课本章节进度 + 阅读报告）
            LaunchedEffect(chapter.id, d.effCount) {
                snapshotFlow { pagerState.currentPage }.collectLatest { p ->
                    delay(400)
                    BookProgress.save(context, chapter.id, p.coerceIn(0, d.effCount - 1))
                    ReadingLog.record(
                        context, chapter.id,
                        "${book.title}·${chapter.title}", p + 1, d.effCount
                    )
                }
            }

            // 横向翻页 + 书页翻动动画（仿轻小说文库）
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val off = if (page == pagerState.currentPage) pagerState.currentPageOffsetFraction else 0f
                            rotationY = -off * 28f
                            cameraDistance = 22f * density.density
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (off > 0f) 1f else 0f, 0.5f)
                            alpha = 1f - 0.35f * kotlin.math.abs(off)
                        }
                        .pointerInput(d.count) {
                            detectTapGestures { pos ->
                                val w = size.width
                                val target = when {
                                    pos.x < w / 3f -> pagerState.currentPage - 1
                                    pos.x > w * 2f / 3f -> pagerState.currentPage + 1
                                    else -> -1
                                }
                                if (target in 0 until d.effCount) {
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    PdfPageItem(doc = d, page = page, renderWpx = renderW)
                }
            }

                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    bg,
                                    bg.copy(alpha = 0.95f),
                                    bg.copy(alpha = 0.55f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassCard(corner = 15.dp, innerPadding = 9.dp, baseAlpha = 0.15f, onClick = onBack) {
                        Text("‹", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    GlassCard(Modifier.weight(1f), corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f) {
                        Text(
                            "${book.title} · ${chapter.title}",
                            color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f, onClick = onOpenNotes) {
                        Text(
                            "笔记",
                            color = TextPrimary, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    val cur = (pagerState.currentPage + 1).coerceAtMost(d.effCount)
                    GlassCard(corner = 15.dp, innerPadding = 0.dp, baseAlpha = 0.15f) {
                        Text(
                            "$cur/${d.effCount}",
                            color = TextSecondary, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }
        }
    }
}

@Composable
private fun PdfPageItem(doc: PdfDoc, page: Int, renderWpx: Int) {
    var failed by remember(page, doc) { mutableStateOf(false) }
    val bmp by produceState<Bitmap?>(initialValue = null, page, doc) {
        val b = doc.renderAt(page, renderWpx)
        failed = b == null
        value = b
    }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(if (Pal.dark) Color(0xFF161A22) else Color(0xFFE9EBF0)),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } else {
            Text(
                if (failed) "第 ${page + 1} 页渲染失败" else "第 ${page + 1} 页…",
                color = Color(0xFF9AA3B2), fontSize = 12.sp
            )
        }
    }
}
