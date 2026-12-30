# IDM+（idm.internet.download.manager.plus）v15.2 反编译与 UI 交互分析报告

> 分析对象：`base.apk.1`（实为标准 ZIP/APK），16,463,767 字节  
> 分析工具：jadx-gui 1.5.7（内置 `jadx.cli.JadxCLI`）、apksigner 35.0.0、Python 3.13 / capstone / keystone、adb + Android 15 设备  
> 报告生成时间：2026-12-30

---

## 1. 样本概览

| 项目 | 值 |
|---|---|
| 包名 | `idm.internet.download.manager.plus` |
| 应用名称 | `IDM+`；浏览器组件名为 `IDM+ 浏览器` |
| 版本 | `versionName=15.2`，`versionCode=88888888` |
| 编译 / 目标 SDK | compileSdk 30 (Android 11)，minSdk 14，targetSdk 29 |
| 签名证书 | `CN=naws, OU=naws, O=naws, L=naws, ST=naws, C=qh`，SHA-256 `d8e1591e2d94412171ed3cd0308e8e1fe61e3faa65776cb17cfbc46a9de890a4`；签名块 `META-INF/DieHeart.*` |
| APK SHA-256 | `e7071db01fe4814f3dafd3cae058f60727651106d25addcc8eeccfda3b5c4d07` |
| 文件条目 | 2,000 个；`classes.dex` 3,952,648 B；`AndroidManifest.xml` 853,216 B（二进制 AXML，含超大 Intent Filter）；`resources.arsc` 1,028,896 B |
| 加固 | **360 加固保（Jiagu / VMP）**：`com.stub.StubApp` + `assets/libjiagu.so`、`assets/libjiagu_a64.so` + `com.qihoo.util.*` |
| 架构 | 仅 `lib/arm64-v8a/`（12 个 .so），纯 64 位 ARM 应用 |
| 上游来源 | 基于 **1DM+ / IDM+（apps2sd.info）**，内置 Lightning 浏览器内核，本次样本为第三方修改版（changelog 中署名 DieHeart） |

### 1.1 结论摘要

1. 这是一款**“多线程下载器 + BT 客户端 + 内置浏览器 + 广告过滤”**四合一应用。核心引擎大量依赖原生库：FFmpeg / MobileFFmpeg（音视频转换、HLS/MPD 合并）、libtorrent 1.2.11（BitTorrent / 磁力链接）、AndroidX WebView（浏览器）。
2. 应用包被 **360 加固 VMP** 保护：`classes.dex` 中只有 8 个壳类，真正的业务 DEX 加密追加在 `classes.dex` 尾部偏移 `0x5458`（3,931,056 字节），运行时由 `libjiagu_a64.so` 的 VMP 解释器（`interpreter_wrap_int64_t` / `DynCryptor`）解密并加载。
3. 因此 `jadx` 直接反编译只能得到壳代码；**应用清单、全部 410 个基础布局、42 个菜单、2,152 条字符串、33 个偏好/配置文件以及全部原生库均完整解出**，据此可以完整还原功能架构与 UI 交互设计。
4. 尝试在已连接的 x86_64 + Houdini（ARM64 翻译）Android 15 设备上动态脱壳：保留了原始签名的桥接方案成功加载了 `libjiagu_a64.so`，但 Houdini 在执行 VMP 动态生成的 ARM64 代码时触发 `SIGSEGV (SEGV_ACCERR, trying to execute non-executable memory)`，故未能在该环境取得解密后的业务 DEX。详见第 2.3 节。

---

## 2. 反编译与脱壳过程

### 2.1 静态反编译（成功）

```bash
# 复制并规范扩展名
cp base.apk.1 idm_analysis/base.apk
# 使用本机 jadx-gui 1.5.7 附带的 CLI 主类
"C:\Program Files\jadx-gui\runtime\bin\java.exe" -Xmx4g \
  -cp "C:\Program Files\jadx-gui\app\jadx-gui-1.5.7-all.jar" \
  jadx.cli.JadxCLI -j 6 -d out base.apk
```

结果：2,002 个文件，其中 Java 源码仅 9 个（含 `R.java`），说明主 DEX 被加固壳替换。

### 2.2 壳结构与 `classes.dex` 尾部载荷

`classes.dex` 头声明 `class_defs_size=8`，`map_list` 覆盖到偏移 `0x5458`；其后至文件末尾的 **3,931,056 字节**不属于任何 DEX 段：

```
偏移 0x5458 头部：71 68 00 01 | a5 fb 3b 00 | 57 04 00 00
                   magic/版本  | 载荷长度≈0x3BFBA5 | 标志/块数=0x457
随后：22 39 52 52 54 52 52 52 ...（高熵加密数据，含大量 0x52 重复模式）
```

`assets/libjiagu_a64.so`（835,000 B，ELF64 AArch64）导出 `JNI_OnLoad`，依赖 `uncompress`、`mprotect`、`dlopen`、`dl_iterate_phdr`，并包含 `DynCryptor`、`interpreter_wrap_*`、`ffi_call` 等 VMP 解释器符号；内部环境变量字符串包括 `JIAGU_APP_NAME`、`JIAGU_ENCRYPTED_DEX_NAME`、`JIAGU_HASH_FILE_NAME`。`JNI_OnLoad`（vaddr `0x88e0`）经 PLT 跳转至 `interpreter_wrap_int64_t`（`0x15170`），即业务初始化与解密逻辑被虚拟机化，静态还原成本极高。

### 2.3 动态脱壳尝试（受环境限制）

- 在 Android 15 x86_64 测试设备上，因 APK 仅含 `arm64-v8a` 原生库，PackageManager 将 `primaryCpuAbi` 设为 `arm64-v8a`，通过 Houdini 进行 ARM64 翻译执行。
- 通过二进制补丁 AXML 字符串池 + `RES_XML_RESOURCE_MAP`（把 `allowBackup` 的资源 ID `0x01010280` 改为 `debuggable` `0x0101000f`），成功获得 `run-as` 调试权限；再补丁 `com.qihoo.util.c.a()Z` 跳过缺失的 `libX86Bridge.so` 加载，验证了 `libjiagu_64.so` 的释放流程（`/data/user/0/<pkg>/.jiagu/`）。
- 为保持**原始签名不变**（避免 360 签名校验拦截），移除 APK Signing Block 后仅追加自制 `lib/arm64-v8a/libX86Bridge.so`（无 libc 依赖的 AArch64 ELF，使用 PC 相对寻址 + 原始系统调用，JNI_OnLoad 中 `clone` 出扫描线程轮询 `/proc/self/maps` 并按 `dex\n` + `endian_tag=0x12345678` dump DEX）。JNI_OnLoad 与 clone 均成功执行（Houdini 寄存器日志显示 `x0=0x10006`, `x8=0xdc`, `x16=0`），但 Houdini 在后续执行 VMP 动态代码时崩溃：
  `signal 11 (SIGSEGV), code 2 (SEGV_ACCERR), trying to execute non-executable memory, <anonymous>`。
- **结论**：该加固版本的 VMP 无法在 x86_64 + Houdini 环境下运行，需在真机 ARM64 环境（或自带 ARM 翻译且允许可执行 JIT 内存的 AOSP 模拟器）配合 Frida / 内存 dump 才能取得业务 DEX。

> 以下所有分析均基于**完整解出的清单、资源、原生库与壳代码**，并明确区分“直接证据”与“基于配置/命名的行为推断”。

---

## 3. 壳层核心代码解析（`com.stub.StubApp`）

### 3.1 `attachBaseContext()` 启动链

```java
// out/sources/com/stub/StubApp.java（节选，去混淆后）
protected final void attachBaseContext(Context context) {
    super.attachBaseContext(context);
    com.qihoo.util.c.b();                    // Android 9 隐藏 API 反射兼容处理
    d = context;
    if (a == null) a = this;
    if (b == null) {
        if (c.a()) {                         // 检测 x86 环境
            if (needX86Bridge) System.loadLibrary("X86Bridge");
        }
        String dir = context.getFilesDir().getParentFile().getCanonicalPath() + "/.jiagu";
        i = a(dir, is64Bit, isMips);         // 生成 so 文件名
        e = a(dir, false, false);            // libjiagu.so / libjiagu_64.so
        f = dir + "/" + e;  g = dir + "/" + i;  h = dir;
        c.a(context, "libjiagu.so",   dir, e);     // 从 assets 释放 32 位 SO
        c.a(context, "libjiagu_a64.so", dir, i);   // 从 assets 释放 64 位 SO
        System.load(dir + "/" + e);                // 加载并进入 JNI_OnLoad
    }
    interface5(a);                           // native：解密、加载真实 DEX
    b = a(context);                          // 加载 strEntryApplication 指定的真实 Application
    Method attach = Application.class.getDeclaredMethod("attach", Context.class);
    attach.invoke(b, context);
    interface8(b, context);
}
```

- `strEntryApplication = "entryRunApplication"`：真实 Application 类名由 `interface14()` 从字符串表动态取出，静态不可见。
- `getString2(int)` 通过 native `interface14(id)` 按需取回被加密的字符串并 intern 缓存。
- `StubApp` 声明了 **100+ 个 `n011*` / `interface*` native 方法**，构成 ART 层 hook/JNI 桥接接口（Activity、Location、AssetManager、DexFile 等）。
- `com.qihoo.util.c.a()` 通过 `Build.SUPPORTED_32_BIT_ABIS`、`/system/build.prop` 及 `/system/bin/ls` 的 ELF machine 字段（3=x86，62=x86_64）判断 x86 桥接需求；`a(String)` 为逐字符 XOR 0x10 的字符串解密（`q~tb...` → `android...`）。

---

## 4. 应用整体架构

```
┌──────────────────────────────────────────────────────────────────────┐
│ 入口层  com.stub.StubApp (360加固) → entryRunApplication(真实Application)│
├──────────────────────────────────────────────────────────────────────┤
│ UI 层                                                                │
│  · 下载主页 MainActivity / activity_main_idm (DrawerLayout+RecyclerView)│
│  · 浏览器 acr.browser.lightning.activity.MainActivity (标签/书签/隐身)  │
│  · 43 个 Activity：新建/批量下载、属性、计划任务、种子详情、设置、广告过滤│
├──────────────────────────────────────────────────────────────────────┤
│ 组件与后台层                                                         │
│  · UrlHandlerDownloader (全局 VIEW/SEND 捕获，4816 条 data 规则)      │
│  · DownloadService / MediaScannerService / TempFilesDeletionService   │
│  · CheckAppVersion / DownloadReceiver(开机自启) / 4 个 QS Tile Service │
│  · IDMFirebaseMessagingService / FileProvider / TrayContentProvider   │
├──────────────────────────────────────────────────────────────────────┤
│ 原生引擎层 (仅 arm64-v8a)                                            │
│  · libjlibtorrent-1.2.11.0.so (FrostWire jlibtorrent SWIG, 3254 符号) │
│  · libmobileffmpeg.so + libavcodec/avformat/avutil/avfilter/swscale... │
│  · libpl_droidsonroids_gif.so / libarchSupport.so                     │
└──────────────────────────────────────────────────────────────────────┘
```

### 4.1 清单组件统计（完整解码 `AndroidManifest.xml`）

| 类型 | 数量 | 归属 |
|---|---|---|
| Activity | 42（另有 1 个 activity-alias） | `idm.internet.download.manager` 22 个；`acr.browser.lightning.activity` 21 个 |
| Service | 13 | IDM 自有 9 个；Firebase / DataTransport 4 个 |
| BroadcastReceiver | 3 | `DownloadReceiver`（BOOT_COMPLETED 等）、Firebase IID、DataTransport |
| ContentProvider | 4 | `FileProvider`、`InitializationProvider`、`FirebaseInitProvider`、`TrayContentProvider` |
| 权限 | 20 | INTERNET、读写外存、SYSTEM_ALERT_WINDOW、REQUEST_INSTALL_PACKAGES、FOREGROUND_SERVICE、WAKE_LOCK、RECEIVE_BOOT_COMPLETED、CAMERA、RECORD_AUDIO、ACCESS_FINE_LOCATION 等 |

---

## 5. 核心功能模块分析（证据驱动）

### 5.1 HTTP / 多线程下载引擎

关键证据：`new_download.xml`、`download_row_new.xml`、`download_property.xml`、`pref_advanced.xml`、`pref_general.xml`、`pref_retry.xml`。

- **分段并发**：`idm_pref_download_part` 默认 **127** 线程（分段数），`idm_pref_download_count` 默认 **2** 个同时下载；新建下载对话框含 `sliderThreadNum`（显示“线程数：4”）、`sliderSpeed`（下载速度限制）、`sliderUpSpeed`（上传速度限制）。
- **断点续传与重试**：`download_property.xml` 含 `resume` 字段；`pref_retry.xml`：`idm_pref_retry=true`、`idm_pref_retry_count=999999`（0=无限）、`idm_pref_retry_interval=5s`；`always_retry_download`（服务器不可恢复错误仍重试）。
- **高级传输选项**：`referrer`（引用页）、`decryption_key` / `decryption_iv`（base64 解密密钥）、`User-Agent` 下拉、HTTP Basic 认证 `user`/`pass`/`savepassword`/`use4Subdomain`、`cbProxy`、`cbWifi`（仅 Wi-Fi）、`cbSequential`（顺序下载）、`cbAdvanceDownload`（预先下载）、`cbHidden`、`cbSdcard`、`cbUseWebpageTitle`；`idm_pref_timeout=60s`。
- **流媒体与转码**：`idm_convert_ts_files_ffmpeg=true`（将 TS 转 MP4 视频 / AAC 音频）、`idm_pref_use_phone_storage_for_multi_part_files`（m3u8 / MP-DASH 多片段文件）、`idm_pref_disable_subtitle_capture` / `idm_pref_download_subtitles_videos_folder`（字幕自动捕获）。对应原生库 FFmpeg 套件与 `libmobileffmpeg.so`（`com.arthenica.mobileffmpeg`）。
- **批量下载**：`new_download_batch.xml` 支持数字（`fromNumber=0` → `toNumber=100`, `digitsNumber=1`）与字母（`a`→`z`）通配符序列，URL 含 `*` 占位符实时预览，可忽略错误/重复链接、跳过服务器连接。
- **智能嗅探与捕获**：`idm_pref_smart_download` / `idm_pref_smart_download_all`（嗅探所有有效 URL）、`idm_pref_smart_download_exclude_extensions`；`UrlHandlerDownloader` 通过 **4816+ 条 MIME/host/scheme 规则**接管系统 VIEW/SEND 下载请求；`capture_download_requests_sent_to_1dm_free_versions` 可捕获其他应用发给 IDM/IDM Lite 的请求。
- **下载完成后自动化**（`pref_automation.xml`）：从列表移除链接、移动文件、n 天后删除链接、全部完成后关闭 Wi-Fi、所有任务结束后的应用行为、声音/振动/铃声提示（`pref_notification.xml`）。

### 5.2 BitTorrent 引擎

关键证据：`pref_torrent.xml`、`TorrentDetails`、`tab_torrent_*.xml`、`libjlibtorrent-1.2.11.0.so`。

- 基于 **libtorrent 1.2.11**（FrostWire jlibtorrent，SWIG JNI 导出 3,254 个 `Java_com_frostwire_jlibtorrent_swig_libtorrent_jni_*` 符号），覆盖 `add_torrent_params::parse_magnet_uri`、DHT/LSD/μTP/UPnP/NAT-PMP、peer/tracker/file_storage/alert 体系。
- 配置项：随机端口 / 自定义端口、`enable_dht`、`enable_lsd`、`enable_utp`、`enable_upnp`、`enable_nat_pmp`、`sequential_download`、`seed_finished_torrent`（做种）、`max_connection=500`、`max_peers=500`、`enable_ip_filtering`（.dat/.p2p）、`encrypt_incoming/outgoing_connection`、默认 Trackers、自动追加 Tracker、获取元数据。
- UI：`TorrentDetails` + 4 个标签页 —— `tab_torrent_status`（状态/速度/已下/已传/分享率/ETA/做种时间/可用性/分片）、`tab_torrent_files`（文件树与 `torrent_file_selection_dialog`）、`tab_torrent_peers`、`tab_torrent_trackers`；支持 `magnet:`、`application/x-bittorrent`、`.torrent` 文件。

### 5.3 内置浏览器（Lightning 派生）

关键证据：`acr.browser.lightning.activity.*`（21 个 Activity）、`preference_*.xml`、`assets/adblocker/*`。

- 主浏览器 `acr.browser.lightning.activity.MainActivity`，含 `APP_BROWSER`/`BROWSABLE`、隐身 `IncognitoActivity`、阅读模式 `ReadingActivity`、历史 `BrowserHistoryActivity`、站点设置、书签抽屉、标签页抽屉、页面源码 `activity_page_source`、页面资源列表 `activity_page_resource_list`。
- **广告过滤**：`assets/adblocker/js_resources.txt` 为 **uBlock Origin 风格 scriptlet 库**（`setTimeout-defuser`、`window.open-defuser`、`webrtc-if`、`noeval`、虚假 1x1/2x2 图片等），配合 hosts 管理、Ad 白名单、手动过滤器、Bad Filters 管理、Adblocker 源管理。
- **隐私**：第三方 Cookie 拦截、DNT、移除标识头、SSL 错误忽略开关、退出时清缓存/历史/Cookie/WebStorage、`SavedPasswords` 密码管理、`dialog_ssl_info`。
- **链接抓取（Grabber）**：`GrabberActivity` + `dialog_grabber` / `grabber_filter_dialog` 从当前页面提取媒体/下载链接，支持按扩展名过滤与批量勾选下载；`dialog_facebook_downloader`、`dialog_mega_login` / `dialog_mega_folder_downloader` 为站点专用下载辅助。
- **外观**：`bottom_address_bar`、`fullscreen`、`webview_dark_mode`、`shortcut_menu_strip`、`hand_mode_height_percentage=60`、地址栏左右滑切标签、`dialog_search_engine` + 搜索引擎图标（Google/Bing/Baidu/DuckDuckGo/Yahoo/Yandex/Brave/Startpage/Ecosia 等）。

### 5.4 后台服务与系统联动

| 组件 | 作用 |
|---|---|
| `DownloadService` | 下载任务前台服务（FOREGROUND_SERVICE + WAKE_LOCK + Wi-Fi Lock） |
| `MediaScannerService` | 下载完成后通知 MediaStore 扫描 |
| `TempFilesDeletionService` | 清理临时分片文件 |
| `CheckAppVersion` | 版本检查 |
| `DownloadReceiver` | 响应 `BOOT_COMPLETED`、`QUICKBOOT_POWERON` 恢复未完成任务 |
| `IDMTileServicePrimary/Secondary/Tertiary/Quaternary` | 4 个 Quick Settings 磁贴，对应 `IDMTileSettingsActivity` 自定义（新增下载、暂停全部、限速开关等） |
| `IDMFirebaseMessagingService` | Firebase 推送（版本/配置下发） |
| `ExitDownloadService` / `ExitAppUiAndDownloadService` | 通过 VIEW Intent 触发退出服务/UI |
| `NotificationOptOutActivity` | 按通知类型退订 |

---

## 6. UI 交互详细报告

### 6.1 主界面与导航

- `activity_main_idm.xml` 根容器为 `DrawerLayout`（`drawer_layout`），左侧 `navigation_drawer` 包含：
  - `navigation_list`（RecyclerView，动态分类导航，例如全部/运行中/已完成/已暂停/已失败/按文件类型）
  - `settings`（PTextView，进入 `IDMSettingsActivity`）
  - `nav_view_all`（全部下载）
  - `nav_upgrade`（“升级至 IDM+”，内购/Pro 入口）
- 下载列表 `download_list.xml`：根为 `SwipeRefreshLayout`（`swipe`，支持下拉刷新，可由 `idm_pref_disable_pull_refresh_download_list` 关闭）；包含 `ERecyclerView listView`、`noRecord`（“未找到相关记录”）、`tips`（提示）、`read_faqs`（常见问题）、`watch_tutorial`（观看教程）、`offer_vpnLL` / `hide_vpn_message`（VPN 推广可关闭）。
- 工具栏菜单 `main_menu_idm.xml`：`action_search`（SearchView 常驻）、`action_sort`（单选排序：日期降/升、名称降/升、大小降/升、自定义）、`action_open_browser`（打开浏览器）、`action_add_torrent`（添加种子）等。
- FAB 行为可配置：`idm_pref_show_browser_fab`（底部快速打开浏览器）、`idm_pref_swap_fabs_home`（交换浏览器与新建下载 FAB）、`fab_switch_idm`（浏览器内快速切回下载页）、`hsbblpa`（主页长按返回键打开浏览器）。

### 6.2 下载行与列表交互

`download_row_new.xml` 根为自定义 `ProgressView progressView`（进度条即整行背景，可显示多线程分段进度 `idm_pref_show_multi_part`）：

| 控件 ID | 类型 | 交互语义 |
|---|---|---|
| `icon` | EImageView | 文件类型图标；点击可切换选择状态（`sdrwiic` 控制点击进度条图标是选择行还是展开/折叠文件名） |
| `name` / `sizeInfo` | MyTextView | 文件名、大小/进度 |
| `status` / `eta` | MyTextView | 状态文本、剩余时间（`show_active_time_eta` 显示活动时间） |
| `action` | EImageView | 主操作：暂停/继续/重试/打开 |
| `more` | EImageView | 展开更多操作菜单（`menu/menu_download_row.xml`、`multi_row_download.xml`） |

行级操作包括：开始/暂停/取消/重试、打开/分享/复制下载链接、复制 torrent hash、更改下载位置、查看属性、加入计划任务、删除（含同时删除文件）、计算 MD5/SHA256。

### 6.3 新建下载对话框（核心交互）

`new_download.xml`（LinearLayout）字段与交互顺序：

1. **顶部**：`title`（下载文件）、`open_browser`（跳浏览器）、`secureUriLL`/`secureUri`（安全网址，过期时 `secureUriRefresh` 更新链接）、`errorMessage`。
2. **链接区**：`link`（MaterialEditText，hint=下载链接）、`linkCopy` / `linkStream` / `preview_audio_video`（音视频预览）/ `linkShare` / `edit_link`。
3. **认证与来源**：`decryption_key` + `decryption_iv`、`referrer`、`user` / `pass` / `savepassword` / `use4Subdomain`、`userAgent` 下拉。
4. **保存位置**：`location` + `fmDestBrowse`（文件选择器 `FolderPicker`）+ `fmDestRecent` + `cbSdcard`（外置 SD 卡）+ `cbUseWebpageTitle` + `select_torrent_files`（种子文件选择）+ `edit_trackers`。
5. **开关组**：`cbWifi`、`cbRetry`、`cbProxy`、`cbHidden`、`cbAdvanceDownload`、`cbSequential`、`cbDisableFileMove`、`cbAdvanceOption`（展开 `advanceSection`）。
6. **高级参数**：`category`、`sliderThreadNum`（线程数，默认 4）、`sliderSpeed` / `sliderUpSpeed`（上下行限速，默认 MAX）。
7. **跳过编辑器**：`idm_pref_skip_editor` + `seactioncond` 可在满足条件下跳过该对话框直接下载（`skip_editor_auto_start=true`）。

### 6.4 下载属性与计划任务

- `download_property.xml`：展示 `hash`、`name`、`page`、`url`、`path`、`resume`、`size`、`finished`、`speed`、`date_added`、`active_time`、`date_completed`；`additional_information_tl` 动态表格（最多 5 行）；`calculateMd5` / `calculateSha256` 按钮异步校验文件完整性。
- `scheduler.xml`（计划任务）：顶部提示需允许后台运行；`scheduler` 总开关；`start` / `stop` 时间段选择；`alarm_clock`（定时开关机）、`wifi` / `wifiOn` / `wifiOff`（按计划开关 Wi-Fi）、`custom_retry_count`、`notification` / `vibrate` / `sound` / `ringtone`；右下 `fab`（ic_action_save_dark）保存。另有 `scheduler_free` 精简布局。

### 6.5 BT 详情与浏览器 UI

- `activity_torrent_details.xml` + `fragment_torrent_details.xml` + `tab_strip` 四个页签：`tab_torrent_status` / `tab_torrent_files`（`tab_torrent_files_row`, `tab_torrent_files_row_up` 表示文件优先级）/`tab_torrent_peers` / `tab_torrent_trackers`；`torrent_file_selection_dialog.xml` 用于添加种子时勾选文件。
- 浏览器外壳 `toolbar_content.xml` / `toolbar_content_bottom.xml` / `toolbar_content_incognito.xml` / `toolbar_content_tablet.xml`：地址栏、标签抽屉、书签抽屉、快捷菜单条 `row_menu_strip_horizontal(_no_label)`；`bottomsheet_popup` / `bottomsheet_preview` 为长按链接/预览底部面板；`dialog_browser_multi_link_download` 展示 Grabber 捕获的多链接列表。

### 6.6 主题、浮窗与通知

- 主题：`idm_pref_theme`（0=浅色、暗色、黑色 AMOLED）、`activity_color_selection.xml` + `cpv_*` 颜色选择器、`download_theme_list.xml` / `downloaded_theme_row.xml`、`activity_custom_theme_preview` 通过 `idmtheme://` / `http(s)://apps2sd.info/theme/id/` 预览并导入自定义主题。
- 悬浮窗：`pref_overlay.xml` → `SYSTEM_ALERT_WINDOW` 权限，可配置窗口宽 75%、高 30%、字号 11、文字颜色 `#FFFFFF`、背景 `#CCF46C36`、进度条色 `#CC8CA638`、水平/垂直对齐与偏移（`overlay_notification.xml`）。
- 通知：`pref_notification.xml` 支持单独/合并通知、进度条、操作按钮、锁屏隐藏、息屏不显示单项进度、开始/错误/完成/全部完成的独立铃声与振动时长。

### 6.7 端到端交互时序（典型下载链路）

```
用户点击网页/其他 App 的下载链接
        │  VIEW(http/https/...4816条规则) 或 SEND
        ▼
UrlHandlerDownloader（智能嗅探 / 链接捕获）
        │  需编辑 → 启动 new_download.xml（Downloader 编辑页）
        │  跳过编辑器 → 直接投递 DownloadService
        ▼
DownloadService：HTTP 分段并发(默认最高127) / HLS·MPD 分片 / Torrent session
        │  状态变更 → 通知栏 / 悬浮窗 / QS Tile / DownloadReceiver
        │  完成后 → FFmpeg TS→MP4/AAC、MediaScannerService、自动化规则
        ▼
download_list / download_row_new 实时刷新，download_property 查看校验信息
```

---

## 7. 权限与风险提示

| 关注点 | 证据 | 说明 |
|---|---|---|
| 明文传输与用户证书信任 | `res/xml/network_security_config.xml`：`cleartextTrafficPermitted="true"`，`<certificates src="user"/>` | 允许 HTTP 明文与用户安装的 CA，便于代理调试，也降低中间人攻击门槛 |
| 悬浮窗 / 安装权限 | `SYSTEM_ALERT_WINDOW`、`REQUEST_INSTALL_PACKAGES` | 用于浮窗进度与主题/版本更新安装 |
| 广泛设备权限 | CAMERA、RECORD_AUDIO、ACCESS_FINE_LOCATION、PACKAGE_USAGE_STATS | 部分由 Lightning 浏览器与 Firebase 依赖引入，需在运行时核实用途 |
| 第三方修改版 | 签名 `CN=naws, C=qh` / `DieHeart`，changelog 含个人 QQ/捐赠链接，首页有“升级至 IDM+”与 VPN 推广 | 非官方原版包，存在二次打包与付费解锁诱导风险 |
| 加固与防分析 | 360 Jiagu VMP、`classes.dex` 尾部 3.93 MB 加密载荷、字符串加密、签名校验 | 静态审计主业务逻辑需先在 ARM64 环境脱壳 |

---

## 8. 产出文件与复现说明

| 文件 | 内容 |
|---|---|
| `idm_analysis/base.apk` | 原始 APK 副本（与 `base.apk.1` 字节一致） |
| `idm_analysis/out/sources/` | jadx 反编译的 9 个壳类 Java 源码（含 `StubApp.java`、`com/qihoo/util/*.java`） |
| `idm_analysis/out/resources/` | 完整 `AndroidManifest.xml`、`res/`（410 布局、42 菜单、33 xml、2152 字符串等）、`assets/`、`lib/` |
| `idm_analysis/manifest_components.txt` | 全量组件与 Intent Filter 摘要 |
| `idm_analysis/ui_layouts.txt` | 核心布局控件 ID 与中文字串映射 |
| `idm_analysis/preferences.txt` | 335 行设置项键名、标题、默认值 |
| `idm_analysis/build_bridge_v2.py` | 动态脱壳用 AArch64 内存扫描库生成器（实验记录） |

> 报告中所有类名、ID、字符串、数值均直接来自上述反编译产物；受 360 加固 VMP 限制，Java 业务方法体（如 `DownloadService` 内部算法）未能直接取得，相关描述均标注为基于布局、配置与原生符号的证据推断。
