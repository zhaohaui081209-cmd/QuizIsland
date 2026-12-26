# 刷题岛（Quiz Island）

> 个人复习资料库 / 学习工具：刷题题库（三源题库 + 四模式 + 错题本）+ 课本章节阅读 + 抄写笔记 + 本地小说书架。
> 纯本地运行，不上传任何用户数据。当前版本 **v1.06**（2026-11-20）。

## 功能总览

| 模块 | 说明 |
|------|------|
| 课本 | 语文 6 章 / 数学 14 章 PDF 内置，横向翻页 + 书页翻动动画，自动保存阅读进度 |
| 题库 | 按章节刷题、错题本、待消灭错题、学情报告（天报/周报） |
| 抄写笔记 | 按考纲板块整理，可整本/分段复制，支持 ★ 标注重点与筛选 |
| 课外书架 | 3D 立体书架（仿轻小说文库），预装 10 本小说，支持导入自己的 PDF |
| 阅读报告 | 个人空间内查看阅读册数、累计页数、最常读书籍（立体小书展示） |
| 云端题库 | 控制台推卷（本地 WiFi），App 端拉取 |

## 文件夹结构（两个文件夹，缺一不可）

> ⚠️ Android 工程必须放在**纯英文路径**下（AGP 拒绝中文路径），因此源码与成品分开存放。

```
D:\ShuaTiDao\                ← 源码（英文路径，构建必须在此）
├── src\QuizIsland\          Android 工程（Kotlin + Jetpack Compose）
├── console\                 教师控制台（Python 源码）
├── brand\                   Logo / 图标
└── tools\                   封面生成等辅助脚本

D:\刷题岛\                   ← 成品与文档
├── 手机App\                  各版本 APK（v0.6 → v1.06 全量保留）
├── 控制台\                   控制台成品（exe + 配置）
├── 云端题库\                 云端题库页面
├── 题库\                     题库 JSON
├── 接手方案.md               早期交接文档（历史参考）
├── 00-先读我-项目上下文包-旧版1110.md  旧版上下文快照（历史参考）
├── README.md                 本文件（公告）
├── 开发文档.md               给 AI / 新开发者的技术文档 ★
└── 版本历史.md               v0.6 → v1.14 每个版本做了什么
```

## 安装

直接安装 `手机App\刷题岛-v1.14-分析页与发现页修复.apk`（正式签名，227MB；分析页整体掌握改版/环形进度 + 发现页收藏修复 + 果冻导航 + 筛选合并 + 收藏爆发 + 登录页动效 + 全部既有功能）。

## 构建

```
cd D:\ShuaTiDao\src\QuizIsland
D:\tools\gradle-8.7\bin\gradle.bat assembleRelease --no-daemon
```
产物在 `app\build\outputs\apk\release\app-release.apk`，用 `quizisland-release.jks` 正式签名。
SDK 路径见 `local.properties`。

## 拿到另一台电脑怎么办

**只想装 App 用**：把 `手机App/刷题岛-v1.06-游客登录修复.apk` 传到手机安装即可，
不需要电脑上的任何环境。

**要在新电脑上继续开发/构建**，需要额外准备三样（源码本身已完整，缺的只是构建环境）：

| 依赖 | 本机位置 | 新电脑方案 |
|------|----------|-----------|
| JDK 17 | `C://Program Files\Eclipse Adoptium\jdk-17...`（系统安装） | 安装 Temurin JDK 17 或整个目录拷过去并配 `JAVA_HOME` |
| Android SDK | `C://Users//ZhaoHuai//.cache//android//sdk` | 装 Android Studio 自动配，或拷 SDK 目录后修改 `src/QuizIsland/local.properties` 的 `sdk.dir` |
| Gradle 8.7 | `D://tools//gradle-8.7`（**在两个项目文件夹之外**） | 拷整个 `D://tools//gradle-8.7`，或安装任意 Gradle 8.7+ |

构建命令见上文。`local.properties` 里的 SDK 路径是本机绝对路径，换机后必须改。

**D 盘其他位置与本机的历史残留**（不属于项目，删除不影响）：`D://tools//`（Gradle/ffmpeg 工具链）、
`D://工作//...` 里的 `刷题岛-源码-v0.46.zip`、`quizisland_src/`（v0.46 旧快照）、`quizisland_wb/`（空）、
`sdk_probe/`、`quizisland-relay/`（调试页）等均为开发过程产物。

## 发版流程（硬性 SOP）

1. 改代码 → 2. `build.gradle.kts` 同时更新 `versionCode`（+1）与 `versionName`
   （**必须与 APK 文件名的版本号完全一致**）→ 3. `assembleRelease` 构建并确认
   `BUILD SUCCESSFUL` → 4. APK 只复制到 `刷题岛\手机App\`，命名 `刷题岛-vX.YY-说明.apk`
   → 5. 在 `版本历史.md` 追加该版本详细变更 → 6. 回归测试：书架点击/滑动、阅读器翻页/
   进度、阅读报告、笔记标注全部过一遍。
7. **构建产物核对**（防版本号错位）：用 aapt 检查 APK 内部版本：
   `aapt dump badging app-release.apk | findstr versionName` 必须等于文件名中的版本号。

## 交接

新开发者或 AI 请先读 **开发文档.md**，历史演进见 **版本历史.md**。
