package com.island.quiz.ui

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * 图片下载器：走 WebView（Chromium TLS 指纹）。
 * 运营商按 TLS 指纹掐 App 原生栈（OkHttp/Coil），只有 Chromium 能穿过——
 * 与 dl.html / pack-dl.html 同一条被实测验证的通道。
 *
 * 原理：WebView 用 https://zhaohuai.top 作为 baseURL 加载一个空 HTML（同源），
 * 页面内 JS fetch() 拉图 → base64 → AndroidBridge 回传 Kotlin → 落盘缓存。
 */
object WebImageFetcher {
    @Volatile private var wv: WebView? = null
    @Volatile private var pageReady = false
    // 同一 URL 的等待者列表（一对多）：首发起者建列表并触发下载，后来者只排队，
    // 修复并发同图互相覆盖回调导致 15s 超时假失败的问题
    private val pending = ConcurrentHashMap<String, MutableList<(ByteArray?) -> Unit>>()

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        wv?.let { return it }
        synchronized(this) {
            wv?.let { return it }
            val ctx = com.island.quiz.QuizApp.instance
            val v = WebView(ctx)
            v.settings.javaScriptEnabled = true
            v.settings.domStorageEnabled = false
            v.settings.blockNetworkImage = false
            v.addJavascriptInterface(Bridge(), "ImgBridge")
            v.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = false
                override fun onPageFinished(view: WebView, url: String) { pageReady = true }
            }
            // 同源空页：baseURL 用主站域名，fetch 才不会被 CORS 拦
            v.loadDataWithBaseURL("https://zhaohuai.top/", "<html><body></body></html>", "text/html", "utf-8", null)
            wv = v
            return v
        }
    }

    private class Bridge {
        @JavascriptInterface
        fun on(url: String, b64: String, err: String) {
            val waiters = synchronized(this@WebImageFetcher) { pending.remove(url) } ?: return
            val result: ByteArray? = if (!err.isNullOrBlank()) {
                lastError = "$url → $err"; null
            } else if (b64.isNullOrBlank()) {
                lastError = "$url → 空响应"; null
            } else runCatching {
                android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            }.onFailure { lastError = "$url → base64解码失败:${it.message}" }.getOrNull()
            waiters.forEach { it(result) }
        }
        @JavascriptInterface fun onSimple(url: String, b64: String) = on(url, b64, "")
    }
    @Volatile var lastError: String = "无记录"

    /** 挂起式取图：成功回字节，失败回 null。同一 URL 并发请求只发一次（一对多等待）。 */
    suspend fun fetch(url0: String): ByteArray? {
        // 直连 api 域名会被运营商掐：单图也统一走 EdgeOne 代理线
        val url = if (url0.contains("api.zhaohuai.top/qimg/"))
            url0.replace("api.zhaohuai.top/qimg/", "zhaohuai.top/api/authproxy/qimg/") else url0
        // WebView 同源空页还没加载完就发 fetch 会失败：最多等 3 秒
        var waited = 0
        while (!pageReady && waited < 3_000) {
            kotlinx.coroutines.delay(100); waited += 100
        }
        // 已有在途请求：排队跟随，不动发起者的下载流程
        synchronized(this) { pending[url] }?.let { waiters ->
            return suspendCancellableCoroutine { cont -> waiters.add { b -> if (cont.isActive) cont.resume(b) } }
        }
        return kotlinx.coroutines.withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine { cont ->
                val first: Boolean = synchronized(this) {
                    val list = pending.getOrPut(url) { mutableListOf() }
                    val isFirst = list.isEmpty()
                    list.add { b -> if (cont.isActive) cont.resume(b) }
                    isFirst
                }
                if (!first) return@suspendCancellableCoroutine // 极端竞态下成了跟随者，等首发起者的结果
                val view = ensureWebView()
                view.post {
                    val js = "(async()=>{try{const r=await fetch('$url',{cache:'no-store'});" +
                            "if(!r.ok)throw 'HTTP '+r.status;const buf=await r.arrayBuffer();const u=new Uint8Array(buf);" +
                            "let s='';for(let i=0;i<u.length;i+=0x8000){s+=String.fromCharCode.apply(null,u.subarray(i,i+0x8000));}" +
                            "ImgBridge.on('$url',btoa(s),'');}catch(e){ImgBridge.on('$url','',''+e)}})()"
                    runCatching { view.evaluateJavascript(js, null) }
                        .onFailure { lastError = "$url → JS执行失败:${it.message}"; fail(url) }
                }
            }
        } ?: run {
            lastError = "$url → 15秒超时"
            fail(url)
            null
        }
    }

    /** 关闭该 URL 的等待列表，把 null 广播给所有等待者（发起者已超时/取消时也借此唤醒跟随者） */
    private fun fail(url: String) {
        val waiters = synchronized(this) { pending.remove(url) } ?: return
        waiters.forEach { it(null) }
    }
}
