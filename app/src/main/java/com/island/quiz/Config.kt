package com.island.quiz

/**
 * 全局域名 / URL 常量集中配置。
 *
 * 收敛原则：所有硬编码的服务器地址只在此处出现一份，各业务文件引用这里的常量。
 * 改域名时只需改这一个文件。
 */
object Config {
    /** 自有服务器 API 根地址（云端题库中继、HLS 视频流、课程评论、更新清单都在这台） */
    const val API_BASE = "https://api.zhaohuai.top"

    /** 主站根地址（EdgeOne 链路镜像，主用 API 不稳时作备用端点） */
    const val SITE_BASE = "https://zhaohuai.top"

    /** 云端题库中继端点（CloudSync 的登录 / 同步 / 数据库直读） */
    /** 登录/同步走 EdgeOne 边缘代理 → 自有服务器（绕运营商对源站 TCP 重置） */
    const val SYNC_ENDPOINT = "https://zhaohuai.top/api/authproxy"

    /** 云端题库包默认下载地址（静态文件，带分享码） */
    const val BANK_PACK_URL = "$API_BASE/pack/pack.json.gz"

    /** 题库包下载地址候选（按序自动回退：边缘代理 → 静态 CDN → 服务器直连） */
    /** 题库包分片（与官网下载页同套路：CDN/服务器各一份，3 片断点续传拼接） */
    val PACK_PART_BASES = listOf(
        "$SITE_BASE/pack/",
        "$API_BASE/pack/"
    )
    val PACK_PARTS = listOf("pack.json.gz.part00", "pack.json.gz.part01", "pack.json.gz.part02")

    val BANK_PACK_URLS = listOf(
        "$API_BASE/pack/pack.json.gz",
        "$SITE_BASE/pack/pack.json.gz?v=5",
        "$SITE_BASE/api/authproxy/pack/pack.json.gz?v=5"
    )

    /** 题库配图分卷目录（manifest.json + img-00.zip…img-07.zip） */
    const val IMG_SHARDS_BASE = "$API_BASE/imgshards/"

    /** 课程视频 HLS 播放列表（主用：EdgeOne 代理线，全运营商可播） */
    const val COURSE_HLS_PRIMARY = "$SYNC_ENDPOINT/hls/shuxue1/idx.m3u8"

    /** 课程视频 HLS 播放列表（备用：API 域名直连） */
    const val COURSE_HLS_FALLBACK = "$API_BASE/hls/shuxue1/idx.m3u8"

    /** 课程评论拉取地址（GET，带课程参数） */
    const val COURSE_COMMENTS_GET = "$API_BASE/course/comments?course=shuxue1"

    /** 课程评论发布地址（POST） */
    const val COURSE_COMMENTS_POST = "$API_BASE/course/comments"

    /** 在线更新版本清单端点（双端点：主用自有服务器，备用 EdgeOne 镜像） */
    val UPDATE_MANIFEST_URLS = listOf(
        "$API_BASE/apk/manifest.json",
        "$SITE_BASE/apk/manifest.json"
    )
}
