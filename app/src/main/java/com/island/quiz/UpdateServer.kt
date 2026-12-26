package com.island.quiz

import android.content.Context
import android.os.Build
import com.island.quiz.data.Jsons
import com.island.quiz.data.PaperDto
import com.island.quiz.data.Store
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

/**
 * 联网更新接收端：电脑控制台在同一局域网（或 USB adb reverse）下配对、推送、修改题库。
 * 极简 HTTP 实现（ServerSocket），无第三方依赖。
 *
 * 接口（v2）：
 *   GET  /api/ping                     → {"ok":true,"app":"QuizIsland","version":2}
 *   GET  /api/info                     → 设备名 / 设备ID（系统生成，不可更改）
 *   POST /api/pair     {console_id, console_name} → 配对（已绑定自动放行，否则手机弹窗确认）
 *   GET  /api/papers                   → 题库列表
 *   GET  /api/paper?id=xxx             → 单个题库完整 JSON（控制台编辑用）
 *   POST /api/papers   body=PaperDto   → 新增 / 按 id 覆盖修改题库
 *   POST /api/delete   {"id":"..."}    → 删除导入的题库
 *
 * 电脑端控制台：tools/console.py + console.html
 */
object UpdateServer {
    private const val PORT = 8730
    const val VERSION = 2

    private var serverThread: Thread? = null
    @Volatile
    private var running = false
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    val isRunning: Boolean get() = running

    /** 本机局域网 IPv4 列表（UI 展示用） */
    fun lanAddresses(): List<String> =
        runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { nif -> nif.inetAddresses.asSequence() }
                .filterIsInstance<Inet4Address>()
                .map { it.hostAddress ?: "" }
                .filter { it.isNotEmpty() }
                .toList()
        }.getOrDefault(emptyList())

    fun start(onLog: (String) -> Unit = {}) {
        if (running) return
        running = true
        // 熄屏后保持 CPU 唤醒，避免局域网连接被系统休眠打断
        runCatching {
            val pm = Store.appContext.getSystemService(android.content.Context.POWER_SERVICE)
                    as android.os.PowerManager
            wakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "QuizIsland:update").apply {
                setReferenceCounted(false)
                acquire(2 * 60 * 60 * 1000L) // 最长 2 小时，防止泄漏
            }
        }
        // L14：WakeLock 不再只 acquire 一次（2h 后过期，CPU 休眠断连）——
        // 起一个守护线程在服务运行期间每 30 分钟续期，stop() 时退出
        thread(name = "update-wakelock", isDaemon = true) {
            while (running) {
                runCatching { wakeLock?.acquire(30 * 60 * 1000L + 60_000L) }
                repeat(1800) {   // 30 分钟，粒度 1s，保证 stop() 后 ≤1s 内退出
                    if (!running) return@thread
                    Thread.sleep(1000)
                }
            }
        }
        serverThread = thread(name = "update-server") {
            runCatching {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(java.net.InetSocketAddress(PORT)) // 绑定所有网卡
                serverSocket = server
                onLog("监听端口 $PORT")
                while (running) {
                    val client = server.accept()
                    thread(name = "update-conn") { handle(client, onLog) }
                }
                server.close()
            }.onFailure { if (running) onLog("服务异常：${it.message}") }
        }
    }

    fun stop() {
        running = false
        runCatching { wakeLock?.release() } // 解除唤醒锁
        wakeLock = null
        runCatching { serverSocket?.close() } // 解除 accept() 阻塞，释放端口
        serverSocket = null
    }

    private fun handle(client: Socket, onLog: (String) -> Unit) {
        client.use { sock ->
            runCatching {
                sock.soTimeout = 35000 // /api/pair 最长等 30s
                val ins = BufferedInputStream(sock.getInputStream())
                // 按「字节」读到行尾再解码：HTTP 头是 ASCII，且不会把 body 的字节提前吞进字符缓冲
                fun readAsciiLine(): String? {
                    val sb = StringBuilder()
                    while (true) {
                        val b = ins.read()
                        if (b == -1) return if (sb.isEmpty()) null else sb.toString()
                        if (b == '\n'.code) {
                            if (sb.isNotEmpty() && sb.last() == '\r') sb.setLength(sb.length - 1)
                            return sb.toString()
                        }
                        sb.append(b.toChar())
                    }
                }
                val requestLine = readAsciiLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val pathRaw = parts[1].substringBefore('?')
                val query = parts[1].substringAfter('?', "")

                var contentLength = 0
                var sessionToken = ""
                while (true) {
                    val line = readAsciiLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    } else if (line.startsWith("X-Session-Token:", ignoreCase = true)) {
                        sessionToken = line.substringAfter(':').trim()
                    }
                }
                // 关键：Content-Length 是「字节数」，中文在 UTF-8 里占 3 字节。
                // 过去按字符数读（CharArray(contentLength)），中文 body 永远读不满 → 阻塞到 35s 超时，
                // 表现为电脑端推送含中文的题库全部失败。
                val body = if (contentLength in 1..20_000_000) {
                    val bytes = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = ins.read(bytes, read, contentLength - read)
                        if (n < 0) break
                        read += n
                    }
                    String(bytes, 0, read, StandardCharsets.UTF_8)
                } else ""

                val (code, resp) = route(method, pathRaw, query, body, sessionToken)
                val out = sock.getOutputStream()
                val payload = resp.toByteArray(StandardCharsets.UTF_8)
                out.write(
                    ("HTTP/1.1 $code\r\nContent-Type: application/json; charset=utf-8\r\n" +
                            "Content-Length: ${payload.size}\r\nConnection: close\r\n\r\n").toByteArray(StandardCharsets.UTF_8)
                )
                out.write(payload)
                out.flush()
                onLog("$method $pathRaw → $code")
            }
        }
    }

    private fun queryParams(query: String): Map<String, String> =
        query.split("&").filter { it.contains('=') }.associate {
            java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                    java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

    private fun jsonStr(obj: kotlinx.serialization.json.JsonObject, key: String): String =
        (obj[key] as? JsonPrimitive)?.content ?: ""

    // ---------- 局域网会话 token（H2） ----------
    // 配对成功后向控制台下发随机 session token；之后除 ping/info/pair 外的所有接口
    // 必须带 X-Session-Token 头且与已配对设备记录一致，否则 401。token 持久化在
    // SharedPreferences（重启后仍有效），每台控制台一枚。
    private val tokenChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

    private fun newToken(): String {
        val rnd = java.security.SecureRandom()
        val sb = StringBuilder(48)
        repeat(48) { sb.append(tokenChars[rnd.nextInt(tokenChars.length)]) }
        return sb.toString()
    }

    private fun tokenPrefs() = Store.appContext.getSharedPreferences("pairing", Context.MODE_PRIVATE)

    /** 配对成功后签发（或复用）该控制台的 session token */
    private fun issueToken(consoleId: String): String {
        val p = tokenPrefs()
        val existing = p.getString("token_$consoleId", null)
        if (!existing.isNullOrBlank()) return existing
        val t = newToken()
        p.edit().putString("token_$consoleId", t).apply()
        return t
    }

    /** 校验请求携带的 token 是否对应任一已配对控制台 */
    private fun tokenValid(token: String): Boolean {
        if (token.isBlank()) return false
        val p = tokenPrefs()
        for (cid in PairingManager.boundConsoleIds()) {
            if (p.getString("token_$cid", null) == token) return true
        }
        return false
    }

    private fun route(method: String, path: String, query: String, body: String, sessionToken: String): Pair<Int, String> {
        return try {
            // 鉴权：ping/info/pair 是发现与配对入口，放行；其余接口一律校验 session token
            val open = (method == "GET" && path == "/api/ping") ||
                    (method == "GET" && path == "/api/info") ||
                    (method == "POST" && path == "/api/pair")
            if (!open && !tokenValid(sessionToken)) {
                return 401 to """{"ok":false,"error":"未配对或 token 无效，请重新配对"}"""
            }
            when {
                method == "GET" && path == "/api/ping" ->
                    200 to """{"ok":true,"app":"QuizIsland","version":$VERSION}"""

                method == "GET" && path == "/api/info" ->
                    200 to """{"ok":true,"app":"QuizIsland","version":$VERSION,"device":${esc(Build.MODEL)},"deviceId":${esc(PairingManager.deviceId)}}"""

                method == "POST" && path == "/api/pair" -> {
                    val obj = Jsons.json.parseToJsonElement(body).jsonObject
                    val consoleId = jsonStr(obj, "console_id")
                    val consoleName = jsonStr(obj, "console_name").ifBlank { "未知电脑" }
                    val r = PairingManager.requestPair(consoleId, consoleName)
                    when {
                        r.ok -> {
                            val token = issueToken(consoleId)
                            200 to """{"ok":true,"deviceId":"${PairingManager.deviceId}","alreadyBound":${r.alreadyBound},"token":${esc(token)}}"""
                        }
                        else -> 403 to """{"ok":false,"reason":${esc(r.reason)}}"""
                    }
                }

                method == "GET" && path == "/api/papers" -> {
                    val arr = Store.papers.joinToString(",") { p ->
                        """{"id":${esc(p.id)},"title":${esc(p.title)},"count":${p.questions.size},"builtin":${p.id == "p1"}}"""
                    }
                    200 to """{"ok":true,"papers":[$arr]}"""
                }

                method == "GET" && path == "/api/paper" -> {
                    val id = queryParams(query)["id"] ?: ""
                    val paper = Store.paperById(id)
                    if (paper == null) 404 to """{"ok":false,"error":"not found"}"""
                    else 200 to Jsons.json.encodeToString(PaperDto.serializer(), paper)
                }

                method == "POST" && path == "/api/papers" -> {
                    val paper = Jsons.json.decodeFromString(PaperDto.serializer(), body)
                    if (paper.questions.isEmpty()) {
                        400 to """{"ok":false,"error":"题库为空"}"""
                    } else if (paper.id == "p1") {
                        403 to """{"ok":false,"error":"内置题库不可覆盖"}"""
                    } else {
                        Store.addPaper(paper)
                        200 to """{"ok":true,"count":${paper.questions.size},"title":${esc(paper.title)}}"""
                    }
                }

                method == "POST" && path == "/api/delete" -> {
                    val id = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
                    if (id == null) 400 to """{"ok":false,"error":"缺少 id"}"""
                    else if (id == "p1") 400 to """{"ok":false,"error":"内置题库不可删除"}"""
                    else {
                        Store.removePaper(id)
                        200 to """{"ok":true}"""
                    }
                }

                else -> 404 to """{"ok":false,"error":"not found"}"""
            }
        } catch (e: Exception) {
            val msg = e.message?.replace('"', '\'') ?: "error"
            400 to """{"ok":false,"error":"$msg"}"""
        }
    }

    private fun esc(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
            .replace("\b", "\\b").replace(12.toChar().toString(), "\\f") + "\""
}
