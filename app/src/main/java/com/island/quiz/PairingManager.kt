package com.island.quiz

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 配对管理：
 * - 设备 ID 首次生成后固化存储，不可更改（QZ-XXXXXXXX 格式）
 * - 电脑控制端首次连接需手机弹窗确认，确认后绑定 consoleId，之后自动放行
 * - 所有状态仅存本地 SharedPreferences
 */
object PairingManager {
    private lateinit var appContext: Context
    var deviceId: String = ""; private set
    private val boundConsoles = mutableSetOf<String>()

    class PairReq(
        val consoleId: String,
        val consoleName: String,
        val respond: (Boolean) -> Unit
    )

    @Volatile
    var pendingReq: PairReq? = null
        private set

    private val listeners = mutableListOf<(PairReq?) -> Unit>()
    fun addListener(l: (PairReq?) -> Unit) { listeners.add(l) }
    fun removeListener(l: (PairReq?) -> Unit) { listeners.remove(l) }
    private fun notifyUi() { listeners.forEach { it(pendingReq) } }

    fun init(context: Context) {
        appContext = context.applicationContext
        val sp = appContext.getSharedPreferences("pairing", Context.MODE_PRIVATE)
        deviceId = sp.getString("deviceId", null) ?: run {
            val androidId = try {
                Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
            } catch (_: Exception) { "" }
            val seed = (androidId + Build.MODEL + Build.FINGERPRINT)
            val hex = kotlin.math.abs(seed.hashCode()).toString(16).uppercase().padStart(8, '0').take(8)
            "QZ-$hex".also { sp.edit().putString("deviceId", it).apply() }
        }
        sp.getStringSet("boundConsoles", null)?.let { boundConsoles.addAll(it) }
    }

    fun isBound(consoleId: String) = consoleId in boundConsoles

    /** 当前已配对（绑定）的控制台 id 快照（UpdateServer 校验 session token 用） */
    fun boundConsoleIds(): Set<String> = synchronized(boundConsoles) { boundConsoles.toSet() }

    /**
     * 控制端发起配对。已绑定的 consoleId 直接放行；
     * 否则弹窗等待用户确认（最长 timeoutSec 秒）。
     * 返回 是否同意
     */
    fun requestPair(consoleId: String, consoleName: String, timeoutSec: Int = 30): PairingResult {
        if (consoleId.isBlank()) return PairingResult(false, "bad_request")
        if (consoleId in boundConsoles) return PairingResult(true, "already_bound", alreadyBound = true)

        val latch = CountDownLatch(1)
        var accepted = false
        pendingReq = PairReq(consoleId, consoleName) { ok ->
            accepted = ok
            if (ok) {
                boundConsoles.add(consoleId)
                appContext.getSharedPreferences("pairing", Context.MODE_PRIVATE)
                    .edit().putStringSet("boundConsoles", boundConsoles).apply()
            }
            pendingReq = null
            notifyUi()
            latch.countDown()
        }
        notifyUi()
        val done = latch.await(timeoutSec.toLong(), TimeUnit.SECONDS)
        if (!done) {
            // 超时：清理弹窗
            pendingReq?.respond?.let { resp ->
                pendingReq = null
                notifyUi()
            }
            return PairingResult(false, "timeout")
        }
        return PairingResult(accepted, if (accepted) "ok" else "rejected")
    }

    data class PairingResult(val ok: Boolean, val reason: String, val alreadyBound: Boolean = false)
}
