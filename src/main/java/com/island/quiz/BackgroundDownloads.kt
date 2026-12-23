package com.island.quiz

// 三类下载统一改为「后台下载、不阻塞 UI」（WorkManager）：
//   ① OTA APK：进度通知栏 → 完成发「点此安装」通知（点通知唤起系统安装确认）
//   ② 云端题库包 pack.json.gz：后台下载导入 → 完成通知
//   ③ 题库配图分卷 img-00.zip…：题库包同步完成后自动排队，顺序下载 + sha256 校验 +
//      解压到 filesDir/qbank-img/<原文件名>；已存在且校验通过的分卷跳过（断点续传）
// 进度：StateFlow（Compose 可观察）+ SharedPreferences（进程被杀后进度条可恢复）。
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.quiz.ui.AccentBlue
import com.island.quiz.ui.AccentRed
import com.island.quiz.ui.TextSecondary

// ================= 进度总线（UI 读这里，非阻塞） =================

object DownloadBus {
    class State(
        val phase: String,        // running | done | error
        val done: Long,
        val total: Long,
        val message: String
    ) {
        val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    private const val PREFS = "download_state"

    val apk = MutableStateFlow<State?>(null)
    val bank = MutableStateFlow<State?>(null)
    val img = MutableStateFlow<State?>(null)

    fun apkSet(phase: String, done: Long = 0, total: Long = 0, message: String = "") {
        apk.value = State(phase, done, total, message)
    }

    fun bankSet(phase: String, done: Long = 0, total: Long = 0, message: String = "") {
        bank.value = State(phase, done, total, message)
    }

    /** 配图分卷进度：写 StateFlow（UI 实时）；SharedPreferences 节流（L15：≥1s 或阶段变化才落盘，避免每 64KB 一次 apply 的 IO 放大） */
    private var lastImgPersist = 0L
    private var lastImgPhase = ""
    fun imgSet(ctx: Context, phase: String, doneFiles: Long, totalFiles: Long, message: String = "") {
        img.value = State(phase, doneFiles, totalFiles, message)
        val now = android.os.SystemClock.elapsedRealtime()
        if (phase != lastImgPhase || now - lastImgPersist >= 1000L) {
            lastImgPersist = now
            lastImgPhase = phase
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("img_phase", phase)
                .putLong("img_done", doneFiles)
                .putLong("img_total", totalFiles)
                .putString("img_message", message)
                .apply()
        }
    }

    /** 进程重启后恢复配图进度条（done/error 状态不恢复成 running） */
    fun restore(ctx: Context) {
        if (img.value != null) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val phase = p.getString("img_phase", null) ?: return
        if (phase == "running") {
            img.value = State("running", p.getLong("img_done", 0), p.getLong("img_total", 0), "上次下载未完成，点同步续传")
        } else {
            img.value = State(phase, p.getLong("img_done", 0), p.getLong("img_total", 0), p.getString("img_message", "") ?: "")
        }
    }
}

// ================= 入口：UI 只调这三个 =================

object BackgroundDownloads {

    fun enqueueApk(context: Context, info: OnlineUpdate.UpdateInfo) {
        val req = OneTimeWorkRequestBuilder<ApkDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(
                workDataOf(
                    "versionCode" to info.versionCode,
                    "versionName" to info.versionName,
                    "base" to info.base,
                    "file" to info.file,
                    "parts" to info.parts.joinToString(","),
                    "size" to info.size,
                    "sha256" to info.sha256,
                    "notes" to info.notes
                )
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("apk_download", ExistingWorkPolicy.REPLACE, req)
    }

    fun enqueueBank(context: Context) {
        val req = OneTimeWorkRequestBuilder<BankPackWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("bankpack_sync", ExistingWorkPolicy.KEEP, req)   // KEEP：同步在跑时不重排、不取消，避免 Job was cancelled
    }
}

// ================= 进度/网速工具 =================

/** 滑动窗口网速：统计最近 3 秒收到的字节数（worker 单协程内使用，非线程安全） */
internal class SpeedMeter(private val windowMs: Long = 3000) {
    private val dq = ArrayDeque<Pair<Long, Long>>()   // (elapsedMs, bytesDelta)
    fun feed(delta: Long) {
        val t = android.os.SystemClock.elapsedRealtime()
        dq.addLast(t to delta)
        while (dq.isNotEmpty() && t - dq.first().first > windowMs) dq.removeFirst()
    }
    fun bps(): Long {
        if (dq.size < 2) return 0L
        val span = (dq.last().first - dq.first().first).coerceAtLeast(250)
        val bytes = dq.sumOf { it.second }
        return bytes * 1000 / span
    }
    companion object {
        fun fmt(bps: Long): String =
            if (bps < 1024) "" else if (bps < 1048576) "${bps / 1024} KB/s" else "%.1f MB/s".format(bps / 1048576f)
        /** 进度行：12% · 3.4/25.6 MB · 2.3 MB/s（缺哪段就不显示哪段） */
        fun line(pct: Int, done: Long, total: Long, bps: Long): String {
            val sb = StringBuilder()
            if (total > 0) sb.append("$pct% · %.1f/%.1f MB".format(done / 1048576f, total / 1048576f))
            else if (pct > 0) sb.append("$pct%")
            val s = fmt(bps)
            if (s.isNotEmpty()) { if (sb.isNotEmpty()) sb.append(" · "); sb.append(s) }
            return sb.toString()
        }
        fun mb(bytes: Long): String = "%.1f MB".format(bytes / 1048576f)
        fun elapsed(ms: Long): String {
            val s = ms / 1000
            return if (s < 60) "${s}秒" else "${s / 60}分${s % 60}秒"
        }
    }
}

// ================= 通知工具 =================

internal object DownloadNotifs {
    const val CHANNEL = "download"
    const val ID_APK = 2001
    const val ID_BANK = 2002
    const val ID_IMG = 2003

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "下载进度", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    fun canPost(ctx: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33)
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else true

    fun post(ctx: Context, id: Int, b: NotificationCompat.Builder): Boolean {
        if (!canPost(ctx)) return false
        return try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
            true
        } catch (e: SecurityException) { false }
    }

    fun base(ctx: Context, title: String): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOnlyAlertOnce(true)
            .setOngoing(true)

    fun cancel(ctx: Context, id: Int) {
        NotificationManagerCompat.from(ctx).cancel(id)
    }
}

// ================= ① OTA APK 后台下载 =================

class ApkDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val info = OnlineUpdate.UpdateInfo(
            versionCode = inputData.getInt("versionCode", 0),
            versionName = inputData.getString("versionName") ?: "",
            base = inputData.getString("base") ?: "",
            file = inputData.getString("file") ?: "",
            parts = inputData.getString("parts")?.split(",")?.filter { it.isNotBlank() } ?: emptyList(),
            size = inputData.getLong("size", 0L),
            sha256 = inputData.getString("sha256") ?: "",
            notes = inputData.getString("notes") ?: ""
        )
        val ctx = applicationContext
        DownloadBus.apkSet("running")
        DownloadNotifs.ensureChannel(ctx)
        val notif = DownloadNotifs.base(ctx, "正在下载新版本 v${info.versionName}")
        var lastPct = -5
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            val apk = OnlineUpdate.download(ctx, info) { pr ->
                DownloadBus.apkSet("running", pr.bytesRead, pr.totalBytes)
                val pct = (pr.fraction * 100).toInt()
                if (pct >= lastPct + 2) {   // 通知栏每 2% 刷一次
                    lastPct = pct
                    notif.setProgress(100, pct, false)
                        .setContentText(SpeedMeter.line(pct, pr.bytesRead, pr.totalBytes, pr.speedBps))
                    DownloadNotifs.post(ctx, DownloadNotifs.ID_APK, notif)
                }
            }
            DownloadBus.apkSet("done", 1, 1, "APK 已就绪")
            DownloadNotifs.cancel(ctx, DownloadNotifs.ID_APK)
            val elapsed = SpeedMeter.elapsed(android.os.SystemClock.elapsedRealtime() - started)
            // 完成通知：「点此安装」→ 广播唤起系统安装确认（总结型：大小 + 耗时）
            val tap = PendingIntent.getBroadcast(
                ctx, 0,
                Intent(ctx, InstallApkReceiver::class.java).putExtra("apk", apk.absolutePath),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val done = NotificationCompat.Builder(ctx, DownloadNotifs.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("新版本 v${info.versionName} 已就绪")
                .setContentText("${SpeedMeter.mb(apk.length())} · 用时 $elapsed · 点此安装")
                .setContentIntent(tap)
                .setAutoCancel(true)
            DownloadNotifs.post(ctx, DownloadNotifs.ID_APK, done)
            return Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || isStopped) {
                // 被顶掉/取消不算失败：不发失败通知，留给下一次 enqueue 接着跑
                DownloadNotifs.cancel(ctx, DownloadNotifs.ID_APK)
                return Result.retry()
            }
            DownloadBus.apkSet("error", 0, 0, e.message ?: "下载失败")
            DownloadNotifs.cancel(ctx, DownloadNotifs.ID_APK)
            val fail = NotificationCompat.Builder(ctx, DownloadNotifs.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("新版本下载失败")
                .setContentText("${e.message ?: "网络异常"} · 到「更多 → 在线更新」点下载重试")
                .setAutoCancel(true)
            DownloadNotifs.post(ctx, DownloadNotifs.ID_APK, fail)
            return Result.failure()
        }
    }
}

/** 点完成通知 → 唤起系统安装确认（未授权「未知来源」时先引导开启） */
class InstallApkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val path = intent.getStringExtra("apk") ?: return
        val apk = File(path)
        if (!apk.exists()) return
        if (OnlineUpdate.canInstall(context)) {
            OnlineUpdate.install(context, apk)
        } else {
            OnlineUpdate.openInstallPermission(context)
        }
    }
}

// ================= ② 云端题库包后台同步（完成后自动排队配图分卷） =================

class BankPackWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        DownloadBus.bankSet("running")
        DownloadNotifs.ensureChannel(ctx)
        val notif = DownloadNotifs.base(ctx, "正在同步云端题库")
        var lastPct = -5
        val meter = SpeedMeter()
        var prevRead = 0L
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            val r = withContext(Dispatchers.IO) {
                BankPack.sync(
                    ctx,
                    onStep = { step ->
                        DownloadBus.bankSet("running", 0, 0, step)
                        notif.setProgress(0, 0, true).setContentText(step)   // 写入阶段字节量未知 → 不定式进度
                        DownloadNotifs.post(ctx, DownloadNotifs.ID_BANK, notif)
                    },
                    onRead = { read, total ->
                        // 断点续传多轮重连：进度必须单调递增，基线不回退（1% 就是 1%）
                        if (read > prevRead) { meter.feed(read - prevRead); prevRead = read }
                        val pct = if (total > 0) ((read.toFloat() / total) * 100).toInt().coerceIn(0, 100) else 0
                        DownloadBus.bankSet("running", read, total)
                        if (pct >= lastPct + 2) {
                            lastPct = pct
                            notif.setProgress(100, pct, false)
                                .setContentText(SpeedMeter.line(pct, read, total, meter.bps()))
                            DownloadNotifs.post(ctx, DownloadNotifs.ID_BANK, notif)
                        }
                    }
                )
            }
            val elapsed = SpeedMeter.elapsed(android.os.SystemClock.elapsedRealtime() - started)
            val msg = when {
                r.added == 0 && r.updated == 0 -> "题库已是最新（${r.total} 套）"
                else -> "新增 ${r.added} 套 · 更新 ${r.updated} 套 · 用时 $elapsed"
            }
            DownloadBus.bankSet("done", 1, 1, msg)
            DownloadNotifs.cancel(ctx, DownloadNotifs.ID_BANK)
            val done = NotificationCompat.Builder(ctx, DownloadNotifs.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("云端题库同步完成")
                .setContentText(msg)
                .setAutoCancel(true)
            DownloadNotifs.post(ctx, DownloadNotifs.ID_BANK, done)
            // 题库包有内容变化时自动补拉配图分卷（WorkManager 串行队列，断点续传）
            if (r.added > 0 || r.updated > 0) enqueueImgShards(ctx)
            return Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || isStopped) {
                // KEEP 策略下正常不会被顶掉；真被系统取消时不发「失败」通知，下次点同步继续
                DownloadNotifs.cancel(ctx, DownloadNotifs.ID_BANK)
                return Result.retry()
            }
            DownloadBus.bankSet("error", 0, 0, e.message ?: "同步失败")
            DownloadNotifs.cancel(ctx, DownloadNotifs.ID_BANK)
            val fail = NotificationCompat.Builder(ctx, DownloadNotifs.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("云端题库同步失败")
                .setContentText("${e.message ?: "网络异常"} · 到「更多 → 云端题库」点同步重试")
                .setAutoCancel(true)
            DownloadNotifs.post(ctx, DownloadNotifs.ID_BANK, fail)
            return Result.failure()
        }
    }
}

// ================= ③ 题库配图分卷：顺序下载 + 校验 + 解压 =================

object ImgShards {
    /** 云端分卷目录（manifest.json + img-00.zip…） */
    val BASE = Config.IMG_SHARDS_BASE
    val ZIP_DIR: (Context) -> File = { File(it.cacheDir, "imgshards") }
    val IMG_DIR: (Context) -> File = { File(it.filesDir, "qbank-img") }

    class Manifest(
        val shards: List<Shard>,
        val totalFiles: Int,
        val totalBytes: Long
    )

    class Shard(val file: String, val bytes: Long, val sha256: String)

    /** 拉取并解析 manifest.json（纯逻辑部分 parseManifest 可单测） */
    fun fetchManifest(manifestUrl: String = BASE + "manifest.json"): Manifest {
        val conn = URL(manifestUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            if (conn.responseCode != 200) throw ApiException("配图清单下载失败（HTTP ${conn.responseCode}）")
            val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return parseManifest(text, manifestUrl)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseManifest(text: String, manifestUrl: String): Manifest {
        val root = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw ApiException("配图清单格式异常") }
        val arr = root["shards"]?.jsonArray ?: throw ApiException("配图清单缺少 shards 字段")
        val shards = arr.mapNotNull { el ->
            val o = el.jsonObject
            val f = o["file"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            Shard(f, o["bytes"]?.jsonPrimitive?.longOrNull ?: 0L, o["sha256"]?.jsonPrimitive?.contentOrNull ?: "")
        }
        return Manifest(
            shards = shards,
            totalFiles = root["total_files"]?.jsonPrimitive?.intOrNull ?: shards.size,
            totalBytes = root["total_bytes"]?.jsonPrimitive?.longOrNull ?: 0L
        )
    }

    fun enqueue(context: Context) = enqueueImgShards(context)

    /** 单分卷下载：目标 zip 已存在且 sha256 对 → 跳过（断点续传）；失败自动换备用域名 */
    internal fun downloadShard(shard: Shard, dst: File, onChunk: (Int) -> Unit) {
        if (dst.exists() && shard.sha256.isNotBlank() && sha256(dst).equals(shard.sha256, ignoreCase = true)) {
            onChunk(dst.length().toInt())
            return
        }
        // 断点续传：.part 保留已传字节，被运营商半路掐断后从断点 Range 重连（掐 N 次续 N 次）
        val tmp = File(dst.absolutePath + ".part")
        val bases = listOf(BASE, "${Config.SITE_BASE}/pack/img/")
        var lastErr: Exception? = null
        for (base in bases) {
            try {
                var attempt = 0
                val budgetMs = 180_000L
                val t0 = System.currentTimeMillis()
                while (true) {
                    attempt++
                    if (attempt > 12 || System.currentTimeMillis() - t0 > budgetMs) {
                        throw ApiException("分卷 ${shard.file} 下载中断 $attempt 次（已拿 ${tmp.length() / 1024}KB），稍后再试或换网络")
                    }
                    val conn = URL(base + shard.file).openConnection() as HttpURLConnection
                    try {
                        conn.connectTimeout = 15_000
                        conn.readTimeout = 60_000
                        if (tmp.exists() && tmp.length() > 0) conn.setRequestProperty("Range", "bytes=${tmp.length()}-")
                        val code = conn.responseCode
                        if (code !in 200..299) throw ApiException("分卷下载失败（HTTP $code）")
                        val append = code == 206
                        java.io.RandomAccessFile(tmp, "rw").use { raf ->
                            if (append) raf.seek(raf.length())
                            else { raf.setLength(0) }
                            conn.inputStream.use { input ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    raf.write(buf, 0, n)
                                    onChunk(n)
                                }
                            }
                        }
                        if (shard.bytes > 0 && tmp.length() < shard.bytes) continue  // 未拿满，续传下一轮
                    } finally {
                        conn.disconnect()
                    }
                    break
                }
                val actual = sha256(tmp)
                if (shard.sha256.isNotBlank() && !actual.equals(shard.sha256, ignoreCase = true))
                    throw ApiException("分卷校验不一致（${shard.file}）")
                tmp.renameTo(dst) || throw ApiException("分卷落盘失败（${shard.file}）")
                return
            } catch (e: Exception) { lastErr = e }
        }
        throw ApiException(lastErr?.message ?: "分卷下载失败（${shard.file}）")
    }

    /** 解压 zip（扁平文件名）到 qbank-img/<原文件名>，覆盖旧文件 */
    internal fun extract(zip: File, outDir: File): Int {
        outDir.mkdirs()
        var count = 0
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (e.isDirectory) { zis.closeEntry(); continue }
                val name = e.name.removePrefix("/").replace("..", "_")   // 防路径穿越
                // 私有格式：QII1 魔数 + XOR 0x5A，图库/其他 App 无法识别
                val raw = zis.readBytes()
                val isSvg = raw.size > 5 && (String(raw, 0, 5, Charsets.US_ASCII).contains("<svg") || String(raw, 0, Math.min(40, raw.size), Charsets.US_ASCII).contains("<?xml"))
                val ext = if (isSvg) ".qsvg" else ".qimg"
                val wrapped = "QII1".toByteArray() + ByteArray(raw.size) { i -> (raw[i].toInt() xor 0x5A).toByte() }
                File(outDir, "$name$ext").outputStream().use { it.write(wrapped) }
                zis.closeEntry()
                count++
            }
        }
        return count
    }

    class ApiException(message: String) : Exception(message)

    internal fun sha256(f: File): String {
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
}

class ImgShardWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        DownloadNotifs.ensureChannel(ctx)
        val notif = DownloadNotifs.base(ctx, "正在下载题库配图")
        val meter = SpeedMeter()
        val started = android.os.SystemClock.elapsedRealtime()
        return try {
            val mf = withContext(Dispatchers.IO) { ImgShards.fetchManifest() }
            val zipDir = ImgShards.ZIP_DIR(ctx).apply { mkdirs() }
            val imgDir = ImgShards.IMG_DIR(ctx)
            var doneBytes = 0L
            val totalBytes = mf.totalBytes
            var lastPct = -5
            mf.shards.forEachIndexed { i, shard ->
                val zip = File(zipDir, shard.file)
                ImgShards.downloadShard(shard, zip) { n ->
                    doneBytes = maxOf(doneBytes, 0L) + n
                    meter.feed(n.toLong())
                    DownloadBus.imgSet(ctx, "running", i.toLong(), mf.shards.size.toLong(),
                        "${i + 1}/${mf.shards.size} 卷 · ${SpeedMeter.line(0, doneBytes, totalBytes, meter.bps())}")
                    val pct = if (totalBytes > 0) ((doneBytes.toFloat() / totalBytes) * 100).toInt().coerceIn(0, 100) else 0
                    val pctM = maxOf(pct, lastPct)
                    if (pctM >= lastPct + 2) {
                        lastPct = pctM
                        notif.setProgress(100, pctM, false)
                            .setContentText(SpeedMeter.line(pctM, doneBytes, totalBytes, meter.bps()))
                        DownloadNotifs.post(ctx, DownloadNotifs.ID_IMG, notif)
                    }
                }
                val n = withContext(Dispatchers.IO) { ImgShards.extract(zip, imgDir) }
                DownloadBus.imgSet(ctx, "running", (i + 1).toLong(), mf.shards.size.toLong(),
                    "${i + 1}/${mf.shards.size} 卷 · 已解压 $n 张图")
            }
            DownloadBus.imgSet(ctx, "done", mf.shards.size.toLong(), mf.shards.size.toLong(), "配图全部就绪")
            DownloadNotifs.cancel(ctx, DownloadNotifs.ID_IMG)
            val elapsed = SpeedMeter.elapsed(android.os.SystemClock.elapsedRealtime() - started)
            val done = NotificationCompat.Builder(ctx, DownloadNotifs.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("题库配图下载完成")
                .setContentText("共 ${mf.shards.size} 卷 · ${SpeedMeter.mb(doneBytes.coerceAtLeast(totalBytes))} · 用时 $elapsed · 图片可离线查看")
                .setAutoCancel(true)
            DownloadNotifs.post(ctx, DownloadNotifs.ID_IMG, done)
            Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || isStopped) {
                // 被取消不算失败：不发失败通知，下次点同步自动续传
                DownloadNotifs.cancel(ctx, DownloadNotifs.ID_IMG)
                return Result.retry()
            }
            DownloadBus.imgSet(ctx, "error", 0, 0, e.message ?: "配图下载失败")
            DownloadNotifs.cancel(ctx, DownloadNotifs.ID_IMG)
            val fail = NotificationCompat.Builder(ctx, DownloadNotifs.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("题库配图下载失败")
                .setContentText("${e.message ?: "网络异常"} · 点「同步云端题库」可续传重试")
                .setAutoCancel(true)
            DownloadNotifs.post(ctx, DownloadNotifs.ID_IMG, fail)
            Result.failure()
        }
    }
}

private fun enqueueImgShards(context: Context) {
    val req = OneTimeWorkRequestBuilder<ImgShardWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context)
        .enqueueUniqueWork("img_shards", ExistingWorkPolicy.KEEP, req)   // KEEP：已有任务在跑就不重排队
}

// ================= UI：题库页顶部非阻塞小进度条 =================

/** 题库包 / 配图分卷后台下载时显示一条细进度条 + 一行小字；不运行时完全不占空间 */
@androidx.compose.runtime.Composable
fun DownloadMiniBars() {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { DownloadBus.restore(context) }
    val bank by DownloadBus.bank.collectAsState()
    val img by DownloadBus.img.collectAsState()
    val st = listOfNotNull(bank, img).firstOrNull { it.phase == "running" }
    val err = listOfNotNull(bank, img).firstOrNull { it.phase == "error" }
    if (st != null) {
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxWidth()
        ) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { st.fraction.coerceIn(0f, 1f) },
                modifier = androidx.compose.ui.Modifier.fillMaxWidth().height(3.dp),
                color = AccentBlue,
                trackColor = androidx.compose.ui.graphics.Color.Transparent
            )
            if (st.message.isNotBlank()) {
                androidx.compose.material3.Text(
                    st.message,
                    color = TextSecondary, fontSize = 11.sp,
                    modifier = androidx.compose.ui.Modifier.padding(top = 4.dp)
                )
            }
        }
    } else if (err != null && err.message.isNotBlank()) {
        androidx.compose.material3.Text(
            "后台下载失败：${err.message}",
            color = AccentRed, fontSize = 11.sp
        )
    }
}
