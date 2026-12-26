package com.island.quiz

import android.content.Context
import com.island.quiz.data.Jsons
import com.island.quiz.data.PaperDto
import com.island.quiz.data.Store
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 云端题库包：几百套卷子不随 APK 发布，统一放在一个 pack.json 里。
 * 结构：
 * {
 *   "version": 1,
 *   "count": 300,
 *   "papers": [ PaperDto, ... ]
 * }
 *
 * 下载后每份题库落到 filesDir/cloud_papers/{id}.json（见 Store），
 * 之后即使断网、重启也能直接用，不会退回 SharedPreferences 的大字符串。
 */
object BankPack {

    private const val PREFS = "quiz_settings"
    private const val KEY_URL = "bankpack_url"
    private const val KEY_VER = "bankpack_version"

    /** 云端题库包默认地址（静态文件） */
    const val DEFAULT_URL = Config.BANK_PACK_URL

    data class Result(val total: Int, val added: Int, val skipped: Int, val version: Int, val updated: Int = 0)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 题库包地址（设置里改过就用设置值，否则用默认云端地址） */
    fun url(ctx: Context): String =
        prefs(ctx).getString(KEY_URL, "")?.takeIf { it.isNotBlank() } ?: DEFAULT_URL

    fun setUrl(ctx: Context, u: String) {
        prefs(ctx).edit().putString(KEY_URL, u.trim()).apply()
    }

    fun localVersion(ctx: Context): Int = prefs(ctx).getInt(KEY_VER, 0)

    /** 重置题库包版本记录（删除题库后调用，下次下载按全新导入走） */
    fun resetVersion(ctx: Context) {
        prefs(ctx).edit().remove(KEY_VER).apply()
    }

    /** 按已配置的地址下载并落盘 */
    fun sync(
        ctx: Context,
        force: Boolean = false,
        onStep: (String) -> Unit = {},
        onRead: (read: Long, total: Long) -> Unit = { _, _ -> }
    ): Result {
        // 首选：系统下载器（DownloadManager）——与浏览器下载同一套网络栈，自带断点续传，
        // 实证在运营商强干扰网络下也能完整下载
        try {
            onStep("正在下载云端题库包…")
            val text = syncViaDownloadManager(ctx, onRead)
            onStep("正在导入题库包…")
            return importJson(ctx, text, force, onStep)
        } catch (e: Exception) {
            onStep("系统下载器通道失败，改走备用线路…")
        }
        // 次选：分片下载（CDN/服务器双份、每片断点续传）
        try {
            val gz = downloadParts(ctx, onStep, onRead)
            val text = java.util.zip.GZIPInputStream(gz.inputStream()).use {
                it.readBytes().toString(StandardCharsets.UTF_8)
            }
            onStep("正在导入题库包…")
            return importJson(ctx, text, force, onStep)
        } catch (e: Exception) {
            onStep("分片通道失败，改走整包线路…")
        }
        var lastErr: String? = null
        for (u in Config.BANK_PACK_URLS) {
            try {
                onStep("正在下载云端题库包…")
                val (code, text) = get(u, onRead)
                if (code !in 200..299) { lastErr = "HTTP $code @ ${u.takeLast(24)}"; continue }
                val t = text.trimStart()
                if (t.isEmpty() || (t[0] != '{' && t[0] != '[')) {
                    lastErr = "响应非题库数据（开头: ${text.take(80).replace("\n", " ")}…）"
                    continue
                }
                return importJson(ctx, text, force, onStep)
            } catch (e: Exception) {
                lastErr = e.message ?: e.toString()
            }
        }
        throw Exception("题库包下载失败（已尝试 ${Config.BANK_PACK_URLS.size} 条线路）：$lastErr")
    }

    /** 解析题库包文本并逐份写入本地（也兼容单个题库 JSON） */
    fun importJson(
        ctx: Context,
        text: String,
        force: Boolean = false,
        onStep: (String) -> Unit = {}
    ): Result {
        val root = Jsons.json.parseToJsonElement(text).jsonObject

        // 兼容：用户直接选中了一份普通题库文件
        if (root["papers"] == null && root["questions"] != null) {
            val one = Jsons.json.decodeFromString(PaperDto.serializer(), text)
            if (one.questions.isEmpty()) throw Exception("这份题库没有题目")
            Store.addPaper(one)
            return Result(1, 1, 0, localVersion(ctx))
        }

        val version = root["version"]?.jsonPrimitive?.intOrNull ?: 1
        val arr = root["papers"]?.jsonArray ?: throw Exception("题库包格式不正确：缺少 papers 字段")
        if (!force && version != 0 && version == localVersion(ctx)) {
            return Result(arr.size, 0, arr.size, version)
        }

        // 版本升级导入：包里没有的本地卷（被删科目/废题卷）一并清除
        if (!force && version != 0 && version > localVersion(ctx)) {
            val packIds = root["papers"]?.jsonArray
                ?.mapNotNull { el -> (el as? kotlinx.serialization.json.JsonObject)?.get("id")?.let { it as? kotlinx.serialization.json.JsonPrimitive }?.content }
                ?.toSet()
            if (packIds != null) {
                // H1：升级导入时清旧图缓存（后台同步/网页通道都汇经此处，双重调用幂等）
                runCatching { com.island.quiz.ui.PackWebBridge.clearImgCachesIfPackVersionChanged(ctx) }
                // M15：只清官方包来源（cloud_* 前缀）的下架卷，手工/插件导入的卷永不误删
                val stale = Store.papers.filter { it.source.startsWith("cloud_") && it.id !in packIds }.map { it.id }
                for (id in stale) {
                    onStep("正在移除已下架：$id")
                    Store.removePaper(id)
                }
            }
        }
        var added = 0
        var updated = 0
        var skipped = 0
        var i = 0
        for (el in arr) {
            i++
            val dto = runCatching {
                Jsons.json.decodeFromString(PaperDto.serializer(), el.toString())
            }.getOrNull()
            if (dto == null || dto.questions.isEmpty()) {
                skipped++
                continue
            }
            val local = Store.paperById(dto.id)
            if (local != null) {
                // 同 id 且内容指纹一致 → 真正的重复导入，跳过；内容变了 → 覆盖并计入 updated
                if (fingerprint(local) == fingerprint(dto)) {
                    skipped++
                    continue
                }
                onStep("正在更新 $i/${arr.size}：${dto.title}")
                Store.addPaper(dto)   // addPaper 内部按 id 替换旧版本
                updated++
                continue
            }
            onStep("正在写入 $i/${arr.size}：${dto.title}")
            Store.addPaper(dto)
            added++
        }
        // 即使这次只是覆盖更新（无新增），也把包版本写进去，下次同步按「已是最新」短路
        prefs(ctx).edit().putInt(KEY_VER, version).apply()
        return Result(arr.size, added, skipped, version, updated)
    }

    /** 题库内容指纹：uid+题干+答案 的 sha256，用于判断「同 id 但内容变了」 */
    internal fun fingerprint(p: PaperDto): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        for (q in p.questions) {
            val line = "${q.uid}|${q.num}|${q.stem}|${q.answer ?: ""}|${q.analysis ?: ""}|" +
                (q.options ?: emptyList()).joinToString("|") { "${it.k}:${it.t}" } + "|${q.part ?: ""}\n"
            md.update(line.toByteArray(StandardCharsets.UTF_8))
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 系统下载器下载题库包：轮询进度，完成读文件（gz 魔数自动解压） */
    private fun syncViaDownloadManager(
        ctx: android.content.Context,
        onRead: (read: Long, total: Long) -> Unit
    ): String {
        val dm = ctx.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val req = android.app.DownloadManager.Request(android.net.Uri.parse(Config.SITE_BASE + "/pack/pack.json.gz?t=" + System.currentTimeMillis()))
            .setTitle("钉考题库包")
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_HIDDEN)
            .setAllowedOverRoaming(true)
            .setAllowedOverMetered(true)
        val id = dm.enqueue(req)
        val q = android.app.DownloadManager.Query().setFilterById(id)
        var lastRead = 0L
        val deadline = System.currentTimeMillis() + 10 * 60 * 1000L   // M9：总超时 10 分钟，防 PAUSED 永久挂死唯一任务
        while (true) {
            if (System.currentTimeMillis() > deadline) {
                runCatching { dm.remove(id) }
                throw java.io.IOException("系统下载器超时（10 分钟未完成），改走备用线路")
            }
            Thread.sleep(700)
            dm.query(q)?.use { c ->
                if (c.moveToFirst()) {
                    when (c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS))) {
                        android.app.DownloadManager.STATUS_SUCCESSFUL -> {
                            val uri = android.net.Uri.parse(c.getString(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_LOCAL_URI)))
                            val f = if (uri.scheme == "file") java.io.File(uri.path!!) else null
                            if (f == null || !f.exists() || f.length() == 0L) throw java.io.IOException("下载文件落盘失败")
                            val bytes = f.readBytes()
                            val text = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                                java.util.zip.GZIPInputStream(bytes.inputStream()).use { it.readBytes().toString(StandardCharsets.UTF_8) }
                            } else String(bytes, StandardCharsets.UTF_8)
                            f.delete()
                            return text
                        }
                        android.app.DownloadManager.STATUS_FAILED -> throw java.io.IOException("系统下载器返回失败")
                        android.app.DownloadManager.STATUS_RUNNING, android.app.DownloadManager.STATUS_PAUSED, android.app.DownloadManager.STATUS_PENDING -> {
                            val soFar = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            val total = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                            if (soFar > lastRead) { lastRead = soFar; if (total > 0) onRead(soFar, total) }
                        }
                    }
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw java.io.IOException("下载超时")
    }

    /** 分片下载题库包到缓存文件：每片断点续传、多基址回退、sha256 校验 */
    private fun downloadParts(
        ctx: android.content.Context,
        onStep: (String) -> Unit,
        onRead: (read: Long, total: Long) -> Unit
    ): java.io.File {
        val cache = java.io.File(contextCacheDir(ctx), "pack_parts")
        cache.mkdirs()
        val out = java.io.File(cache, "pack.json.gz")
        val tmpParts = Config.PACK_PARTS.map { java.io.File(cache, it) }
        // M8：total 与各分片 sha256 从清单 pack.parts.json 读取，不再硬编码；
        // 清单拉不到时退回旧行为（无校验、进度总数用包实际大小探测）
        val manifest = runCatching { fetchPartsManifest() }.getOrNull()
        val partSha: Map<String, String> = manifest?.first ?: emptyMap()
        val total: Long = manifest?.second ?: 0L
        var done = tmpParts.filter { it.exists() }.sumOf { it.length() }
        for ((i, part) in Config.PACK_PARTS.withIndex()) {
            val dst = tmpParts[i]
            var attempt = 0
            val t0 = System.currentTimeMillis()
            while (true) {
                attempt++
                if (attempt > 12 || System.currentTimeMillis() - t0 > 150_000)
                    throw java.io.IOException("分片 $i 下载中断 $attempt 次（已拿 ${dst.length() / 1024}KB），稍后再试")
                var ok = false
                for (base in Config.PACK_PART_BASES) {
                    val conn = URL(base + part).openConnection() as HttpURLConnection
                    try {
                        conn.connectTimeout = 15_000
                        conn.readTimeout = 60_000
                        conn.setRequestProperty("User-Agent", "QuizIsland-Android")
                        if (dst.exists() && dst.length() > 0) conn.setRequestProperty("Range", "bytes=${dst.length()}-")
                        val code = conn.responseCode
                        if (code !in 200..299) continue
                        // M7 同款防护：带 Range 续传时服务端若忽略 Range 返回 200，
                        // 继续追加会拼出损坏的包——只有 206 才续写，200 一律从头重写
                        val input = conn.inputStream
                        java.io.RandomAccessFile(dst, "rw").use { raf ->
                            if (code == 206) raf.seek(raf.length()) else raf.setLength(0)
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                raf.write(buf, 0, n)
                                done += n
                                onRead(done, total)
                            }
                        }
                        // M8：清单里带了 sha256 → 下载完校验；不一致说明分片损坏，删掉重下
                        val want = partSha[part]
                        if (!want.isNullOrBlank() && dst.exists()) {
                            val actual = sha256File(dst)
                            if (!actual.equals(want, ignoreCase = true)) {
                                dst.delete()
                                throw java.io.IOException("分片 $i 校验不一致，已重置重下")
                            }
                        }
                        ok = true
                        break
                    } catch (e: Exception) {
                        if (attempt >= 12) throw e
                    } finally {
                        conn.disconnect()
                    }
                }
                if (!ok) { Thread.sleep(500L * attempt.coerceAtMost(4)); continue }
                break
            }
            onStep("题库包分片 ${i + 1}/${Config.PACK_PARTS.size} 完成")
        }
        // 拼接
        java.io.RandomAccessFile(out, "rw").use { merged ->
            merged.setLength(0)
            for (p in tmpParts) p.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; merged.write(buf, 0, n) }
            }
        }
        return out
    }

    private fun contextCacheDir(ctx: android.content.Context): java.io.File = ctx.cacheDir

    /**
     * 分片清单：pack.parts.json（与分片同目录）格式
     * {"total_bytes":123,"parts":[{"file":"pack.json.gz.part00","bytes":n,"sha256":"..."},...]}
     * 返回 (file→sha256, total_bytes)。清单可选：缺失时调用方退回无校验模式。
     */
    private fun fetchPartsManifest(): Pair<Map<String, String>, Long> {
        var lastErr: Exception? = null
        for (base in Config.PACK_PART_BASES) {
            val conn = URL(base + "pack.parts.json").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("User-Agent", "QuizIsland-Android")
                if (conn.responseCode != 200) continue
                val text = conn.inputStream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
                val root = Jsons.json.parseToJsonElement(text).jsonObject
                val totalB = root["total_bytes"]?.jsonPrimitive?.longOrNull ?: 0L
                val arr = root["parts"]?.jsonArray ?: continue
                val m: Map<String, String> = arr.mapNotNull { el ->
                    val o = el.jsonObject
                    val f = o["file"]?.jsonPrimitive?.contentOrNull
                    val sha = o["sha256"]?.jsonPrimitive?.contentOrNull
                    if (f == null || sha.isNullOrBlank()) null else f to sha
                }.toMap()
                return m to totalB
            } catch (e: Exception) {
                lastErr = e
            } finally {
                conn.disconnect()
            }
        }
        throw lastErr ?: java.io.IOException("分片清单不可用")
    }

    internal fun sha256File(f: java.io.File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 断点续传下载：运营商对直连大文件常在半路 TCP reset（实测 ~200KB 被掐），被掐后自动从断点重连接着传 */
    private fun get(urlStr: String, onRead: (read: Long, total: Long) -> Unit): Pair<Int, String> {
        val out = java.io.ByteArrayOutputStream(1 shl 20)
        var code = 0
        var attempt = 0
        val budgetMs = 120_000L
        val t0 = System.currentTimeMillis()
        while (true) {
            attempt++
            if (attempt > 10 || System.currentTimeMillis() - t0 > budgetMs) {
                throw java.io.IOException("下载中断 $attempt 次（已拿 ${out.size() / 1024}KB），网络对大文件传输不稳定，稍后再试或换网络")
            }
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.setRequestProperty("User-Agent", "QuizIsland-Android")
                if (out.size() > 0) conn.setRequestProperty("Range", "bytes=${out.size()}-")
                code = conn.responseCode
                // M7：带 Range 续传时服务端若忽略 Range 返回 200，已缓冲的前半段是重复内容，
                // 继续追加只会拼出损坏的包——只有 206 才在原缓冲上续写，200 一律 reset 重来
                if (out.size() > 0 && code != 206) {
                    out.reset()
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    ?: throw java.io.IOException("HTTP $code")
                val total = if (code == 206) (out.size() + conn.contentLengthLong).coerceAtLeast(0)
                            else conn.contentLengthLong.coerceAtLeast(0)
                val buf = ByteArray(64 * 1024)
                try {
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        onRead(out.size().toLong(), total)
                    }
                } finally {
                    stream.close()
                }
                // 读到流末尾：若 total 未知或已拿满，视为完成
                if (total <= 0 || out.size().toLong() >= total) break
                // 少于 total：继续续传下一轮
            } catch (e: Exception) {
                
                Thread.sleep(400L * attempt.coerceAtMost(5))
            } finally {
                conn.disconnect()
            }
        }
        val bytes = out.toByteArray()
        val text = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            java.util.zip.GZIPInputStream(bytes.inputStream()).use {
                it.readBytes().toString(StandardCharsets.UTF_8)
            }
        } else {
            String(bytes, StandardCharsets.UTF_8)
        }
        return code to text
    }
}
