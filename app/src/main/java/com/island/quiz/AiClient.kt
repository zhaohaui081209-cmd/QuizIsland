package com.island.quiz

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 学习搭档 / AI 助手共用的对话客户端。
 *
 * 三个关键行为：
 * 1. 走设置页已保存的 OpenAI 兼容配置（GLM、DeepSeek、Kimi 等同接口）。
 * 2. 路径自适应：base 以 /v1 结尾直接拼，否则先试 /v1 再回退直拼（智谱是 /paas/v4）。
 * 3. 型号自适应：模型列表接口返回的目录会混入不可直接调用的代号（如 glm-4.5-air:free），
 *    遇到「1211 模型不存在」时自动换该平台已知可用的代号重试，并把实际生效的模型回报给界面。
 */
object AiClient {

    class AiException(message: String) : Exception(message)
    private class ModelMissing(message: String) : Exception(message)
    private class RateLimited(message: String) : Exception(message)

    data class Msg(val role: String, val content: String) {
        fun toJson(): JSONObject = JSONObject().put("role", role).put("content", content)
    }

    /** text = 回答内容；model = 实际生效的模型代号；provider = 实际生效的服务商名（自动切换时会变） */
    data class Reply(val text: String, val model: String, val provider: String = "")

    data class Cfg(val baseUrl: String, val apiKey: String, val model: String) {
        val ready: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank()
    }

    fun load(ctx: Context): Cfg {
        // 多家配置里取「当前生效」那家；还没有任何 profile 时回退旧的单份配置
        val profiles = ApiConfig.loadProfiles(ctx)
        val active = profiles.firstOrNull { it.id == ApiConfig.activeProfileId(ctx) && it.enabled }
            ?: profiles.firstOrNull { it.enabled }
        if (active != null) {
            return Cfg(active.baseUrl, active.apiKey, active.model.ifBlank { "glm-4.5" })
        }
        val s = ApiConfig.load(ctx)
        return Cfg(
            baseUrl = s.baseUrl,
            apiKey = s.apiKey,
            model = s.defaultModel.ifBlank { "glm-4.5" }
        )
    }

    private const val SYSTEM =
        "你是刷题岛里的学习搭档岛灵。回答要口语、简洁、先给结论，" +
                "不要长篇大论；讲题时先说答案要点，再解释为什么；不确定的地方直接说不确定。"

    /**
     * 发一轮对话：支持多家服务商自动切换（参考 Codex++ 的多 API 故障转移）。
     * 先用「当前生效」那家，失败（额度/鉴权/网络/模型缺失）时按列表顺序自动换下一家已启用的，
     * 成功后把生效的服务商与模型写回，下次直接命中。关闭「自动切换」时只用首选。
     */
    suspend fun chat(ctx: Context, history: List<Msg>): Reply {
        val profiles = ApiConfig.loadProfiles(ctx).filter { it.enabled && it.apiKey.isNotBlank() }

        // 兼容：还没有任何 profile 时退回旧的单份配置
        if (profiles.isEmpty()) {
            val cfg = load(ctx)
            val reply = chatWith(cfg, history)
            if (reply.model != cfg.model) {
                runCatching {
                    val cur = ApiConfig.load(ctx)
                    ApiConfig.save(ctx, ApiConfig.State(cur.baseUrl, cur.apiKey, cur.models, reply.model))
                }
            }
            return reply
        }

        val failover = ApiConfig.failoverEnabled(ctx)
        // 当前生效的排最前，其余按列表顺序
        val ordered = profiles.sortedByDescending { it.id == ApiConfig.activeProfileId(ctx) }
        val errors = ArrayList<String>()
        for (p in ordered) {
            try {
                val r = chatWith(Cfg(p.baseUrl, p.apiKey, p.model.ifBlank { "glm-4.5" }), history)
                // 自愈：生效的服务商/模型写回，下次直接命中
                runCatching {
                    if (ApiConfig.activeProfileId(ctx) != p.id) ApiConfig.setActiveProfile(ctx, p.id)
                    if (r.model != p.model) {
                        val list = ApiConfig.loadProfiles(ctx).map {
                            if (it.id == p.id) it.copy(model = r.model) else it
                        }
                        ApiConfig.saveProfiles(ctx, list)
                    }
                }
                return Reply(r.text, r.model, p.label)
            } catch (e: Exception) {
                errors += "${p.label}：${e.message ?: "调用失败"}"
                if (!failover) break // 关闭自动切换时只用首选那一家
            }
        }
        throw AiException(
            if (errors.size <= 1) errors.firstOrNull() ?: "调用失败，请检查 API 配置"
            else "多家 API 都没成功：\n" + errors.joinToString("\n")
        )
    }

    /** 用指定配置直接发一轮对话（不读写存储），供 API 页「验证模型」使用 */
    suspend fun chatWith(cfg: Cfg, history: List<Msg>): Reply = withContext(Dispatchers.IO) {
        if (!cfg.ready) throw AiException("还没接入 API：去「我的 → 设置 → 接入 API」填好 Base URL 和 Key")

        var base = cfg.baseUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://"))
            throw AiException("Base URL 需以 http(s):// 开头")
        if (base.endsWith("/models")) base = base.removeSuffix("/models")
        if (base.endsWith("/chat/completions")) base = base.removeSuffix("/chat/completions")
        val urls = if (base.endsWith("/v1"))
            listOf("$base/chat/completions")
        else
            listOf("$base/v1/chat/completions", "$base/chat/completions")

        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", SYSTEM))
        history.filter { it.role == "user" || it.role == "assistant" }
            .takeLast(12).forEach { msgs.put(it.toJson()) }

        // 先试用户选的模型，再试该平台已知可用的代号
        val models = (listOf(cfg.model) + ApiConfig.fallbackModels(cfg.baseUrl))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        var modelError: String? = null
        var pathError: String? = null

        for (model in models) {
            val body = JSONObject()
                .put("model", model)
                .put("messages", msgs)
                .put("temperature", 0.6)
                .put("max_tokens", 900)
                .put("stream", false)
                .toString()
            for (url in urls) {
                var attempt = 0
                while (true) {
                try {
                    val answer = post(url, body, cfg.apiKey)
                    return@withContext Reply(answer, model)
                } catch (e: ModelMissing) {
                    modelError = e.message
                    break // 这个代号不行，换下一个模型
                } catch (e: RateLimited) {
                    if (attempt == 0) {
                        attempt++
                        delay(1200) // 频率限制：退避一秒再试一次
                        continue
                    }
                    throw AiException(e.message ?: "请求太频繁，稍后再试")
                } catch (e: AiException) {
                    val msg = e.message.orEmpty()
                    if (msg.startsWith("PATH_")) {
                        pathError = msg.removePrefix("PATH_")
                        break
                    }
                    throw e
                }
                }
            }
        }

        throw AiException(modelError ?: pathError ?: "没有可用的模型，请检查 Base URL 与模型代号")
    }

    private fun post(url: String, body: String, apiKey: String): String {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Accept", "application/json")
                doOutput = true
            }
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 404) throw AiException("PATH_接口路径不对（404），请检查 Base URL")
            if (code !in 200..299) {
                val biz = bizCodeOf(text)
                // 1211 模型不存在 / 1212 不支持该方法 / 1311 套餐未开放 → 换模型再试
                if (biz == 1211 || biz == 1212 || biz == 1311 ||
                    text.contains("模型不存在") || text.contains("model_not_found") ||
                    text.contains("does not exist")
                ) throw ModelMissing(quotaOrModelText(biz, code, text))
                if (code == 429) {
                    val msg = quotaText(biz, text)
                    if (biz == 1302 || biz == 1305) throw RateLimited(msg)
                    throw AiException(msg)
                }
                throw AiException(httpError(code, text))
            }
            return parseContent(text)
        } catch (e: Exception) {
            throw e
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseContent(text: String): String {
        if (text.trimStart().startsWith("<"))
            throw AiException("上游返回的是网页而不是接口数据，请检查 Base URL")
        val root = runCatching { JSONObject(text) }.getOrElse {
            throw AiException("返回内容不是 JSON：${text.take(120)}")
        }
        val choices = root.optJSONArray("choices")
            ?: throw AiException("返回里没有 choices：${text.take(160)}")
        val first = choices.optJSONObject(0)
            ?: throw AiException("返回内容为空，请重试")
        val msg = first.optJSONObject("message")
        val content = when (val c = msg?.opt("content")) {
            is String -> c
            is JSONArray -> {
                val sb = StringBuilder()
                for (i in 0 until c.length()) {
                    val part = c.optJSONObject(i)
                    if (part?.optString("type") == "text") sb.append(part.optString("text"))
                }
                sb.toString()
            }
            else -> first.optString("text")
        }
        if (content.isBlank()) throw AiException("模型返回了空内容，换个问法或稍后再试")
        return content.trim()
    }

    /** 智谱等厂商在响应体里带业务错误码，如 {"code":"1211","message":"模型不存在…"} */
    private fun bizCodeOf(text: String): Int = runCatching {
        val o = JSONObject(text)
        val raw = o.opt("code") ?: o.optJSONObject("error")?.opt("code")
        raw?.toString()?.toIntOrNull() ?: -1
    }.getOrDefault(-1)

    /** 429 细分：智谱把欠费、限流、额度上限都塞在 429 里，必须分开说 */
    private fun quotaText(biz: Int, text: String): String = when (biz) {
        1113 -> "账户已欠费（1113）：欠费状态下连免费模型也会被拒绝，去开放平台「财务/账单」结清欠费后再试"
        1302 -> "请求太频繁（1302）：已自动重试过一次，还被拒就等 10 秒再问"
        1305 -> "该模型当前访问量过大（1305）：稍后再试，或换个模型"
        1308 -> "已达到使用上限（1308）：额度会在下个周期重置，去控制台看剩余额度"
        1309 -> "GLM Coding Plan 套餐已到期（1309）：续订后恢复"
        1310 -> "已达每周/每月上限（1310）：等额度重置"
        1313 -> "触发了公平使用策略（1313）：降低请求频率"
        else -> "请求被拒（HTTP 429）：去开放平台确认余额、额度与模型权限"
    }

    private fun quotaOrModelText(biz: Int, code: Int, text: String): String = when (biz) {
        1311 -> "当前套餐没有开放这个模型（1311）：换一个模型或升级套餐"
        1212 -> "该模型不支持这种调用方式（1212）：换一个聊天模型"
        else -> httpError(code, text)
    }

    private fun httpError(code: Int, text: String): String {
        val biz = bizCodeOf(text)
        val msg = runCatching {
            val o = JSONObject(text)
            listOf("message", "error", "detail", "msg")
                .mapNotNull { k -> o.opt(k) }
                .joinToString(" ") { it.toString().take(140) }
        }.getOrDefault("")
        return when {
            biz == 1211 -> "模型代号不可用（1211）：服务器上找不到这个模型，换一个试试"
            biz == 1311 -> "当前套餐没有开放这个模型（1311），换一个或升级套餐"
            code == 401 || biz == 1000 || biz == 1001 -> "鉴权失败（HTTP $code）：API Key 不对或没权限"
            code == 403 -> "无权限访问（HTTP $code）：检查 Key 的权限或套餐"
            code == 429 -> "请求太频繁或额度用尽（HTTP $code）：稍等再试"
            code in 500..599 -> "上游服务异常（HTTP $code），稍后重试"
            biz == 1301 -> "内容被安全策略拦截（1301），换个说法"
            msg.isNotBlank() -> "请求失败（HTTP $code）：$msg"
            else -> "请求失败（HTTP $code）：${text.take(140)}"
        }
    }
}
