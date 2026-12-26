package com.island.quiz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CloudSync 纯逻辑单元测试（不依赖 Android 框架）。
 * 覆盖：JSON 字符串转义、登录响应解析、错误信息提取、错误文案翻译、URL 常量拼接。
 */
class CloudSyncTest {

    // ---------- jstr：JSON 字符串转义 ----------

    @Test
    fun `jstr 转义反斜杠与双引号`() {
        assertEquals("\"a\\\\b\"", CloudSync.jstr("a\\b"))
        assertEquals("\"他说\\\"你好\\\"\"", CloudSync.jstr("他说\"你好\""))
    }

    @Test
    fun `jstr 处理换行与回车`() {
        assertEquals("\"a\\nb\"", CloudSync.jstr("a\nb"))
        assertEquals("\"ab\"", CloudSync.jstr("a\rb"))
    }

    // ---------- parseSession：登录响应解析 ----------

    @Test
    fun `parseSession 解析完整令牌与会话`() {
        val s = CloudSync.parseSession(
            """{"access_token":"at1","refresh_token":"rt1","expires_in":3600,"name":"小明"}"""
        )
        assertEquals("at1", s.accessToken)
        assertEquals("rt1", s.refreshToken)
        assertEquals("小明", s.account)
    }

    @Test
    fun `parseSession 无昵称时回退到 sub 再到默认文案`() {
        val s1 = CloudSync.parseSession("""{"access_token":"a","sub":"user123"}""")
        assertEquals("user123", s1.account)
        val s2 = CloudSync.parseSession("""{"access_token":"a"}""")
        assertEquals("已登录", s2.account)
    }

    @Test
    fun `parseSession 缺 access_token 抛 AuthException`() {
        try {
            CloudSync.parseSession("""{"refresh_token":"r"}""")
            throw AssertionError("应当抛出 AuthException")
        } catch (e: CloudSync.AuthException) {
            assertEquals("登录响应缺少令牌", e.message)
        }
    }

    @Test
    fun `parseSession expires_in 缺省为 3600 秒`() {
        val before = System.currentTimeMillis()
        val s = CloudSync.parseSession("""{"access_token":"a"}""")
        assertTrue(s.expiresAt in before + 3599_999L..System.currentTimeMillis() + 3600_001L)
    }

    // ---------- errMsg：错误信息提取 ----------

    @Test
    fun `errMsg 优先取 message 字段`() {
        assertEquals("验证码错误", CloudSync.errMsg(400, """{"message":"验证码错误"}"""))
        assertEquals("明细", CloudSync.errMsg(400, """{"detail":"明细"}"""))
    }

    @Test
    fun `errMsg 无 JSON 时按状态码兜底`() {
        assertEquals("登录已过期，请重新登录", CloudSync.errMsg(401, ""))
        assertEquals("请求失败（HTTP 503）", CloudSync.errMsg(503, "not-json"))
        assertEquals("网络异常，请检查网络后重试", CloudSync.errMsg(-1, ""))
    }

    // ---------- friendlyAuthError：错误文案翻译 ----------

    @Test
    fun `friendlyAuthError 翻译常见英文报错`() {
        assertTrue(
            CloudSync.friendlyAuthError("""{"error":"Token session is invalid"}""")
                .contains("验证码已过期")
        )
        assertTrue(
            CloudSync.friendlyAuthError("""{"msg":"Invalid login credentials"}""")
                .contains("邮箱或密码不正确")
        )
    }

    @Test
    fun `friendlyAuthError 未知报错原样返回`() {
        val raw = """{"message":"some unknown failure"}"""
        assertEquals("some unknown failure", CloudSync.friendlyAuthError(raw))
    }

    // ---------- Config URL 拼接核对 ----------

    @Test
    fun `同步端点指向中继路径`() {
        assertEquals("https://api.zhaohuai.top/relay", Config.SYNC_ENDPOINT)
        assertEquals("https://api.zhaohuai.top/relay", CloudSyncTestConfig.guard())
    }
}

/** 防止常量被误改的守卫（CloudSync.ENDPOINT 为 private，通过 Config 校验） */
private object CloudSyncTestConfig {
    fun guard(): String = Config.SYNC_ENDPOINT
}
