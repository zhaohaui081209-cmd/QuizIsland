package com.island.quiz

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.sqrt

/**
 * 自己录音（16kHz / 单声道 / PCM16），完全绕开系统语音识别服务。
 *
 * 为什么不复用 SpeechRecognizer：很多国产 ROM 既不提供可编程识别服务，
 * 也没有 ACTION_RECOGNIZE_SPEECH 的系统界面，只能自己采音再送云端 ASR。
 */
class VoiceRecorder(private val ctx: Context) {

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var out: FileOutputStream? = null
    private var pcmFile: File? = null
    private var dataBytes = 0

    @Volatile
    private var running = false

    /** 0..1 的实时音量，直接由 PCM 计算 RMS，任何设备都有值 */
    var onLevel: ((Float) -> Unit)? = null

    /** 诊断用：上次录音时长（毫秒）与峰值音量 */
    var lastDurationMs = 0L
        private set
    var lastPeak = 0f
        private set

    fun start(): Boolean {
        if (running) return true
        val sampleRate = SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return false
        val bufSize = maxOf(minBuf * 2, 8192)

        val r = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize
            )
        }.getOrNull() ?: return false
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return false
        }

        val f = File(ctx.cacheDir, "voice_${System.currentTimeMillis()}.pcm")
        val os = runCatching { FileOutputStream(f) }.getOrNull()
        if (os == null) {
            r.release()
            return false
        }

        pcmFile = f
        out = os
        dataBytes = 0
        lastPeak = 0f
        lastDurationMs = 0L
        record = r
        running = true
        runCatching { r.startRecording() }

        thread = Thread {
            val buf = ShortArray(bufSize / 2)
            while (running) {
                val n = runCatching { r.read(buf, 0, buf.size) }.getOrDefault(0)
                if (n <= 0) continue
                val bytes = ByteArray(n * 2)
                var sum = 0.0
                for (i in 0 until n) {
                    val s = buf[i].toInt()
                    sum += (s * s).toDouble()
                    bytes[i * 2] = (s and 0xFF).toByte()
                    bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                }
                runCatching { out?.write(bytes) }
                dataBytes += bytes.size
                // 口语 RMS 大致 0.03~0.2，放大 6 倍后驱动光效
                val rms = sqrt(sum / n) / 32768.0
                val lv = (rms * 6.0).coerceIn(0.0, 1.0).toFloat()
                if (lv > lastPeak) lastPeak = lv
                onLevel?.invoke(lv)
            }
        }.apply { isDaemon = true; start() }

        return true
    }

    /** 停止并转成 WAV；没录到有效内容时返回 null */
    fun stop(): File? {
        if (!running) return null
        running = false
        runCatching { record?.stop() }
        thread?.let { runCatching { it.join(500) } }
        runCatching { record?.release() }
        record = null
        runCatching { out?.close() }
        out = null
        onLevel?.invoke(0f)

        val pcm = pcmFile ?: return null
        pcmFile = null
        lastDurationMs = dataBytes.toLong() * 1000L / (SAMPLE_RATE * 2)
        if (dataBytes < SAMPLE_RATE / 8) {   // 少于 0.12 秒视为误触，直接丢弃
            pcm.delete()
            return null
        }
        val wav = File(ctx.cacheDir, "voice_${System.currentTimeMillis()}.wav")
        val ok = runCatching { pcmToWav(pcm, wav) }.isSuccess
        pcm.delete()
        return if (ok && wav.length() > 1024) wav else null
    }

    fun cancel() {
        running = false
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        runCatching { out?.close() }
        out = null
        pcmFile?.delete()
        pcmFile = null
        onLevel?.invoke(0f)
    }

    fun release() = cancel()

    /** 把录音复制到外部目录，供用户用播放器试听（排查「到底有没有录到声音」） */
    fun saveCopy(wav: File): File? = runCatching {
        val dir = File(ctx.getExternalFilesDir(null), "voice_test").apply { mkdirs() }
        val dest = File(dir, "voice_${System.currentTimeMillis()}.wav")
        wav.copyTo(dest, overwrite = true)
        dest
    }.getOrNull()

    private fun pcmToWav(pcm: File, wav: File) {
        val total = pcm.length().toInt()
        RandomAccessFile(wav, "rw").use { outFile ->
            outFile.setLength(0)
            outFile.write(wavHeader(total))
            pcm.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    outFile.write(buf, 0, n)
                }
            }
        }
    }

    private fun wavHeader(dataLen: Int): ByteArray {
        val byteRate = SAMPLE_RATE * 2
        val h = ByteArray(44)
        fun putStr(offset: Int, s: String) {
            s.forEachIndexed { i, c -> h[offset + i] = c.code.toByte() }
        }
        fun putInt(offset: Int, v: Int) {
            h[offset] = (v and 0xFF).toByte()
            h[offset + 1] = ((v shr 8) and 0xFF).toByte()
            h[offset + 2] = ((v shr 16) and 0xFF).toByte()
            h[offset + 3] = ((v shr 24) and 0xFF).toByte()
        }
        fun putShort(offset: Int, v: Int) {
            h[offset] = (v and 0xFF).toByte()
            h[offset + 1] = ((v shr 8) and 0xFF).toByte()
        }
        putStr(0, "RIFF"); putInt(4, 36 + dataLen); putStr(8, "WAVE")
        putStr(12, "fmt "); putInt(16, 16); putShort(20, 1); putShort(22, 1)
        putInt(24, SAMPLE_RATE); putInt(28, byteRate); putShort(32, 2); putShort(34, 16)
        putStr(36, "data"); putInt(40, dataLen)
        return h
    }

    private companion object {
        const val SAMPLE_RATE = 16000
    }
}
