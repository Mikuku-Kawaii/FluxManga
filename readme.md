<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_launcher_portrait.png" width="104" height="104" alt="FluxManga 图标" />

# FluxManga · 流光漫匣

**想看的漫画，放进同一个书库。**

面向 Android 12+ 的双空间漫画阅读器 —— 聚合在线图源、自建 Komga 与本地 CBZ，采用 **Jetpack Compose + Rust** 构建。

<p>
  <a href="https://github.com/Mikuku-Kawaii/FluxManga/releases/latest"><img src="https://img.shields.io/github/v/release/Mikuku-Kawaii/FluxManga?style=flat-square&label=Release&color=4B8DFF" alt="Latest Release" /></a>
  <a href="https://github.com/Mikuku-Kawaii/FluxManga/releases"><img src="https://img.shields.io/github/downloads/Mikuku-Kawaii/FluxManga/total?style=flat-square&label=Downloads&color=3DDC84" alt="Downloads" /></a>
  <a href="https://github.com/Mikuku-Kawaii/FluxManga/stargazers"><img src="https://img.shields.io/github/stars/Mikuku-Kawaii/FluxManga?style=flat-square&label=Stars&color=F59E0B" alt="Stars" /></a>
  <a href="#下载与安装"><img src="https://img.shields.io/badge/Android-12%2B%20(API%2031)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 12+" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0--only-64748B?style=flat-square" alt="License GPL-3.0-only" /></a>
</p>

<p>
  <a href="https://github.com/Mikuku-Kawaii/FluxManga/releases/latest"><b>下载最新版</b></a> ·
  <a href="#核心亮点">核心亮点</a> ·
  <a href="#界面预览">界面预览</a> ·
  <a href="#支持的图源">支持图源</a> ·
  <a href="#快速上手">快速上手</a> ·
  <a href="#从源码构建">源码构建</a> ·
  <a href="https://github.com/Mikuku-Kawaii/FluxManga/issues">反馈问题</a>
</p>

</div>

---

## 核心亮点

| | |
| :--- | :--- |
| **多源聚合发现** | 首页汇聚图源推荐、最近更新与题材标签。聚合搜索支持「综合 / 最近更新」排序与单源筛选，各来源独立分页、独立重试。 |
| **全能漫画阅读器** | 支持左→右、右→左、上下逐页、连续条漫与宽屏双页模式；具备预解码、跨章节连读、音量键翻页、书签与阅读统计。 |
| **表里双空间隔离** | 表世界（雾蓝浅色）与里世界（暖炭橙暗色）分别保存书库、进度、账号与缓存；支持 SQLCipher 加密、防截屏保护与自动回表锁定。 |
| **液态玻璃界面** | 内置「液态玻璃」（可拖动水滴透镜与边缘折射）与无玻璃「纯净悬浮」双底栏样式，配合 Navigation 3 独立返回栈与跟手分页切换。 |
| **弹性网络与缓存** | 按图源配置「跟随系统 / 自动换线 / 绕过 VPN」，内置备用 API 与 CDN 切换。本地缓存优先展示，弱网失败保留旧内容。 |
| **安全签名更新** | 启动非阻断检查 GitHub Releases，支持断点续传与可选 BSDIFF40 差分，经 RSA 清单验签与哈希校验后由 Android 系统确认安装。 |

---

<a id="ui-reference-20261019"></a>

## 界面预览

<table align="center">
  <tr>
    <td align="center" valign="top">
      <img src="assets/readme/discovery-sfw.jpg" width="230" alt="表世界首页" /><br />
      <sub><b>首页 · 推荐与更新</b></sub>
    </td>
    <td align="center" valign="top">
      <img src="assets/readme/library-sfw.jpg" width="230" alt="表世界书库与继续阅读" /><br />
      <sub><b>书库 · 续读与收藏</b></sub>
    </td>
    <td align="center" valign="top">
      <img src="assets/readme/tags-sfw.jpg" width="230" alt="榜单与标签探索" /><br />
      <sub><b>标签 · 榜单与题材</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" valign="top">
      <img src="assets/readme/detail-sfw.jpg" width="230" alt="漫画详情与章节目录" /><br />
      <sub><b>详情 · 信息与目录</b></sub>
    </td>
    <td align="center" valign="top">
      <img src="assets/readme/sources-outer.jpg" width="230" alt="表世界图源管理" /><br />
      <sub><b>图源管理 · 表世界</b></sub>
    </td>
    <td align="center" valign="top">
      <img src="assets/readme/sources-inner.jpg" width="230" alt="里世界图源管理" /><br />
      <sub><b>图源管理 · 里世界</b></sub>
    </td>
  </tr>
</table>

<p align="center">
  <sub>截取自 Android 15（API 35）模拟器上的 v26.12.19 正式版（默认液态玻璃底栏，已裁去系统栏）；封面与作品仅作界面展示。</sub>
</p>

<details align="center">
<summary>查看更多：里世界暗色设置页</summary>
<br />
<img src="assets/readme/settings-inner.jpg" width="240" alt="里世界设置页" /><br />
<sub><b>设置 · 里世界暗色主题</b></sub>
</details>

---

## 支持的图源

| 空间 | 来源 | 核心能力 | 账号与使用边界 |
| :---: | :--- | :--- | :--- |
| 通用 | **本地 CBZ** | 归档校验、自然页序、封面与四模式阅读 | 导入后保存应用副本，原文件保留在原处 |
| 表世界 | **Komga** | 搜索、更新、标签、详情、章节与阅读 | 需自建服务器；支持 API Key / Basic / 网页会话及授权导入，无推荐接口 |
| 表世界 | **拷贝漫画** | 推荐、更新、搜索、标签、详情、阅读与云收藏导入 | 应用内网页登录；提供「首页一般向过滤」开关（默认开启） |
| 表世界 | **包子漫画** | 推荐、更新、分类、搜索、详情、阅读与书架导入 | 官网登录 / 验证后接回会话；书架导入范围以官网返回为准 |
| 表世界 | **瓜子漫画** | 热门推荐、更新、搜索、题材、阅读与下载 | 默认关闭；支持官网网页登录，书库导入待接入 |
| 表世界 | **快看漫画** | 热门推荐、新上架、搜索、题材与公开章节阅读 | 默认关闭；支持官网网页登录，受限/付费章节遵循原站权限 |
| 表世界 | **漫画柜** | 热门推荐、更新、搜索、题材、阅读与下载 | 默认关闭；支持用户名/邮箱密码登录，仅公开目录 |
| 里世界 | **JMComic** | 推荐、更新、关键词/编号搜索、切片还原与收藏导入 | API 与图片 CDN 自动选线换线，换线保留账号 |
| 里世界 | **PicACG** | 推荐合集、榜单、最新、分类、搜索、阅读与收藏导入 | 账号密码与密封 Token；支持可选加密自动重登 |
| 里世界 | **E-Hentai** | 搜索、原始标签、画廊阅读、评论、原图与收藏导入 | 支持论坛身份验证与用户自导中文标签词库 |
| 里世界 | **ExHentai** | 独立画廊访问、搜索、标签、原图与收藏导入 | 与 E-Hentai 独立核验权限、会话、收藏与缓存 |

> [!NOTE]
> - **新增公开源默认关闭**：瓜子、快看、漫画柜需在「设置 → 图源管理」按需开启，关闭后保留已有账号与书库。
> - **网络与站点差异**：部分图源可能受所在网络、代理或站点验证影响。官方 App、网站与本客户端使用的 API / CDN 线路可能不同，请按需配置设备网络。
> - **详细协议与字段说明**：见 [已接入图源说明](docs/release/supported-sources.md) 与 [已知限制](docs/release/known-limitations.md)。

---

## 功能详解

<details>
<summary><b>阅读器与预加载策略</b></summary>

- **多模式全屏阅读**：默认全屏，轻触呼出目录、书签与页码工具；支持左→右、右→左、上下逐页、连续条漫与宽屏双页。
- **智能预解码**：逐页/双页沿翻页方向预解码前方两屏、反向一屏；条漫预解码前方约三屏并保留一屏预热，快滑优先轻量预览。
- **跨章节连读**：普通在线图源可在当前话阅读期间准备下一话，弱网下在章末提供加载状态与重试；预读不会提前写入进度。
- **流量与配额保护**：提供按空间保存的「仅 Wi-Fi 整章预加载」开关。E-Hentai / ExHentai 联网预读限于当前页前后两页，遇配额或限流自动暂停。

</details>

<details>
<summary><b>书库、屏蔽规则与数据安全</b></summary>

- **整理与续读**：顶部「继续阅读」按最近阅读时间展示最多三本作品，支持网格 / 列表切换、状态筛选、排序、批量收藏及完整阅读记录。
- **本地屏蔽规则**：在「设置 → 图源管理 → 黑名单」按空间配置标签屏蔽与「标题关键词屏蔽」（默认关闭），仅对本地已有资料匹配，不逐本联网请求。
- **空间与隐私保护**：里世界数据与缓存加密保存，支持可选身份验证、后台遮挡与自动回表锁定。「设置 → 隐私」提供「允许里世界截图」开关（默认关闭，网页登录窗口始终防截屏）。
- **下载与备份**：表世界支持后台下载与通知；里世界下载仅在前台加密执行。提供加密备份与记录导出；移除书目、取消收藏、清理缓存与删除原文件彼此独立。
- **缓存预算**：封面与阅读解码缓存共享内存上限（最大堆 1/4，最高 128 MiB），临时缓存可在「存储与清理」中安全清理。

</details>

<details>
<summary><b>网络线路与账号管理</b></summary>

- **按图源网络线路**：所有在线图源支持「跟随系统 / 自动换线 / 绕过 VPN」三档设置。开启「自动换线」后，连接失败可在原请求期限内尝试备用 Android 网络（可能使用移动数据）；「绕过 VPN」直连需要系统与 VPN 允许。
- **内置浏览器密码管理**：可识别的账号密码表单在验证成功后支持加密保存至本机（按空间、图源与 HTTPS 站点隔离），不随书库备份导出，不与系统浏览器同步。
- **单向收藏导入**：从图源账号导入收藏或书架时支持去重、取消与续办，保留已有进度；这不是跨设备阅读进度云同步。

</details>

<details>
<summary><b>界面质感与动效选项</b></summary>

- **双底栏样式**：在「设置 → 外观与动效」可在默认「液态玻璃」与无玻璃「纯净悬浮」间切换，立即生效并表里共用。
- **克制的性能与动效**：漫画正文始终不模糊。提供「低效果」与「减少动画」选项，在大字号与窄屏场景下自适应排版并保留完整操作入口。

</details>

---

## 下载与安装

| 项目 | 说明 |
| :--- | :--- |
| **最新版本** | [**v26.12.19**](https://github.com/Mikuku-Kawaii/FluxManga/releases/latest)（`versionCode 53`）· [查看更新说明](release/notes/26.12.19.md) |
| **系统要求** | **Android 12 / API 31 及以上** |
| **架构支持** | 通用 APK，包含 `arm64-v8a` 与 `x86_64` |
| **升级说明** | 同签名正式版可直接覆盖升级，保留书库、账号与进度；签名冲突时请先核对安装包来源 |

应用启动时会非阻断检查更新（也可在「设置 → 关于与更新」手动检查）。发现兼容新版本后将在主页弹窗展示版本说明与大小；主动下载支持通知栏进度、暂停与断点续传，校验通过后由 Android 系统确认安装。详情见 [GitHub 更新与发布流程](docs/release/github-updates.md)。

---

## 快速上手

1. 从 [GitHub Releases](https://github.com/Mikuku-Kawaii/FluxManga/releases/latest) 下载并安装最新 APK。
2. 打开应用，在**首页**浏览推荐与最近更新，或通过**搜索 / 标签**发现作品。
3. 前往「**设置 → 图源管理**」按需开启默认关闭的图源、配置 Komga 服务器、登录账号或调整网络线路。
4. 在图源管理导入云端收藏 / 书架，或在**书库**导入本地 `.cbz` 文件。
5. 点击底部切换键即可进入**里世界**，分别配置专属书库、账号与隐私策略。

> [!TIP]
> 应用禁用了 Android 自动云备份。更换设备前，请主动使用应用内的备份与记录导出功能，并自行妥善保存本地漫画原文件。

---

## 技术栈与架构

```mermaid
flowchart LR
    UI["Jetpack Compose UI<br/>(Navigation 3 · Liquid Glass)"] --> VM["ViewModel / WorldSession<br/>(空间隔离 · 生命周期)"]
    VM --> Repo["Kotlin Repository<br/>(缓存调度 · 阅读与下载)"]
    Repo --> DB["Room + SQLCipher<br/>(加密本地存储)"]
    Repo --> Src["Kotlin 图源层<br/>(jsoup · WebKit 登录)"]
    Repo --> FFI["UniFFI 绑定"]
    FFI --> Rust["Rust Core<br/>(reqwest · tokio · ring)"]
```

| 层级 | 主要组件 |
| :--- | :--- |
| **Android / UI** | Kotlin `2.2.20` · Jetpack Compose BOM `2025.11.01` · Material 3 · Navigation 3 `1.0.1` |
| **数据与归档** | Room `2.8.4` · SQLCipher `4.9.0` · Zip4j `2.11.5` · Commons Compress `1.28.0` · jsoup `1.21.2` |
| **Rust 核心** | Rust `1.98.1` · UniFFI `0.29.4` · Tokio `1.48.0` · reqwest `0.12.28` (`rustls-tls`) · ring `0.17.14` |
| **构建工具** | Gradle `8.13` · AGP `8.13.0` · `compileSdk 36` · `minSdk 31` · Build Tools `35.0.0` · NDK `28.2.13676358` |

---

## 从源码构建

当前构建与 Rust 绑定脚本面向 **Windows x64**，需准备 JDK 17、MSVC C++ Build Tools、Android SDK 36、Build Tools `35.0.0`、NDK `28.2.13676358` 以及 Rust `1.98.1`。

```powershell
git clone https://github.com/Mikuku-Kawaii/FluxManga.git
cd FluxManga

rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked

.\gradlew.bat :app:assembleDebug
```

`preBuild` 会自动编译双 ABI Rust 动态库、生成 UniFFI Kotlin 绑定与开源许可资产。

<details>
<summary><b>签名发行与更多文档</b></summary>

- 详细构建、签名环境变量与保留数据安装说明：[构建与安装指南](docs/release/build-and-install.md)
- 自动更新清单签名与 GitHub 发布流程：[GitHub 更新与发布](docs/release/github-updates.md)
- 对应源码归档与已知限制：[源码归档](docs/release/source-archive.md) · [已知限制](docs/release/known-limitations.md)
- 自行签名的构建不能覆盖安装官方签名发行包；Fork 请使用独立签名与更新配置。

</details>

---

<a id="upstream-reuse"></a>

## 上游复用与致谢

本项目在固定提交与各自许可条件下，参考或适配了以下开源项目与组件的核心协议或算法（保留原始版权与修改声明，未整体嵌入其应用宿主）：

- **图源协议与解析**：[fumiama/copymanga](https://github.com/fumiama/copymanga) · [Keiyoushi/extensions-source](https://github.com/keiyoushi/extensions-source) · [skepsun/kototoro-parsers](https://github.com/skepsun/kototoro-parsers) · [niuhuan/pica-go](https://github.com/niuhuan/pica-go) · [xiaojieonly/Ehviewer_CN_SXJ](https://github.com/xiaojieonly/Ehviewer_CN_SXJ) · [JMComic-Crawler-Python](https://github.com/hect0x7/JMComic-Crawler-Python)
- **材质、更新与加密**：[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) · [FreeBSD bsdiff](https://github.com/freebsd/freebsd-src/tree/725a9f47324d42037db93c27ceb40d4956872f3e/usr.bin/bsdiff) · SQLCipher · Zip4j · Lucide 图标

完整固定版本、许可证文本与修改记录见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

---

## 免责声明与许可证

> [!IMPORTANT]
> FluxManga 仅是一款漫画阅读与管理工具，**不提供、托管或分发任何漫画内容、账号或服务镜像**。请遵守当地法律法规与相关站点的服务条款。提交 [Issue](https://github.com/Mikuku-Kawaii/FluxManga/issues) 时请附上应用版本、Android 版本、图源与复现步骤，**切勿上传密码、Token、Cookie 或私密内容**。

FluxManga 自有代码采用 **[GPL-3.0-only](LICENSE)** 协议开源。第三方代码、依赖与素材遵循各自原始许可，详见 [LICENSING.md](LICENSING.md) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

<div align="center">

<br />
<sub>Built with Jetpack Compose & Rust · <a href="https://github.com/Mikuku-Kawaii/FluxManga/releases">Releases</a> · <a href="https://github.com/Mikuku-Kawaii/FluxManga/issues">Issues</a> · <a href="LICENSE">GPL-3.0-only</a></sub>

</div>
