package com.island.quiz

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 云端语音识别（智谱 GLM-ASR）。
 *
 * 接口：POST {base}/audio/transcriptions，multipart/form-data
 * 字段：model=glm-asr-2512（或 glm-asr）、stream=false、file=<wav>
 * 返回：{"text": "..."}
 *
 * 这样完全不依赖系统语音识别服务与系统语音输入界面——那两样在部分国产 ROM 上都不存在。
 */
object SpeechApi {

    suspend fun transcribe(ctx: Context, wav: File): String = withContext(Dispatchers.IO) {
        val cfg = ApiConfig.load(ctx)
        if (cfg.baseUrl.isBlank() || cfg.apiKey.isBlank())
            throw AiClient.AiException("语音识别需要用已配置的 API：先去「设置 → 接入 API」填好 Key")

        var base = cfg.baseUrl.trim().trimEnd('/')
        if (base.endsWith("/chat/completions")) base = base.removeSuffix("/chat/completions")
        if (base.endsWith("/models")) base = base.removeSuffix("/models")
        val isZhipu = base.contains("bigmodel")
        val url = "$base/audio/transcriptions"
        val models = if (isZhipu) listOf("glm-asr-2512", "glm-asr") else listOf("whisper-1")

        var last: String? = null
        for (m in models) {
            try {
                return@withContext post(url, cfg.apiKey, m, wav)
            } catch (e: AiClient.AiException) {
                last = e.message
                val msg = e.message.orEmpty()
                // 404 = 路径或模型不对，换下一个代号；其它错误（鉴权/额度）直接抛
                val retryable = msg.contains("404") || msg.contains("模型") || msg.contains("1211")
                if (!retryable) throw e
            }
        }
        throw AiClient.AiException(last ?: "语音识别失败")
    }

    private fun post(url: String, apiKey: String, model: String, wav: File): String {
        val boundary = "----QuizIsland${System.currentTimeMillis()}"
        val body = ByteArrayOutputStream()
        fun part(s: String) = body.write(s.toByteArray(StandardCharsets.UTF_8))

        part("--$boundary\r\n")
        part("Content-Disposition: form-data; name=\"model\"\r\n\r\n$model\r\n")
        part("--$boundary\r\n")
        part("Content-Disposition: form-data; name=\"stream\"\r\n\r\nfalse\r\n")
        part("--$boundary\r\n")
        part("Content-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n")
        part("Content-Type: audio/wav\r\n\r\n")
        body.write(wav.readBytes())
        part("\r\n--$boundary--\r\n")

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("Accept", "application/json")
            }
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw AiClient.AiException(httpError(code, text, url))
            return parse(text)
        } catch (e: AiClient.AiException) {
            throw e
        } catch (e: Exception) {
            throw AiClient.AiException("语音识别请求失败：${e.message ?: "网络异常"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun parse(text: String): String {
        val root = runCatching { JSONObject(text) }.getOrElse {
            throw AiClient.AiException("识别返回的不是 JSON：${text.take(120)}")
        }
        val out = root.optString("text").trim()
        if (out.isNotEmpty()) return out
        // 兼容 OpenAI whisper 结构
        val alt = root.optJSONArray("segments")?.let { arr ->
            buildString {
                for (i in 0 until arr.length()) {
                    val seg = arr.optJSONObject(i)?.optString("text").orEmpty()
                    if (seg.isNotBlank()) append(seg)
                }
            }.trim()
        }.orEmpty()
        if (alt.isNotEmpty()) return alt
        throw AiClient.AiException("没识别出文字，换个说法再试一次")
    }

    private fun httpError(code: Int, text: String, url: String): String {
        val msg = runCatching {
            val o = JSONObject(text)
            listOf("message", "msg", "error").mapNotNull { k -> o.opt(k) }
                .joinToString(" ") { it.toString().take(140) }
        }.getOrDefault("")
        return when {
            code == 401 || code == 403 -> "语音识别被拒绝（HTTP $code）：这个 Key 没有 ASR 权限或已失效"
            code == 404 -> "语音识别接口不存在（404）：可能是 Base URL 或模型代号不支持"
            code == 429 -> "语音识别被限流或额度不足（HTTP 429）"
            code in 500..599 -> "语音识别服务异常（HTTP $code），稍后再试"
            msg.isNotBlank() -> "语音识别失败（HTTP $code）\n$url\n$msg"
            else -> "语音识别失败（HTTP $code）\n$url\n${text.take(140)}"
        }
    }
}
