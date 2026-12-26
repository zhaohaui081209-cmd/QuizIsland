# 刷题岛 v0.11 重构总结（iOS 26/27 液态玻璃概念版）

> 全量重构 UI 为液态玻璃风格，全部 13 项规范已完成并构建通过。
> APK：`D:\刷题岛\手机App\刷题岛-v0.11.apk`（2026-11-04 构建）
> 用电脑控制台「USB 一键更新」即可安装。

## 一、全局设计系统（[Glass.kt](app/src/main/java/com/island/quiz/ui/Glass.kt)）
- 设计 Tokens 统一定义：圆角卡片 24dp / 小按钮 16dp / 胶囊 999dp；玻璃描边 `rgba(255,255,255,0.15)`；外阴影 `0 8px 32px rgba(0,0,0,0.3)`（`GlassShadow`）；新增 AccentGold。
- GlassCard：新增**玻璃厚度内高光**（顶部受光 + 底部反光渐变，模拟 inset 阴影）+ 外阴影；按下 `scale 0.97` + 背景高光增强，松手 spring 恢复；全局触觉反馈。
- 状态栏：Light Content（白色图标）保持；边到边（`setDecorFitsSystemWindows(false)`），所有页面 statusBarsPadding/navigationBarsPadding 防遮挡。

## 二、全局反馈组件（[Feedback.kt](app/src/main/java/com/island/quiz/ui/Feedback.kt) 新建）
- **GlassToastHost**：全局液态玻璃 Toast（毛玻璃胶囊+高光边框），200ms 淡入淡出 + Y 轴位移，顶部悬浮自动消失。全 App 弹窗提示已全部替换。
- **GlassOverlayHost + OverlayBus**：应用内弹窗系统替代系统 Dialog——唤起时**底层内容重度虚化 blur(30px)** + 遮罩非纯黑；弹窗随键盘弹出**自动上移避让（imePadding）**（修复键盘遮挡输入框）。已接入：电脑配对、修改昵称、免责协议、删除题库确认、头像编辑器。
- **GlobalBusy**：全局 Loading 弹窗（玻璃卡片+旋转指示器），导入题库解析中显示。
- **Haptics**：触觉反馈统一工具（`hapticTick`/`hapticLong`），受**设置页总开关**控制（持久化）。
- **SkeletonCard**：微光扫过式骨架屏。
- **SwipeBackBox**：iOS 边缘右滑返回（右缘 32dp 跟手拖动，超 1/3 宽度返回否则弹回），全局所有详情页接入。

## 三、底部导航 Dock 重做（GlassDock）
- 持续液态玻璃底板：半透明深蓝渐变 + 高光描边 + 顶部内高光 + 大外阴影（不再是纯深色）。
- 4 个 Tab 图标全部 **Canvas 自绘统一细线风格**（铅笔/饼图/指南针/人像），不再混用 emoji。
- 选中态：微光晕背景 + 上浮 2dp + 缩放动效（spring）。
- 每次点击 Tab 触发短促轻震（Haptic 总开关可控）。
- 电脑配对弹窗已迁移至 Overlay 系统，不再存在悬浮图标与导航栏重叠。
- Tab 切换保持 fade+scale 顺滑过渡。

## 四、页面改造
### 做题页
- 卡片显示**总题量**（"总题量 N 题"），☆ 收藏置顶，长按弹出**删除确认弹窗**（玻璃 Overlay）。
- 导入题库：解析移到后台线程 + **解析中 Loading 弹窗**，成功/失败均有 Toast。
- 常驻提示文字改为**可收起 InfoBox**。
- 列表底部 contentPadding 140dp，防被 Dock 遮挡。

### 分析页
- "搜索题目"移出分段控制器，改为**右上角搜索 Icon**（展开搜索区）；分段控制器只留「按知识点/按题库」，切换带 Haptic。
- 空状态：简约插画（微光 Icon 底座）+ 引导文案 + 玻璃卡片包裹。
- 数据加载增加**骨架屏**。

### 发现页
- 错题本卡片左侧新增**同色系微光玻璃 Icon**（红色系 book）+ 右侧箭头。
- 暂无收藏空状态美化（金色星形插画 + 引导文案）。

### 我的页
- **头像自定义**：点头像选本地图片 → 全屏编辑器（双指缩放/拖动/圆形裁剪遮罩）→ 保存 512×512 头像；支持**恢复默认头像**；成功/失败 Toast。
- **长按头像或 ID 复制 ID**（Toast 反馈）。
- 无答题记录时「—」弱化显示，并提示"完成答题后自动计算正确率"。
- 学情报告/插件/设置全部带**微光 Icon + 右侧箭头**；插件 **置灰**，点击 Toast「功能即将上线」。

### 设置页（新增，SettingsScreen）
- 「我的」页新增设置入口跳转。
- **触觉震动反馈总开关**（全局关闭所有 Haptic，持久化）。
- 「联网更新」「接入 API（含免责协议）」从我的页迁移至此。

## 五、其他
- 错题本空状态美化；筛选 chips / 分段控制器 / 选项点击均带触觉反馈（总开关可控）。
- 版本文案更新为 **v0.11**。
- 构建通过（gradle assembleDebug），APK 已归档至 `D:\刷题岛\手机App\刷题岛-v0.11.apk`。

## 遗留说明
- 左下角"悬浮控制图标"经排查为系统级（vivo 原子岛/系统侧边栏），App 内无悬浮窗；配对弹窗迁移后 App 内已无遮挡源。
- 液态玻璃 backdrop 实时模糊在 Dock/Toast 上以半透明渐变+高光描边近似实现（Android 无 backdrop-filter API，全屏实时模糊仅用于弹窗底层 blur30，保证 144Hz 流畅）。

## v0.11a 追加修复（用户截图反馈）
- **Dock 内若隐若现的长方形**：Dock/菜单按钮的"玻璃厚度内高光"渐变 Box 用 matchParentSize 且位于 padding 之后，四角为直角未被圆角裁剪 → 透出直角长方形。已给 Dock 与 GlassMenuButton 的内高光层补 clip 圆角。
- **Tab 切换动画增强**：① Dock 选中图标瞬间弹性放大 1.35→1 回弹（spring）；② 页面切换由 fade+scale 改为按 Tab 顺序方向滑动（±1/6 屏）+ 淡入淡出，左右切换有方向感。
