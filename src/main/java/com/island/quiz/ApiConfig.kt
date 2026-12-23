package com.island.quiz

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 上游 API 配置中心（唯一配置体系）。
 *
 * - 与设置页「接入 API」预留开关共用 quiz_settings 存储，键：
 *   apiBaseUrl / apiKey / apiModels / apiDefaultModel / apiTestedAt
 * - apiKey 仅保存在应用私有目录的 SharedPreferences，不写入代码、不打印日志；
 *   本应用为纯客户端（无后端代理），Key 保存在本机属于已知风险，设置页有明示。
 * - 模型列表：OpenAI 兼容接口。Base URL 以 /v1 结尾 → GET ${base}/models；
 *   否则 GET ${base}/v1/models，404 时自动换另一条路径重试一次。
 * - 所有失败均抛出带中文原因的 ApiException，绝不静默。
 */
object ApiConfig {

    class ApiException(message: String) : Exception(message)

    data class State(
        val baseUrl: String,
        val apiKey: String,
        val models: List<String>,
        val defaultModel: String
    )

    /**
     * 预设提供商：点一下自动填 Base URL + 默认模型（与控制台同一份清单）。
     * models = 官方文档里可直接用于 chat/completions 的代号，供快捷选择与失败回退；
     * 模型列表接口返回的目录里会混入不可直接调用的名字（如带 :free 后缀），不能照抄。
     */
    data class Provider(
        val id: String,
        val name: String,
        val baseUrl: String,
        val defaultModel: String,
        val models: List<String> = emptyList(),
        val freeModels: List<String> = emptyList(),
        /** 备用接口地址：主地址不可用时一键切换（中转/公益站常见） */
        val backupUrl: String = ""
    )

    val PROVIDERS = listOf(
        Provider(
            "openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini",
            listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini")
        ),
        Provider(
            "deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat",
            listOf("deepseek-chat", "deepseek-reasoner")
        ),
        Provider(
            "zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4.5",
            listOf("glm-4.5", "glm-4.5-air", "glm-4-flash"),
            freeModels = listOf("glm-4-flash")
        ),
        Provider(
            "moonshot", "Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k",
            listOf("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-128k")
        ),
        Provider(
            "qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus",
            listOf("qwen-plus", "qwen-turbo", "qwen-max")
        ),
        Provider(
            "siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct",
            listOf("Qwen/Qwen2.5-7B-Instruct", "deepseek-ai/DeepSeek-V3")
        ),

        // ============ 公益 / 中转聚合站（OpenAI 兼容，模型代号随站点浮动，建议先「拉取模型」） ============
        Provider(
            "charityapi", "肖恩AI", "https://speed11.toter.me", "gpt-4o-mini",
            listOf("gpt-4o-mini", "gpt-4o", "deepseek-chat", "glm-4.5"),
            backupUrl = "https://api.supxh.xin"
        ),
        Provider(
            "route77625", "77625路由站", "https://ty.77625.xyz/v1", "gpt-4o-mini",
            listOf("gpt-4o-mini", "gpt-4o", "deepseek-chat", "glm-4.5", "claude-3-5-sonnet")
        )
    )

    /** 按 Base URL 认出是哪家，返回它已知可用的模型代号（用于失败回退与快捷选择） */
    fun providerOf(baseUrl: String): Provider? {
        val u = baseUrl.trim().lowercase()
        if (u.isBlank()) return null
        return PROVIDERS.firstOrNull { u.contains(it.baseUrl.removePrefix("https://").lowercase()) }
            ?: PROVIDERS.firstOrNull { p ->
                val host = p.baseUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
                u.contains(host)
            }
    }

    fun fallbackModels(baseUrl: String): List<String> = providerOf(baseUrl)?.models.orEmpty()

    /** 该平台上官方标价 0 元的模型（免费档，仍受账户状态与并发限制约束） */
    fun freeModels(baseUrl: String): List<String> = providerOf(baseUrl)?.freeModels.orEmpty()

    /** 过滤模型列表：去掉不能直接用于 chat 的代号（含 : 后缀、纯日期快照等噪声） */
    fun sanitizeModels(list: List<String>): List<String> =
        list.map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains(':') && !it.contains(' ') }
            .distinct()

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("quiz_settings", Context.MODE_PRIVATE)

    fun load(ctx: Context): State {
        val p = prefs(ctx)
        return State(
            baseUrl = p.getString("apiBaseUrl", "").orEmpty(),
            apiKey = p.getString("apiKey", "").orEmpty(),
            models = runCatching {
                val arr = JSONArray(p.getString("apiModels", "[]"))
                List(arr.length()) { arr.optString(it) }
            }.getOrDefault(emptyList()),
            defaultModel = p.getString("apiDefaultModel", "").orEmpty()
        )
    }

    fun save(ctx: Context, s: State) {
        prefs(ctx).edit()
            .putString("apiBaseUrl", s.baseUrl.trim())
            .putString("apiKey", s.apiKey.trim())
            .putString("apiModels", JSONArray(s.models).toString())
            .putString("apiDefaultModel", s.defaultModel)
            .apply()
    }

    // ==================== 多 API 接入（多家服务商 + 自动切换） ====================

    /** 一家上游服务商的配置：可在设置里绑定多家，首选失败时自动切换下一家 */
    data class ApiProfile(
        val id: String,
        val label: String,
        val baseUrl: String,
        val apiKey: String,
        val model: String,
        val enabled: Boolean = true
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("label", label).put("baseUrl", baseUrl)
            .put("apiKey", apiKey).put("model", model).put("enabled", enabled)

        companion object {
            fun fromJson(o: JSONObject): ApiProfile? {
                val id = o.optString("id")
                val base = o.optString("baseUrl")
                if (id.isBlank() || base.isBlank()) return null
                return ApiProfile(
                    id = id,
                    label = o.optString("label").ifBlank { providerOf(base)?.name ?: "自定义" },
                    baseUrl = base,
                    apiKey = o.optString("apiKey"),
                    model = o.optString("model").ifBlank { providerOf(base)?.defaultModel ?: "" },
                    enabled = o.optBoolean("enabled", true)
                )
            }

            fun newId(): String = "p" + System.currentTimeMillis().toString(36) +
                    (1000..9999).random().toString(36)
        }
    }

    /** 读取全部服务商；首次调用把旧的单份配置迁移成一条 profile */
    fun loadProfiles(ctx: Context): List<ApiProfile> {
        migrateIfNeeded(ctx)
        val raw = prefs(ctx).getString("apiProfiles", "[]") ?: "[]"
        val out = mutableListOf<ApiProfile>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { ApiProfile.fromJson(it)?.let(out::add) }
            }
        }
        return out
    }

    /** 保存服务商列表，并把「当前生效」那家镜像回旧键，保证云端语音识别等旧调用不受影响 */
    fun saveProfiles(ctx: Context, profiles: List<ApiProfile>) {
        val arr = JSONArray()
        profiles.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("apiProfiles", arr.toString()).apply()
        val active = profiles.firstOrNull { it.id == activeProfileId(ctx) && it.enabled }
            ?: profiles.firstOrNull { it.enabled }
        if (active != null) mirrorLegacy(ctx, active)
    }

    fun activeProfileId(ctx: Context): String =
        prefs(ctx).getString("apiActiveId", "").orEmpty()

    fun setActiveProfile(ctx: Context, id: String) {
        prefs(ctx).edit().putString("apiActiveId", id).apply()
        loadProfiles(ctx).firstOrNull { it.id == id }?.let { mirrorLegacy(ctx, it) }
    }

    /** 自动切换总开关（默认开）：首选失败时按列表顺序尝试下一家已启用的服务商 */
    fun failoverEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean("apiFailover", true)

    fun setFailoverEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("apiFailover", on).apply()
    }

    /** 旧版只有一份配置：迁移成一条 profile，避免老用户升级后配置丢失 */
    private fun migrateIfNeeded(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("apiProfiles")) return
        val legacy = load(ctx)
        val list = if (legacy.baseUrl.isNotBlank()) {
            val prof = ApiProfile(
                id = ApiProfile.newId(),
                label = providerOf(legacy.baseUrl)?.name ?: "默认",
                baseUrl = legacy.baseUrl,
                apiKey = legacy.apiKey,
                model = legacy.defaultModel.ifBlank {
                    providerOf(legacy.baseUrl)?.defaultModel ?: "glm-4.5"
                },
                enabled = true
            )
            listOf(prof)
        } else emptyList()
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        p.edit()
            .putString("apiProfiles", arr.toString())
            .putString("apiActiveId", list.firstOrNull()?.id ?: "")
            .apply()
    }

    private fun mirrorLegacy(ctx: Context, p: ApiProfile) {
        val cur = load(ctx)
        save(ctx, State(p.baseUrl, p.apiKey, cur.models, p.model))
    }

    /** 测试连接并获取模型列表（网络请求在 IO 线程执行）。成功返回模型 id 列表。 */
    suspend fun fetchModels(baseUrl: String, apiKey: String): List<String> = withContext(Dispatchers.IO) {
        var base = baseUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://"))
            throw ApiException("Base URL 需以 http(s):// 开头")
        // 用户可能把 /models 也粘进来了，去掉后走标准拼接
        if (base.endsWith("/models")) base = base.removeSuffix("/models")
        if (apiKey.isBlank()) throw ApiException("请先填写 API Key")

        val endsWithV1 = base.endsWith("/v1")
        val primary = if (endsWithV1) "$base/models" else "$base/v1/models"
        val fallback = if (endsWithV1) "$base/v1/models" else "$base/models"

        val (code, text) = tryGet(primary, apiKey)
        when {
            code in 200..299 -> parseModels(text)
            code == 404 -> {
                // 换另一条路径再试一次
                val (c2, t2) = tryGet(fallback, apiKey)
                if (c2 in 200..299) parseModels(t2)
                else throw ApiException(httpError(c2, t2))
            }
            else -> throw ApiException(httpError(code, text))
        }
    }

    private fun httpError(code: Int, text: String): String {
        val looksLikeHtml = text.trimStart().startsWith("<")
        if (looksLikeHtml) {
            return "上游返回的是网页而不是接口数据（HTTP $code）：Base URL 填错了。" +
                    "请填兼容 OpenAI 的接口根地址，例如 https://open.bigmodel.cn/api/paas/v4"
        }
        val msg = runCatching {
            val o = JSONObject(text)
            listOf("message", "error", "detail")
                .mapNotNull { k -> o.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                .firstOrNull()
        }.getOrNull().orEmpty()
        return when {
            code == 401 || code == 403 -> "鉴权失败（HTTP $code）：API Key 不正确或无权限"
            code in 500..599 -> "上游服务异常（HTTP $code），稍后重试"
            code == -1 -> "网络连接失败：无法访问该地址（检查网络 / 域名 / CORS）"
            msg.isNotBlank() -> "请求失败（HTTP $code）：$msg"
            else -> "请求失败（HTTP $code）"
        }
    }

    /** 解析 OpenAI 兼容模型列表：{"data":[{"id":...}]} 或 {"models":[...]} 或裸数组 */
    private fun parseModels(text: String): List<String> {
        if (text.trimStart().startsWith("<")) {
            throw ApiException("上游返回网页而非 JSON：请确认 Base URL 是否为 OpenAI 兼容接口地址")
        }
        val ids = mutableListOf<String>()
        try {
            runCatching {
                val root = JSONArray(text) // 先按裸数组试
                for (i in 0 until root.length()) {
                    val el = root.optJSONObject(i)
                    if (el != null) el.optString("id").let { if (it.isNotBlank()) ids.add(it) }
                }
            }.onFailure {
                val o = JSONObject(text)
                val arr = o.optJSONArray("data") ?: o.optJSONArray("models")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val el = arr.optJSONObject(i)
                        val id = el?.optString("id") ?: arr.optString(i)
                        if (id.isNotBlank()) ids.add(id)
                    }
                }
            }
        } catch (e: Exception) {
            throw ApiException("返回内容无法解析为模型列表：$text".take(160))
        }
        val out = ids.distinct().sorted()
        if (out.isEmpty()) throw ApiException("上游未返回任何模型，请确认该地址兼容 OpenAI 接口")
        return out
    }

    private fun tryGet(url: String, apiKey: String): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 12_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            code to text
        } catch (e: Exception) {
            -1 to (e.message ?: "network error")
        } finally {
            conn?.disconnect()
        }
    }
}
