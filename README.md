# Alembic · Download Workshop

> **A feature-rich Android download manager with an alchemy workshop theme.**

一款基于 Kotlin 的 Android 下载管理器。当前版本已完成真实下载引擎、断点续传、任务队列、链接接管与多页面 UI；炼金工坊（Alembic）主题为正在进行中的视觉改造方向。

---

## 功能概览

### 下载引擎
- 真实 HTTP 流式下载，64KB 缓冲区写入 `.part` 临时文件，完成后原子重命名
- 断点续传：`Range` / `If-Range`，正确处理 `206 / 200 / 416` 与未知 `Content-Length`
- 任务状态机：`PENDING / QUEUED / DOWNLOADING / PAUSED / COMPLETED / FAILED / CANCELLED`，与 WorkManager 执行状态分离
- 暂停（先落盘再退出）、继续、取消（清理临时文件）、重试、删除
- 任务级并发队列（默认 2，可配置）、唯一工作名防重复调度、进程被杀后恢复

### 界面与交互
- 底部导航四页：下载 / 添加 / 统计 / 设置，详情页独立进入
- 主页：分类筛选、排序、多选批量操作、总速度与数量统计、真实任务卡片（进度、速度、剩余时间）
- 添加下载：BottomSheet，URL 输入、文件名自动推断、真实大小探测
- 详情页：进度、实时/平均速度、剩余时间、可折叠高级信息（速度曲线）
- 统计页：累计/今日下载、平均/峰值速度、近 7 日每日下载量
- 设置页：最大并发任务数、仅 Wi-Fi、深浅色主题等

### 链接接管
- 剪贴板识别：进入前台一次性读取 HTTP/HTTPS URL，去重，无后台轮询
- 分享接管：`ACTION_SEND` / `text/plain`，支持从文本中提取 URL
- 下载确认弹窗：URL、文件名、真实探测大小、文件类型、保存位置

## 技术栈

| 类别 | 选型 |
|---|---|
| 语言 / UI | Kotlin · XML Views + ViewBinding（未使用 Compose） |
| 架构 | MVVM · Hilt · Coroutines / Flow |
| 数据 | Room · WorkManager（CoroutineWorker） |
| 网络 | OkHttp |
| 最低版本 | `minSdk 24` / `targetSdk 36` / Java 17 |

## 构建

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Debug APK 输出于 `app/build/outputs/apk/debug/app-debug.apk`。

## 目录结构

```text
app/src/main/java/    下载引擎、调度、Room、UI（Activity / Fragment / ViewModel）
app/src/main/res/     布局、矢量图标、主题与配色
doc/                  开发路线图、任务书、引擎设计说明、UI 原型参考
tools/                素材与资源处理脚本
```

## 界面预览

| 下载主页 | 下载详情 | 统计页 |
|---|---|---|
| ![主页](_ui_home.png) | ![详情](_ui_detail.png) | ![统计](_ui_stats.png) |

| 设置页 | 添加下载 | 链接确认 |
|---|---|---|
| ![设置](_ui_settings.png) | ![添加](_ui_add.png) | ![确认](_link_confirm.png) |

## 规划中：Alembic 炼金工坊主题

- 橡木深棕 / 羊皮纸 / 黄铜 / 青绿药液的设计 token 体系，逐步替换当前默认 Material 主题
- 羊皮纸卡片、黄铜管道进度条与药液填充、蜡封印章完成反馈
- 状态驱动动效：齿轮旋转、盖章、失败抖动，配合音效与触感反馈

详细设计见 [`doc/ui原型+交互参考`](doc/ui原型+交互参考) 与 [`开发汇报.md`](开发汇报.md)。

---

## English Summary

**Alembic-Download-Workshop** is a Kotlin-based Android download manager featuring a real streaming download engine with resumable transfers (`Range`/`If-Range`), a task state machine, configurable concurrent queue, WorkManager-backed persistence, clipboard/share link interception, and a multi-page XML Views UI (downloads, stats, settings, details). Built with MVVM, Hilt, Room, Coroutines/Flow, and OkHttp. An alchemy-workshop visual theme is being developed on top of the functional core.

> Note: This repository is currently private and no license has been added yet.
