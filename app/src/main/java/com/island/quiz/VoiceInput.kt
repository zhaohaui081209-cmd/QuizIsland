package com.island.quiz

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 语音输入封装（系统 SpeechRecognizer，不引入第三方 SDK）。
 * - 只做"听写"：识别出来的文字交给上层，业务逻辑不在这里
 * - 所有回调都切回主线程；SpeechRecognizer 本身必须在主线程创建与调用
 * - 未安装识别服务 / 无麦克风权限 / 无网络时给出中文原因，绝不静默
 */
class VoiceInput(private val ctx: Context) {

    private var recognizer: SpeechRecognizer? = null
    private var finished = false
    private var lastLevelAt = 0L

    var onPartial: ((String) -> Unit)? = null
    /** 实时音量 0..1（由 onRmsChanged 归一化而来），供光效驱动 */
    var onLevel: ((Float) -> Unit)? = null
    var onResult: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    fun available(): Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }
        .getOrDefault(false)

    fun start() {
        finished = false
        lastLevelAt = 0L
        val r = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(ctx) }
            .getOrNull()?.also { recognizer = it }
            ?: run {
                onError?.invoke("这台设备没有可用的语音识别服务")
                return
            }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                // 识别器回调很密，限流到约 20Hz，避免每帧都触发重绘
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastLevelAt < 50L) return
                lastLevelAt = now
                // rmsdB 实测多在 -2..10，映射到 0..1
                val v = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                onLevel?.invoke(v)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (finished) return
                finished = true
                onError?.invoke(errorText(error))
            }

            override fun onResults(results: Bundle?) {
                if (finished) return
                finished = true
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isBlank()) onError?.invoke("没听清，再说一次") else onResult?.invoke(text)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotBlank()) onPartial?.invoke(text)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        }
        runCatching { r.startListening(intent) }
            .onFailure { onError?.invoke("启动语音识别失败：${it.message ?: "未知原因"}") }
    }

    /** 说完了：让识别器收尾，最终结果仍走 onResult */
    fun stop() {
        runCatching { recognizer?.stopListening() }
    }

    fun cancel() {
        finished = true
        onLevel?.invoke(0f)
        runCatching { recognizer?.cancel() }
    }

    fun release() {
        finished = true
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun errorText(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "录音出错，检查麦克风是否被其他应用占用"
        SpeechRecognizer.ERROR_CLIENT -> "识别客户端异常，重试一次"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没有麦克风权限，去系统设置里允许录音"
        SpeechRecognizer.ERROR_NETWORK -> "语音识别需要网络，或安装系统离线语音包"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "网络超时，稍后再试"
        SpeechRecognizer.ERROR_NO_MATCH -> "没听清，再说一次"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别服务忙，稍等一下再长按"
        SpeechRecognizer.ERROR_SERVER -> "识别服务异常，稍后再试"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有听到声音"
        else -> "语音识别失败（错误码 $code）"
    }
}
