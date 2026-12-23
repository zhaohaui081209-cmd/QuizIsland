package com.island.quiz

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import androidx.core.app.NotificationCompat

/**
 * vivo 原子岛（原子通知）适配 —— 纯本地实现，无服务器。
 * 依据 vivo 开放平台《原子通知技术规范》：
 *   https://dev.vivo.com.cn/documentCenter/doc/896
 *
 * 在本地发通知并携带 notification.superx.* 扩展字段即可创建原子通知：
 * - 支持原子岛的机型（iQOO Neo 9 / OriginOS 5+）→ 状态栏显示为「原子岛胶囊」
 * - 不支持的机型 → 降级为普通胶囊 / 普通通知（showNotify=true）
 *
 * 注意：vivo 可能对 scene 场景有白名单管控，若岛上不显示即为未入白名单，
 * 需在 vivo 开放平台申请「原子通知」权限（企业开发者流程）。
 */
object AtomicIsland {
    private const val CHANNEL_ID = "quiz_island"
    private const val NOTIFY_ID = 1001
    private const val SCENE = "TAKEOUT" // 持续性进程场景（刷题进度同类型）

    private var seq = 0

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "刷题进度", NotificationManager.IMPORTANCE_LOW)
        ch.setSound(null, null)
        ch.enableVibration(false)
        nm.createNotificationChannel(ch)
    }

    /** 开始练习：创建原子通知（operation=0）——已下架（2026-12-22 用户决定），保留接口便于恢复 */
    fun start(context: Context, total: Int, title: String) {
        // no-op：通知栏刷题进度功能下架
    }

    /** 每答一题：更新原子通知（operation=1）。系统限频 10s/次，超频帧会被丢弃，无副作用 */
    fun update(context: Context, done: Int, total: Int, title: String) {
        // no-op：通知栏刷题进度功能下架
    }

    /** 结束练习：结束原子通知（operation=2），系统自动移除岛上胶囊 */
    fun end(context: Context, summary: String) {
        // no-op：通知栏刷题进度功能下架（练习结束时移除历史通知）
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFY_ID)
        }
    }

    private fun notify(context: Context, op: Int, done: Int, total: Int, title: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val icon = Icon.createWithResource(context, R.drawable.ic_island)
        val percent = if (total > 0) done * 100 / total else 0
        val label = when {
            op == 2 -> title
            total > 0 -> "已完成 $done / $total 题"
            else -> title
        }

        // 大卡基础信息区（通知中心/锁屏显示）
        val baseInfos = Bundle().apply {
            putCharSequence("notification.superx.baseInfos.title", "刷题岛 · $title")
            putCharSequence("notification.superx.baseInfos.content", label)
            putInt("notification.superx.baseInfos.subInfo", 5) // 辅助区展示进度
            putInt("notification.superx.baseInfos.subProgress", percent)
            putInt("notification.superx.baseInfos.subProgressColor", 0xFF7DD3FC.toInt())
            putInt("notification.superx.baseInfos.subProgressBgColor", 0x33FFFFFF)
            putInt("notification.superx.baseInfos.progressState", if (op == 2) 1 else 0)
        }

        // 原子岛模板（摄像头左侧：图标+进度文本；右侧：进度环动画）
        val island = Bundle().apply {
            putInt("island.superx.leftTemplate", 1) // 图片+文本
            putBundle("island.superx.leftInfo", Bundle().apply {
                putParcelable("island.superx.leftInfo.icon", icon)
                putCharSequence(
                    "island.superx.leftInfo.content",
                    if (total > 0 && op != 2) "$done/$total" else "刷题"
                )
            })
            putInt("island.superx.rightTemplate", 2) // 进度动画
            putBundle("island.superx.rightInfo", Bundle().apply {
                putInt("island.superx.rightInfo.progressValue", percent)
                putInt("island.superx.rightInfo.progressColor", 0xFF7DD3FC.toInt())
                putInt("island.superx.rightInfo.progressBgColor", 0x33FFFFFF)
                putInt("island.superx.rightInfo.progressState", if (op == 2) 1 else 0)
            })
            putInt("island.superx.islandClick", 1) // 点击岛跳转落地页
            putParcelable("island.superx.clickResp", pi)
        }

        // 普通胶囊（不支持原子岛的机型状态栏触点）
        val capsule = Bundle().apply {
            putInt("notification.superx.capsule.state", 1)
            putParcelable("notification.superx.capsule.icon", icon)
            putCharSequence("notification.superx.capsule.content", label)
        }

        val extras = Bundle().apply {
            putInt("notification.superx.operation", op) // 0创建 1更新 2结束
            putInt("notification.superx.template", 4)   // 基础模板
            putString("notification.superx.scene", SCENE)
            putBoolean("notification.superx.sound", false)
            putBoolean("notification.superx.showNotify", true) // 失败时降级普通通知
            putInt("notification.superx.changedRecord", seq)   // 递增，旧帧丢弃
            putInt("notification.superx.newNode", done)
            putBoolean("notification.superx.dismissWhenKill", true)
            putParcelable("notification.superx.clickResp", pi)
            putBundle("notification.superx.baseInfos", baseInfos)
            putBundle("notification.superx.infos", Bundle())
            putBundle("notification.superx.island", island)
            putBundle("notification.superx.capsule", capsule)
        }

        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_island)
            .setContentTitle("刷题岛 · $title")
            .setContentText(label)
            .setOngoing(op != 2)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .addExtras(extras)
            .build()
        nm.notify(NOTIFY_ID, n)
    }
}
