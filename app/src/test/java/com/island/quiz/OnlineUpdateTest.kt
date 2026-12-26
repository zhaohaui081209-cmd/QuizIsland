package com.island.quiz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OnlineUpdate 纯逻辑单元测试（不依赖 Android 框架）。
 * 覆盖：版本清单解析、版本号比较、APK 目录推导、双端点配置、分片列表解析。
 */
class OnlineUpdateTest {

    private fun manifest(
        vc: Int = 200,
        vname: String = "1.39",
        file: String = "app.apk",
        parts: String = "",
        size: Long = 27_000_000L,
        sha: String = "abc123",
        notes: String = "修复若干问题"
    ): String = """
        {"latest":{"versionCode":$vc,"versionName":"$vname","file":"$file",
          ${if (parts.isNotBlank()) "\"parts\":$parts," else ""} "size":$size,"sha256":"$sha","notes":"$notes"}}
    """.trimIndent()

    // ---------- parseManifest ----------

    @Test
    fun `parseManifest 解析完整更新信息`() {
        val info = OnlineUpdate.parseManifest(
            manifest(parts = """["a.part1","a.part2"]"""),
            currentVersionCode = 130,
            manifestUrl = "https://api.zhaohuai.top/apk/manifest.json"
        )!!
        assertEquals(200, info.versionCode)
        assertEquals("1.39", info.versionName)
        assertEquals("https://api.zhaohuai.top/apk/", info.base)
        assertEquals("app.apk", info.file)
        assertEquals(listOf("a.part1", "a.part2"), info.parts)
        assertEquals(27_000_000L, info.size)
        assertEquals("abc123", info.sha256)
        assertEquals("修复若干问题", info.notes)
    }

    @Test
    fun `parseManifest 无分片时 parts 为空表`() {
        val info = OnlineUpdate.parseManifest(manifest(), 130, "https://api.zhaohuai.top/apk/manifest.json")!!
        assertTrue(info.parts.isEmpty())
    }

    @Test
    fun `parseManifest 版本号不大于当前时返回 null`() {
        assertNull(OnlineUpdate.parseManifest(manifest(vc = 130), 130, "https://api.zhaohuai.top/apk/manifest.json"))
        assertNull(OnlineUpdate.parseManifest(manifest(vc = 100), 130, "https://api.zhaohuai.top/apk/manifest.json"))
    }

    @Test
    fun `parseManifest 缺 latest 字段抛格式异常`() {
        try {
            OnlineUpdate.parseManifest("""{"foo":1}""", 130, "https://api.zhaohuai.top/apk/manifest.json")
            throw AssertionError("应当抛出 ApiException")
        } catch (e: OnlineUpdate.ApiException) {
            assertEquals("版本清单格式异常", e.message)
        }
    }

    // ---------- apkBase ----------

    @Test
    fun `apkBase 由清单地址推导 APK 目录`() {
        assertEquals("https://api.zhaohuai.top/apk/", OnlineUpdate.apkBase("https://api.zhaohuai.top/apk/manifest.json"))
        assertEquals("https://zhaohuai.top/apk/", OnlineUpdate.apkBase("https://zhaohuai.top/apk/manifest.json"))
    }

    // ---------- 端点配置 ----------

    @Test
    fun `更新清单双端点主备顺序正确`() {
        assertEquals(
            listOf(
                "https://api.zhaohuai.top/apk/manifest.json",
                "https://zhaohuai.top/apk/manifest.json"
            ),
            OnlineUpdate.MANIFEST_URLS
        )
        assertEquals(Config.UPDATE_MANIFEST_URLS, OnlineUpdate.MANIFEST_URLS)
    }
}
