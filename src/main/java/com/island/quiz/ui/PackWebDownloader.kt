package com.island.quiz.ui

import com.island.quiz.BankPack

import android.annotation.SuppressLint
import android.util.Base64
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebChromeClient
import android.webkit.ConsoleMessage
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * 内置 WebView 题库下载器：页面用 Chromium 网络栈（与浏览器同款，运营商干扰下实证可用）
 * 从 CDN 拉题库包，分块经 JS 桥交回 App 落盘，done() 后自动解压导入。
 */
object PackWebBridge {
    var sink: File? = null
    var onDone: ((File) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    // APK 更新通道（在线更新走 WebView：dl.html 分片拼回后经桥交回 App 直接弹安装）
    var apkSink: File? = null
    var onApkDone: ((File) -> Unit)? = null

    @android.webkit.JavascriptInterface
    fun apkChunk(b64: String) {
        apkSink?.appendBytes(Base64.decode(b64, Base64.NO_WRAP))
    }

    @android.webkit.JavascriptInterface
    fun apkDone() {
        val f = apkSink ?: return
        onApkDone?.invoke(f)
    }

    // 配图资源包通道：img-dl.html 逐卷送来，卷完即校验 sha256 并解压到 qbank-img
    var imgZipDir: File? = null
    var imgOutDir: File? = null
    private var imgSink: File? = null
    private var imgSha: String = ""
    private var imgName: String = ""
    var onImgAllDone: (() -> Unit)? = null
    var phaseText by androidx.compose.runtime.mutableStateOf("")

    /**
     * H1：题库包版本变化时清空配图缓存（qbank-img 残留旧版 imgv3 坏文件 → "配图数据损坏"）。
     * 在题库导入成功后、进入 img 阶段前调用；用 prefs 记录"已清理过的 pack version"。
     */
    fun clearImgCachesIfPackVersionChanged(ctx: android.content.Context) {
        val v = com.island.quiz.BankPack.localVersion(ctx)
        val prefs = ctx.getSharedPreferences("img_cache", android.content.Context.MODE_PRIVATE)
        if (prefs.getInt("clearedPackVersion", -1) == v) return
        val zipDir = imgZipDir ?: File(ctx.cacheDir, "imgshards")
        val outDir = imgOutDir ?: File(ctx.filesDir, "qbank-img")
        val staleSink = File(zipDir, "imgshards")
        listOf(zipDir, staleSink, outDir).forEach { d ->
            d.listFiles()?.forEach { it.deleteRecursively() }
        }
        zipDir.mkdirs()
        imgSink = null; imgName = ""; imgSha = ""
        prefs.edit().putInt("clearedPackVersion", v).apply()
        android.util.Log.i("ImgShard", "题库包版本变更(v$v)，已清空配图缓存 imgshards+qbank-img")
    }

    @android.webkit.JavascriptInterface
    @Synchronized
    fun imgShard(name: String, sha: String) {
        imgName = name; imgSha = sha
        val d = File(imgZipDir ?: return, "imgshards").apply { mkdirs() }
        imgSink = File(d, name)
    }

    /** 断点续传：返回该卷已落盘字节数（0=从头开始） */
    @android.webkit.JavascriptInterface
    @Synchronized
    fun imgResume(name: String): Int {
        val d = File(imgZipDir ?: return 0, "imgshards")
        return File(d, name).takeIf { it.exists() }?.length()?.toInt() ?: 0
    }

    @android.webkit.JavascriptInterface
    @Synchronized
    fun imgChunk(b64: String) {
        imgSink?.appendBytes(Base64.decode(b64, Base64.NO_WRAP))
    }

    @android.webkit.JavascriptInterface
    @Synchronized
    fun imgDone(name: String) {
        // 卷名配对校验：imgSink/imgChunk 跨线程共享，防止 A 卷分片被记到 B 卷头上
        if (name != imgName || imgSink == null) {
            android.util.Log.w("ImgShard", "imgDone 卷名错位：$name ≠ $imgName，忽略")
            return
        }
        val f = imgSink ?: return
        try {
            if (imgSha.isNotBlank()) {
                val actual = com.island.quiz.ImgShards.sha256(f)
                if (!actual.equals(imgSha, ignoreCase = true))
                    throw IllegalStateException("第 $name 校验不一致，将自动重下")
            }
            val n = com.island.quiz.ImgShards.extract(f, imgOutDir ?: return)
            f.delete()
            android.util.Log.i("ImgShard", "$name 解压 $name 完成 $n 文件")
        } catch (e: Exception) {
            f.delete()
            val msg = e.message ?: "配图卷处理失败"
            if (msg.contains("校验不一致")) {
                // 校验失败 JS 侧会自动重发该卷：只改进度提示，不触发 onError（否则弹窗被关、自动重下中断）
                phaseText = "⚠️ $msg…"
            } else {
                onError?.invoke("$msg（$name）")
            }
        }
    }

    @android.webkit.JavascriptInterface
    fun imgAllDone() { onImgAllDone?.invoke() }

    @android.webkit.JavascriptInterface
    fun chunk(b64: String) {
        val f = sink ?: return
        f.appendBytes(Base64.decode(b64, Base64.NO_WRAP))
    }

    @android.webkit.JavascriptInterface
    fun done() {
        val f = sink ?: return
        val cb = onDone ?: return
        cb(f)
    }

    @android.webkit.JavascriptInterface
    fun fail(msg: String) {
        onError?.invoke(msg)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PackWebDownloader(
    url: String,
    onImported: (String) -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
    apkMode: Boolean = false,
    imgMode: Boolean = false,
    appCtx: android.content.Context
) {
    // 临时目录 remember 一次：此前每次重组都 createTempDirectory，泄漏一堆空目录
    val cache = remember(apkMode) {
        if (apkMode)
            File(File(appCtx.cacheDir, "updates").apply { mkdirs() }, "QuizIsland-update.apk")
        else File(java.nio.file.Files.createTempDirectory("packdl").toFile(), "pack.json.gz")
    }
    DisposableEffect(cache) {
        onDispose {
            if (!apkMode) {
                cache.delete()
                cache.parentFile?.takeIf { it.name.startsWith("packdl") }?.delete()
            }
        }
    }
    // 配图通道无条件初始化（合并下载也走 img 阶段；此前只在 imgMode 才初始化，
    // 导致 pack-dl 合并流程里 imgZipDir=null、写盘/解压全部静默空转）
    PackWebBridge.imgZipDir = File(appCtx.cacheDir, "imgshards")
    PackWebBridge.imgZipDir?.mkdirs()
    PackWebBridge.imgOutDir = File(appCtx.filesDir, "qbank-img")
    PackWebBridge.onImgAllDone = {
        val n = PackWebBridge.imgOutDir?.listFiles { f -> f.name.endsWith(".qimg") || f.name.endsWith(".qsvg") }?.size ?: 0
        onImported("✅ 题库+配图已全部落盘（本地配图 $n 张），离线可用")
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        var loadErrMsg by remember { mutableStateOf<String?>(null) }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PackWebBridge.sink = cache
                PackWebBridge.phaseText = ""
                PackWebBridge.onApkDone = { f ->
                    runCatching { com.island.quiz.OnlineUpdate.install(appCtx, f) }
                        .onFailure { onError("无法启动安装：${it.message}") }
                }
                PackWebBridge.onDone = { f ->
                    try {
                        val text = GZIPInputStream(f.inputStream()).use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                        val r = BankPack.importJson(ctx, text) {}
                        f.delete()
                        // H1：题库包版本变更时清掉旧版配图缓存，避免残留坏文件报"配图数据损坏"
                        PackWebBridge.clearImgCachesIfPackVersionChanged(ctx)
                        // 题库导入完不关弹窗：等配图 8 卷下完（imgAllDone）再收尾
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            loadErrMsg = null
                            com.island.quiz.ui.PackWebBridge.phaseText = "✅ 题库已导入（新增 ${r.added} 套）· 正在下载配图…"
                        }
                    } catch (e: Exception) {
                        onError("解析失败：${e.message}")
                    }
                }
                PackWebBridge.onError = { msg -> onError(msg) }
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    addJavascriptInterface(PackWebBridge, "AndroidBridge")
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                            if (req.isForMainFrame) loadErrMsg = "加载失败：${err.errorCode} ${err.description}\nURL: ${req.url}"
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                            loadErrMsg = loadErrMsg ?: "JS: ${m.message()} (${m.sourceId()?.substringAfterLast('/') ?: "?"}:${m.lineNumber()})"
                            return true
                        }
                    }
                    loadUrl(url)
                }
            }
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (PackWebBridge.phaseText.isNotBlank()) Text(
                PackWebBridge.phaseText,
                color = androidx.compose.ui.graphics.Color(0xFF34D399), fontSize = 14.sp)
            Text("若长时间无响应，可关闭后改用「导入题库包文件」", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f))
            loadErrMsg?.let { Text(it, color = androidx.compose.ui.graphics.Color.Red.copy(alpha = 0.9f)) }
            Spacer(Modifier.height(8.dp))
        }
        CircularProgressIndicator(Modifier.size(0.dp))
    }
}
