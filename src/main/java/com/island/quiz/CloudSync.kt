package com.island.quiz

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.quiz.data.Jsons
import com.island.quiz.data.PaperDto
import com.island.quiz.data.Store
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 云端题库中继客户端（云端服务直连，无需局域网 / adb / 控制台）。【迁移待办：中继现托管于旧平台，待迁移至自有服务器 api.zhaohuai.top】
 *
 * - 邮箱验证码登录：老用户直接登录，新邮箱自动注册（可顺带设置密码）
 * - 密码登录：设过密码的账号可邮箱+密码直登
 * - 忘记密码：邮箱专用验证码（PASSWORD_RESET）→ 校验 → /v1/reset 设新密码
 * - access_token 过期自动用 refresh_token 续期
 * - 「同步」= 拉取云端题库列表 → 逐个取完整 JSON → 写入本地 Store
 *
 * 协议（原中继平台协议，沿用中）：
 *   POST /.cloud/auth/v1/verification        {email, usage:"email"} → {verification_id, is_user}
 *                                            {email, usage:"PASSWORD_RESET", target:"USER"}（找回密码）
 *   POST /.cloud/auth/v1/verification/verify {verification_id, verification_code} → {verification_token}
 *   POST /.cloud/auth/v1/signin              {username, verification_token}（老用户）| {username, password}（密码登录）
 *   POST /.cloud/auth/v1/signup              {email, verification_token, password?}（新用户，密码可选）
 *   POST /.cloud/auth/v1/reset               {email, new_password, verification_token}（重置密码）
 *   POST /.cloud/auth/v1/token               {grant_type:"refresh_token", refresh_token}
 *   GET  /.cloud/database/rest/papers?select=...
 * 所有请求带 x-wb-webapp-access-key: <publishableKey>；登录后带 Authorization: Bearer <token>。
 */
object CloudSync {
    private const val ENDPOINT = Config.SYNC_ENDPOINT
    private const val KEY = "wbpk_1FMffpcSeBj4pB2V5F1Hn9_Xob3nyc5ddVcuu8C9qpc91r871Op2BAa"
    private const val PREFS = "cloud_session"
    private val json = Json { ignoreUnknownKeys = true }

    // ---------- 会话状态（Compose 可观察，设置页直接读取） ----------

    data class Session(
        val accessToken: String,
        val refreshToken: String,
        val expiresAt: Long,
        val account: String,
        val uid: String = ""
    )

    var session by mutableStateOf<Session?>(null)
        private set

    fun isSignedIn(): Boolean = session != null
    fun accountName(): String = session?.account ?: ""
    fun userUid(): String = session?.uid ?: ""

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = p.getString("access_token", null) ?: return
        val rt = p.getString("refresh_token", null) ?: ""
        val exp = p.getLong("expires_at", 0L)
        val acc = p.getString("account", null) ?: ""
        val uid = p.getString("uid", null) ?: ""
        session = Session(at, rt, exp, acc, uid)
        pullStateIntoStore()
    }

    /** 会话就绪后拉云端学习数据并合并到本地（重装恢复） */
    fun pullStateIntoStore() {
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val remote = runCatching { pullState() }.getOrNull() ?: return@launch
            runCatching { com.island.quiz.data.Store.applyState(remote) }
        }
    }

    fun signOut(ctx: Context) {
        // 服务端注销（尽力而为），本地会话必清
        runCatching {
            session?.let { http("POST", "$ENDPOINT/.cloud/auth/v1/user/signout", token = it.accessToken) }
        }
        session = null
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    // ---------- 登录（邮箱验证码，新用户自动注册） ----------

    class AuthException(message: String) : Exception(message)

    /** 第一步：向邮箱发送验证码。返回 verification_id 与「是否老用户」 */
    fun sendOtp(email: String): Pair<String, Boolean> {
        val body = """{"email":${jstr(email)},"usage":"email"}"""
        val (code, text) = http("POST", "$ENDPOINT/.cloud/auth/v1/verification", body = body)
        if (code !in 200..299) throw AuthException(errMsg(code, text))
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw AuthException("发送验证码失败（响应异常）")
        val vid = obj["verification_id"]?.jsonPrimitive?.contentOrNull
            ?: throw AuthException("服务端未返回验证流程 ID，请稍后再试")
        val isUser = obj["is_user"]?.jsonPrimitive?.booleanOrNull ?: false
        return vid to isUser
    }

    /**
     * 第二步：校验验证码并换取会话（自动区分老用户登录 / 新用户注册）。
     * [newPassword] 仅对新用户注册生效：注册时顺带设置密码，之后可密码直登。
     */
    fun verifyAndSignIn(
        ctx: Context, email: String, verificationId: String, code: String,
        isUser: Boolean, newPassword: String? = null,
        onPasswordSet: ((Boolean) -> Unit)? = null
    ): Session {
        val (_, vtext) = http(
            "POST", "$ENDPOINT/.cloud/auth/v1/verification/verify",
            body = """{"verification_id":${jstr(verificationId)},"verification_code":${jstr(code)}}"""
        )
        val vobj = runCatching { json.parseToJsonElement(vtext).jsonObject }
            .getOrElse { throw AuthException("验证码校验失败（响应异常）") }
        if ("verification_token" !in vobj) throw AuthException(errMsg(-1, vtext).ifBlank { "验证码不正确或已过期" })
        val vtoken = vobj["verification_token"]?.jsonPrimitive?.contentOrNull
            ?: throw AuthException(errMsg(-1, vtext).ifBlank { "验证码不正确或已过期" })

        val pwField = if (newPassword.isNullOrBlank()) "" else ""","password":${jstr(newPassword)}"""
        val (code2, text2) = if (isUser) {
            http("POST", "$ENDPOINT/.cloud/auth/v1/signin",
                body = """{"username":${jstr(email)},"verification_token":${jstr(vtoken)}}""")
        } else {
            http("POST", "$ENDPOINT/.cloud/auth/v1/signup",
                body = """{"email":${jstr(email)},"verification_token":${jstr(vtoken)}$pwField}""")
        }
        // 兜底：is_user 判断与实际不符（如该邮箱实际未注册）→ signin 404 时自动转注册路径
        val (finalCode, finalText) = if (isUser && code2 == 404) {
            http("POST", "$ENDPOINT/.cloud/auth/v1/signup",
                body = """{"email":${jstr(email)},"verification_token":${jstr(vtoken)}$pwField}""")
        } else code2 to text2
        if (finalCode !in 200..299) throw AuthException(friendlyAuthError(finalText))
        // 必须解析「最终那次请求」的响应：走 signin→404→signup 兜底时，
        // text2 是 404 的报错体，解析它会直接抛异常，表现为「注册成功却提示失败」
        val s = parseSession(finalText)
        saveSession(ctx, s)
        // 老用户验证码登录时填了密码：signup 不会带上，必须补走 /v1/reset 真正落库。
        // 之前这里直接忽略 → 用户以为设好了，密码登录报「该账号没有密码」。
        if (isUser && !newPassword.isNullOrBlank()) {
            val (rc, _) = http("POST", "$ENDPOINT/.cloud/auth/v1/reset",
                body = """{"email":${jstr(email)},"new_password":${jstr(newPassword)},"verification_token":${jstr(vtoken)}}""")
            onPasswordSet?.invoke(rc in 200..299)
        }
        return s
    }

    /** 已设密码的用户：邮箱 + 密码直接登录，无需验证码 */
    fun signInWithPassword(ctx: Context, email: String, password: String): Session {
        val (code, text) = http("POST", "$ENDPOINT/.cloud/auth/v1/signin",
            body = """{"username":${jstr(email)},"password":${jstr(password)}}""")
        if (code !in 200..299) throw AuthException(friendlyAuthError(text))
        val s = parseSession(text)
        saveSession(ctx, s)
        return s
    }

    /**
     * 忘记密码 / 老账号首次设密码（无需旧密码）：
     * 1) sendResetOtp 发专用验证码（usage=PASSWORD_RESET）
     * 2) 本方法校验验证码 → POST /v1/reset 设置新密码 → 自动用新密码登录
     */
    /** 发送重置/设置密码专用验证码，返回 verification_id（reset 时要回传） */
    fun sendResetOtp(email: String): String {
        val body = """{"email":${jstr(email)},"usage":"PASSWORD_RESET","target":"USER"}"""
        val (code, text) = http("POST", "$ENDPOINT/.cloud/auth/v1/verification", body = body)
        if (code !in 200..299) throw AuthException(errMsg(code, text))
        val vid = runCatching { json.parseToJsonElement(text).jsonObject["verification_id"]?.jsonPrimitive?.contentOrNull }
            .getOrNull().orEmpty()
        if (vid.isBlank()) throw AuthException("服务端未返回验证流程 ID，请稍后再试")
        return vid
    }

    fun resetPassword(ctx: Context, email: String, verificationId: String, code: String, newPassword: String): Session {
        val (_, vtext) = http(
            "POST", "$ENDPOINT/.cloud/auth/v1/verification/verify",
            body = """{"verification_id":${jstr(verificationId)},"verification_code":${jstr(code)}}"""
        )
        val vobj = runCatching { json.parseToJsonElement(vtext).jsonObject }
            .getOrElse { throw AuthException("验证码校验失败（响应异常）") }
        if ("verification_token" !in vobj) throw AuthException(errMsg(-1, vtext).ifBlank { "验证码不正确或已过期" })
        val vtoken = vobj["verification_token"]?.jsonPrimitive?.contentOrNull
            ?: throw AuthException(errMsg(-1, vtext).ifBlank { "验证码不正确或已过期" })
        val (code2, _) = http("POST", "$ENDPOINT/.cloud/auth/v1/reset",
            body = """{"email":${jstr(email)},"new_password":${jstr(newPassword)},"verification_token":${jstr(vtoken)}}""")
        if (code2 !in 200..299) throw AuthException(friendlyAuthError(errMsg(code2, "")))
        return signInWithPassword(ctx, email, newPassword)
    }

    private fun saveSession(ctx: Context, s: Session) {
        session = s
        pullStateIntoStore()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("access_token", s.accessToken)
            .putString("refresh_token", s.refreshToken)
            .putLong("expires_at", s.expiresAt)
            .putString("account", s.account)
            .putString("uid", s.uid)
            .apply()
    }

    internal fun parseSession(text: String): Session {
        val obj = json.parseToJsonElement(text).jsonObject
        val at = obj["access_token"]?.jsonPrimitive?.contentOrNull
            ?: throw AuthException("登录响应缺少令牌")
        val rt = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: ""
        val expIn = obj["expires_in"]?.jsonPrimitive?.intOrNull ?: 3600
        val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sub = obj["sub"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val account = if (name.isNotBlank()) name else sub.ifBlank { "已登录" }
        val uid = obj["uid"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return Session(at, rt, System.currentTimeMillis() + expIn * 1000L, account, uid)
    }

    // ---------- 数据库（PostgREST 直读） ----------

    data class CloudPaper(val paperId: String, val title: String, val questionCount: Int)

    data class SyncResult(val total: Int, val added: Int, val updated: Int, val skipped: Int)

    // M6：token 刷新单飞——并发请求同时发现过期时只刷一次，其余复用结果，
    // 避免 refresh_token 轮换（rotation）下后来的请求拿旧 token 刷新被服务端判为重放 → 误登出
    private val refreshMutex = Mutex()

    private fun tokenOrRefresh(): String {
        val s0 = session ?: throw AuthException("请先登录云端账号")
        // 已有别的请求刚刷新完且未过期 → 直接复用，不再竞争刷新
        if (s0.expiresAt - System.currentTimeMillis() >= 60_000L &&
            jwtSub(s0.accessToken).isNotBlank()) return s0.accessToken
        return kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                refreshMutex.withLock {
                    val s = session ?: throw AuthException("请先登录云端账号")
                    // 旧版 opaque token 无法解析出 sub → 主动强制换发新 JWT token
                    val needsJwt = jwtSub(s.accessToken).isBlank() && s.refreshToken.isNotBlank()
                    if ((s.expiresAt - System.currentTimeMillis() < 60_000L || needsJwt) && s.refreshToken.isNotBlank()) {
                        val (code, text) = http("POST", "$ENDPOINT/.cloud/auth/v1/token",
                            body = """{"grant_type":"refresh_token","refresh_token":${jstr(s.refreshToken)}}""")
                        if (code in 200..299) {
                            val ns = parseSession(text)
                            session = ns
                            Store.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString("access_token", ns.accessToken)
                                .putString("refresh_token", ns.refreshToken)
                                .putLong("expires_at", ns.expiresAt)
                                .putString("account", ns.account)
                                .apply()
                            return@withLock ns.accessToken
                        }
                        // 刷新失败 → 会话作废
                        session = null
                        Store.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
                        throw AuthException("登录已过期，请重新登录")
                    }
                    s.accessToken
                }
            }
        }
    }

    /** 云端题库列表（新→旧） */
    fun listCloudPapers(): List<CloudPaper> {
        val (code, text) = authedGet("$ENDPOINT/.cloud/database/rest/papers" +
                "?select=paper_id,title,question_count&order=created_at.desc")
        if (code !in 200..299) throw Exception(errMsg(code, text))
        val arr = json.parseToJsonElement(text).jsonArray
        return arr.map { el ->
            val o = el.jsonObject
            CloudPaper(
                paperId = o["paper_id"]?.jsonPrimitive?.contentOrNull ?: "",
                title = o["title"]?.jsonPrimitive?.contentOrNull ?: "未命名",
                questionCount = o["question_count"]?.jsonPrimitive?.intOrNull ?: 0
            )
        }.filter { it.paperId.isNotBlank() }
    }

    /** 拉取单个题库完整 JSON 并解码为 PaperDto */
    fun fetchPaper(paperId: String): PaperDto {
        val q = URLEncoder.encode(paperId, "UTF-8")
        val (code, text) = authedGet("$ENDPOINT/.cloud/database/rest/papers?select=data&paper_id=eq.$q")
        if (code !in 200..299) throw Exception(errMsg(code, text))
        val arr = json.parseToJsonElement(text).jsonArray
        if (arr.isEmpty()) throw Exception("云端题库不存在")
        val dataEl = arr[0].jsonObject["data"]
            ?: throw Exception("题库数据字段缺失")
        return Jsons.json.decodeFromString(PaperDto.serializer(), dataEl.toString())
    }

    /**
     * 同步：云端 → 本地。
     * 内置题库 p1 永不覆盖；本地已有且内容指纹一致的跳过（M10：不再按题量判断，
     * 题量相同但内容改过的卷子也能同步下来）；其余按 paperId 覆盖写入。
     */
    fun syncFromCloud(onStep: (String) -> Unit = {}): SyncResult {
        val clouds = listCloudPapers()
        var added = 0; var updated = 0; var skipped = 0
        var i = 0
        for (c in clouds) {
            i++
            onStep("同步中 $i/${clouds.size}：${c.title}")
            if (c.paperId == "p1") { skipped++; continue }   // 内置题库保护
            val local = Store.paperById(c.paperId)
            val paper = fetchPaper(c.paperId)
            if (local != null) {
                // 内容指纹一致 → 真正没变，跳过；内容变了 → 覆盖写入
                if (com.island.quiz.BankPack.fingerprint(local) == com.island.quiz.BankPack.fingerprint(paper)) {
                    skipped++; continue
                }
                Store.addPaper(paper); updated++
            } else {
                Store.addPaper(paper); added++
            }
        }
        return SyncResult(clouds.size, added, updated, skipped)
    }

    /** 带 401 自动续期重试一次的 GET */
    private fun authedGet(url: String): Pair<Int, String> {
        var token = tokenOrRefresh()
        var (code, text) = http("GET", url, token = token)
        if (code == 401) {
            // 令牌突然失效：强制续期后重试一次
            val s = session ?: throw AuthException("请先登录云端账号")
            if (s.refreshToken.isNotBlank()) {
                val (rc, rtext) = http("POST", "$ENDPOINT/.cloud/auth/v1/token",
                    body = """{"grant_type":"refresh_token","refresh_token":${jstr(s.refreshToken)}}""")
                if (rc in 200..299) {
                    val ns = parseSession(rtext)
                    session = ns
                    Store.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString("access_token", ns.accessToken)
                        .putString("refresh_token", ns.refreshToken)
                        .putLong("expires_at", ns.expiresAt)
                        .putString("account", ns.account)
                        .apply()
                    token = ns.accessToken
                } else {
                    session = null
                    throw AuthException("登录已过期，请重新登录")
                }
            } else throw AuthException("登录已过期，请重新登录")
            val r = http("GET", url, token = token)
            code = r.first; text = r.second
        }
        return code to text
    }

    // ---------- HTTP 底层 ----------

    /** 直连被运营商 reset 时自动改走 EdgeOne authproxy 同源代理（小 JSON 请求函数转发稳定） */
    private fun http(method: String, urlStr: String, body: String? = null, token: String? = null): Pair<Int, String> {
        return try {
            httpOnce(method, urlStr, body, token)
        } catch (e: java.io.IOException) {
            // L13：旧判断只认 API_BASE 前缀，SYNC_ENDPOINT（zhaohuai.top/api/authproxy）的请求
            // 全部直接 rethrow，代理回退是死代码。两类 URL 各自映射备用线路：
            //   API_BASE 直连失败 → EdgeOne authproxy 代理
            //   SYNC_ENDPOINT（EdgeOne）失败 → 自有服务器同路径直连
            val fallback = when {
                urlStr.startsWith(Config.API_BASE) ->
                    urlStr.replace(Config.API_BASE, "https://zhaohuai.top/api/authproxy")
                urlStr.startsWith(Config.SYNC_ENDPOINT) ->
                    urlStr.replace(Config.SYNC_ENDPOINT, "${Config.API_BASE}/api/authproxy")
                else -> null
            }
            if (fallback == null || fallback == urlStr) throw e
            httpOnce(method, fallback, body, token)
        }
    }

    private fun httpOnce(method: String, urlStr: String, body: String? = null, token: String? = null): Pair<Int, String> {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("x-wb-webapp-access-key", KEY)
            // 浏览器会自动携带 Origin/Referer，服务端用它核对验证令牌的签发方；
            // 原生客户端必须手动补上，否则验证令牌会被判为「签发给另一个客户端」
            conn.setRequestProperty("Origin", ENDPOINT)
            conn.setRequestProperty("Referer", "$ENDPOINT/")
            if (body != null) conn.setRequestProperty("Content-Type", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    /** JSON 字符串字面量：转义反斜杠/引号及全部控制字符（L18），避免题目文本里的制表符等破坏 JSON */
    internal fun jstr(s: String): String {
        val sb = StringBuilder(s.length + 8).append('"')
        for (c in s) when (c) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            12.toChar() -> sb.append("\\f")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    /** 把服务端英文报错翻译成人话 */
    internal fun friendlyAuthError(text: String): String {
        val raw = errMsg(-1, text)
        return when {
            raw.contains("session is invalid", true) || raw.contains("issued for another client", true) ->
                "验证码已过期或已被新验证码替代，请点「重新发送」后再试（验证码 5 分钟内有效）"
            raw.contains("malformed", true) ->
                "验证码校验异常，请点「重新发送」获取新验证码"
            raw.contains("User not exist", true) ->
                "该邮箱尚未注册且验证信息已失效，请点「重新发送」后再试"
            raw.contains("invalid login credentials", true) || raw.contains("wrong password", true) ||
                raw.contains("invalid password", true) || raw.contains("incorrect password", true) ->
                "邮箱或密码不正确；没设过密码就先用「验证码登录」，或点「忘记密码」设置一个"
            raw.contains("password", true) && (raw.contains("short", true) || raw.contains("weak", true) || raw.contains("length", true)) ->
                "密码太短或太简单，请换个更长的密码"
            raw.contains("no password", true) || raw.contains("password not set", true) ||
                raw.contains("not set", true) || raw.contains("没有密码", true) ||
                raw.contains("密码不存在", true) ->
                "这个账号还没有设置过密码：请用「验证码登录」进入，再到「我的 → 账号」点「设置密码」"
            else -> raw
        }
    }

    internal fun errMsg(code: Int, text: String): String {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        val msg = obj?.let { o ->
            listOf("message", "msg", "error_description", "error", "detail").firstNotNullOfOrNull { k ->
                (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            }
        }
        return when {
            !msg.isNullOrBlank() -> msg
            code == 401 -> "登录已过期，请重新登录"
            code > 0 -> "请求失败（HTTP $code）"
            else -> "网络异常，请检查网络后重试"
        }
    }


    // ---------- 学习数据整块同步（records/daily/favorites → 云端 states） ----------

    /** 上传本地学习数据 JSON（后台调用；失败静默，下次保存再推）。H5：走 tokenOrRefresh，token 过期自动续期 */
    fun pushState(stateJson: String): Boolean {
        val s = session ?: return false
        return runCatching {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("data", kotlinx.serialization.json.JsonPrimitive(stateJson))
            }.toString()
            val (code, _) = http("POST", "$ENDPOINT/.cloud/database/rest/states", body = body, token = tokenOrRefresh())
            code in 200..299
        }.getOrDefault(false)
    }

    /** 拉取云端学习数据；无数据返回 null。H5：走 tokenOrRefresh，token 过期自动续期 */
    fun pullState(): String? {
        val s = session ?: return null
        return runCatching {
            val (code, text) = http("GET", "$ENDPOINT/.cloud/database/rest/states", token = tokenOrRefresh())
            if (code !in 200..299) return@runCatching null
            val arr = json.parseToJsonElement(text).jsonArray
            val data = arr.firstOrNull()?.jsonObject?.get("data")?.jsonPrimitive?.contentOrNull
            data?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    // ---------- 个人资料（昵称 / 头像，云端 profiles 表） ----------

    data class Profile(val nickname: String = "", val avatar: String = "")

    /** 从 access_token 里取出 sub（= auth.uid()），不引第三方 JWT 库 */
    private fun jwtSub(token: String): String = runCatching {
        val part = token.split(".").getOrNull(1) ?: return@runCatching ""
        val raw = android.util.Base64.decode(
            part,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
        )
        val obj = json.parseToJsonElement(String(raw, StandardCharsets.UTF_8)).jsonObject
        obj["sub"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }.getOrDefault("")

    /** 读取本人资料；没有记录时返回空 Profile */
    fun fetchProfile(): Profile {
        val token = tokenOrRefresh()
        val uid = jwtSub(token)
        if (uid.isBlank()) return Profile()
        val q = URLEncoder.encode(uid, "UTF-8")
        val (code, text) = http(
            "GET",
            "$ENDPOINT/.cloud/database/rest/profiles?select=nickname,avatar&owner_id=eq.$q",
            token = token
        )
        if (code !in 200..299) throw Exception(errMsg(code, text))
        val arr = json.parseToJsonElement(text).jsonArray
        if (arr.isEmpty()) return Profile()
        val o = arr[0].jsonObject
        return Profile(
            nickname = o["nickname"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            avatar = o["avatar"]?.jsonPrimitive?.contentOrNull.orEmpty()
        )
    }

    /**
     * 保存本人资料（先尝试更新，无记录则新建）。
     * nickname 传 null 表示不改；avatar 传 null 表示不改，传 "" 表示清空头像。
     */
    fun saveProfile(nickname: String? = null, avatar: String? = null): Profile {
        val token = tokenOrRefresh()
        val uid = jwtSub(token)
        if (uid.isBlank()) throw AuthException("当前会话缺少用户 ID，请退出后重新登录")

        val parts = mutableListOf<String>()
        nickname?.let { parts += "\"nickname\":${jstr(it)}" }
        avatar?.let { parts += "\"avatar\":${jstr(it)}" }
        if (parts.isEmpty()) return fetchProfile()
        val body = parts.joinToString(",", "{", "}")

        val q = URLEncoder.encode(uid, "UTF-8")
        // 先探测是否已有记录：有则 PATCH，无则 POST（避免 update 影响 0 行的歧义）
        val probe = http(
            "GET",
            "$ENDPOINT/.cloud/database/rest/profiles?select=owner_id&owner_id=eq.$q",
            token = token
        )
        if (probe.first == 404) throw Exception("云端尚未创建 profiles 表，请先在控制台执行建表")
        if (probe.first !in 200..299) throw Exception(errMsg(probe.first, probe.second))
        val exists = runCatching {
            json.parseToJsonElement(probe.second).jsonArray.isNotEmpty()
        }.getOrDefault(false)

        val res = if (exists) {
            http("PATCH", "$ENDPOINT/.cloud/database/rest/profiles?owner_id=eq.$q",
                body = body, token = token)
        } else {
            val row = buildString {
                append("{\"owner_id\":").append(jstr(uid))
                append(",\"nickname\":").append(jstr(nickname.orEmpty()))
                append(",\"avatar\":").append(jstr(avatar.orEmpty()))
                append("}")
            }
            http("POST", "$ENDPOINT/.cloud/database/rest/profiles", body = row, token = token)
        }
        if (res.first !in 200..299) throw Exception(errMsg(res.first, res.second))
        return fetchProfile()
    }
}
