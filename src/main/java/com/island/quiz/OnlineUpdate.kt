package com.island.quiz

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 在线更新客户端（自有服务器 api.zhaohuai.top）。
 *
 * 流程：设置 → 更多 → 在线更新 → 拉取 /apk/manifest.json →
 *       比对 versionCode → 下载 APK → sha256 校验 → 唤起系统安装确认。
 *
 * 服务器空间策略：apks/ 只保留最新全量包 + manifest，发布新版时旧包被清掉，
 * 占用恒定（约 27MB）不随版本增长。
 */
object OnlineUpdate {

    // 双端点：主用自有服务器；手机流量网络到服务器路由不稳时自动切 EdgeOne 镜像（与主站同链路）
    internal val MANIFEST_URLS = Config.UPDATE_MANIFEST_URLS

    class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val base: String,          // 所用端点的 apk 目录（含尾斜杠）
        val file: String,          // 全量包文件名（分片不可用时兜底）
        val parts: List<String>,   // 分片文件名列表（空 = 用全量包直下）
        val size: Long,
        val sha256: String,
        val notes: String
    )

    /** 拉取远端版本清单；有新版返回 UpdateInfo，已是最新返回 null，异常抛中文错误 */
    suspend fun check(currentVersionCode: Int): UpdateInfo? = withContext(Dispatchers.IO) {
        var lastErr: Exception? = null
        for (url in MANIFEST_URLS) {
            try {
                val (code, text) = httpGet(url + "?t=" + System.currentTimeMillis())   // 绕过 CDN 缓存
                if (code != 200) { lastErr = ApiException("服务器无响应（$code），稍后再试"); continue }
                return@withContext parseManifest(text, currentVersionCode, url)
            } catch (e: Exception) { lastErr = e }   // 任何失败（含网络不通）→ 试下一个端点
        }
        throw ApiException(if (lastErr?.message == null) "网络不通，请稍后再试" else "网络不通（${lastErr?.message}），请稍后再试")
    }

    /** 解析版本清单 JSON（纯逻辑，供单元测试）；有新版返回 UpdateInfo，已是最新返回 null */
    internal fun parseManifest(text: String, currentVersionCode: Int, manifestUrl: String): UpdateInfo? {
        val latest = JSONObject(text).optJSONObject("latest") ?: throw ApiException("版本清单格式异常")
        val vc = latest.optInt("versionCode", 0)
        if (vc <= currentVersionCode) return null
        val base = manifestUrl.removeSuffix("manifest.json")
        val parts = latest.optJSONArray("parts")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        return UpdateInfo(
            versionCode = vc,
            versionName = latest.optString("versionName"),
            base = base,
            size = latest.optLong("size", 0L),
            file = latest.optString("file"),
            parts = parts,
            sha256 = latest.optString("sha256"),
            notes = latest.optString("notes")
        )
    }

    /** 下载进度：已下载字节 / 总字节 / 实时速度(B/s) */
    class Progress(val bytesRead: Long, val totalBytes: Long, val speedBps: Long) {
        val fraction: Float get() = if (totalBytes <= 0) 0f else bytesRead.toFloat() / totalBytes
    }

    /** 下载 APK 到 cache：字节级进度 + 实时速度（支持分片，单片失败自动换镜像端点），完成后校验 sha256 */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Progress) -> Unit): File =
        withContext(Dispatchers.IO) {
            val out = File(context.cacheDir, "update_${info.versionName}.apk")
            val total = if (info.size > 0) info.size else -1L
            val startNs = System.nanoTime()
            var readAll = 0L
            var lastTickNs = startNs
            var lastTickBytes = 0L
            var speedBps = 0L
            fun tick(force: Boolean = false) {
                val now = System.nanoTime()
                val dt = now - lastTickNs
                if (force || dt >= 200_000_000L) {   // 至少 200ms 刷新一次速度
                    val db = readAll - lastTickBytes
                    val inst = if (dt > 0) db * 1_000_000_000L / dt else 0L
                    speedBps = if (speedBps == 0L) inst else (speedBps * 6 + inst * 4) / 10   // 平滑
                    lastTickNs = now; lastTickBytes = readAll
                    onProgress(Progress(readAll, total, speedBps))
                }
            }
            out.outputStream().use { output ->
                val sources = if (info.parts.isNotEmpty()) info.parts else listOf(info.file)
                for (part in sources) {
                    val data = fetchWithFallback(info.base, part) { chunk ->
                        output.write(chunk)
                        readAll += chunk.size
                        tick()
                    }
                }
            }
            tick(force = true)
            val actual = sha256(out)
            if (info.sha256.isNotBlank() && !actual.equals(info.sha256, ignoreCase = true))
                throw ApiException("包校验不一致，已取消安装（可能下载不完整）")
            out
        }

    private suspend fun fetchWithFallback(primaryBase: String, path: String, onChunk: (ByteArray) -> Unit): ByteArray =
        withContext(Dispatchers.IO) {
            val bases = MANIFEST_URLS.map { apkBase(it) }
            val ordered = listOf(primaryBase) + bases.filter { it != primaryBase }
            var lastErr: Exception? = null
            for (base in ordered) {
                try {
                    val conn = URL(base + path).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15000
                    conn.readTimeout = 60000
                    if (conn.responseCode != 200) throw ApiException("下载失败（${conn.responseCode}）")
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            onChunk(buf.copyOf(n))
                        }
                    }
                    conn.disconnect()
                    return@withContext ByteArray(0)
                } catch (e: Exception) { lastErr = e }
            }
            throw ApiException("下载失败（${lastErr?.message ?: "网络不通"}）")
        }

    /** 单文件拉取：先走当前端点，IOException 时自动切到另一条链路重试 */
    private suspend fun fetchWithFallback(primaryBase: String, path: String): ByteArray = withContext(Dispatchers.IO) {
        val bases = MANIFEST_URLS.map { apkBase(it) }
        val ordered = listOf(primaryBase) + bases.filter { it != primaryBase }
        var lastErr: Exception? = null
        for (base in ordered) {
            try { return@withContext httpGetBytes(base + path) }
            catch (e: Exception) { lastErr = e }
        }
        throw ApiException("下载失败（${lastErr?.message ?: "网络不通"}）")
    }

    private suspend fun httpGetBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        if (conn.responseCode != 200) throw ApiException("下载失败（${conn.responseCode}）")
        val data = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        data
    }

    /** 是否已授予「安装未知应用」权限（新设备首次更新需开启一次） */
    fun canInstall(context: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 26) context.packageManager.canRequestPackageInstalls() else true

    /** 跳到系统的「允许安装未知应用」开关页（应用详情） */
    fun openInstallPermission(context: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:${context.packageName}")
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 唤起系统安装确认（一次性弹窗，装完即新版） */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 清单地址 → APK 目录（含尾斜杠） */
    internal fun apkBase(manifestUrl: String): String = manifestUrl.removeSuffix("manifest.json")

    private fun httpGet(url: String): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        val code = conn.responseCode
        conn.disconnect()
        return code to text
    }

    class ApiException(message: String) : Exception(message)
}
