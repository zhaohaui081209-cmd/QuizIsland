package com.island.quiz.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/**
 * Taste 设计令牌（v1.05 起）：
 * 规则源自 design-taste-frontend skill 的数据页法则——
 * 安静面板、对齐的数字、颜色只花在数据上、统一节奏。
 *
 * 用法：新 UI 一律引用这里的令牌，不要手写散落 magic number。
 */
object Taste {
    // 等距节奏（页面水平边距 20dp 全局已统一）
    val xs = 4.dp; val sm = 8.dp; val md = 14.dp; val lg = 20.dp; val xl = 28.dp

    // 字号层级：页标题 30 / 卡标题 18 / 正文 15 / 辅助 12 / 大数字 24
    val pageTitle = 30.sp
    val cardTitle = 18.sp
    val body = 15.sp
    val caption = 12.sp
    val figure = 24.sp

    /** 等宽数字样式：统计/百分比用，数字列严格对齐（taste: aligned figures） */
    val Tabular = TextStyle(fontFeatureSettings = "tnum")
}

/** 全局统一浮层动画：所有弹窗/面板进出共用同一时长与曲线（用户要求进出手感一致） */
object TasteMotion {
    const val IN = 260        // 进场 ms
    const val OUT = 240       // 退场 ms（与进场几乎等长，手感一致）
    val Ease = androidx.compose.animation.core.FastOutSlowInEasing
}
