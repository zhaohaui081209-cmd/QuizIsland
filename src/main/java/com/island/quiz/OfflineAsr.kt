package com.island.quiz

import android.content.Context
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 本地离线语音识别（Vosk + 中文小模型）。
 *
 * - 模型随 APK 打包在 assets/vosk_cn，首次使用时复制到 filesDir 并加载
 * - 输入是 VoiceRecorder 录的 16kHz 单声道 WAV，直接解出 PCM 喂给引擎
 * - 完全离线：不联网、不需要 API Key、不依赖系统语音服务
 * - 首次加载约 1~3 秒，之后常驻内存，后续识别每次几百毫秒
 */
object OfflineAsr {

    private const val ASSET_DIR = "vosk_cn"
    private const val SAMPLE_RATE = 16000f

    @Volatile
    private var model: Model? = null

    private fun modelDir(ctx: Context): File = File(ctx.filesDir, ASSET_DIR)

    /** 模型是否已经落到本地目录（还没复制过就返回 false） */
    fun isExtracted(ctx: Context): Boolean {
        val dir = modelDir(ctx)
        return File(dir, "am").exists() || File(dir, "conf").exists()
    }

    /** 加载模型；失败返回 false，调用方继续走云端兜底 */
    @Synchronized
    fun prepare(ctx: Context): Boolean {
        model?.let { return true }
        val dir = modelDir(ctx)
        if (!isExtracted(ctx)) {
            val ok = runCatching { copyAssets(ctx, ASSET_DIR, dir) }.isSuccess
            if (!ok) return false
        }
        return runCatching {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            model = Model(dir.absolutePath)
            model != null
        }.getOrDefault(false)
    }

    /** 识别整段 WAV；识别不出返回空串（由调用方决定是否走云端） */
    fun recognize(wav: File): String {
        val m = model ?: return ""
        val shorts = readPcm16(wav) ?: return ""
        if (shorts.isEmpty()) return ""
        val rec = runCatching { Recognizer(m, SAMPLE_RATE) }.getOrNull() ?: return ""
        return try {
            var offset = 0
            val chunk = 4000
            while (offset < shorts.size) {
                val len = minOf(chunk, shorts.size - offset)
                val part = ShortArray(len)
                System.arraycopy(shorts, offset, part, 0, len)
                rec.acceptWaveForm(part, len)
                offset += len
            }
            val json = JSONObject(rec.finalResult)
            json.optString("text").replace(" ", "").trim()
        } catch (e: Throwable) {
            ""
        } finally {
            runCatching { rec.close() }
        }
    }

    fun release() {
        runCatching { model?.close() }
        model = null
    }

    // ---------- 内部工具 ----------

    private fun readPcm16(wav: File): ShortArray? = runCatching {
        val bytes = wav.readBytes()
        if (bytes.size <= 44) return@runCatching null
        val buffer = ByteBuffer.wrap(bytes, 44, bytes.size - 44)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val out = ShortArray(buffer.remaining())
        buffer.get(out)
        out
    }.getOrNull()

    private fun copyAssets(ctx: Context, assetPath: String, dest: File) {
        val children = ctx.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            // 是文件而不是目录
            dest.parentFile?.mkdirs()
            ctx.assets.open(assetPath).use { input ->
                dest.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            return
        }
        dest.mkdirs()
        for (child in children) {
            copyAssets(ctx, "$assetPath/$child", File(dest, child))
        }
    }
}
