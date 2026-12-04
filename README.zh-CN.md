# SpotlightLuncher

<p align="center">
  <img src="docs/images/readme-banner.png" alt="沿用上游 Luncher 的横幅" width="100%">
</p>

<p align="center"><b>一款轻量、可自定义的 Android TV 桌面，可选择显示影视内容。</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/APK-~310_KB-blue" alt="APK ~310 KB">
  <a href="https://github.com/User65k/SpotlightLuncher/releases/latest"><img src="https://img.shields.io/github/v/release/User65k/SpotlightLuncher?logo=github" alt="SpotlightLuncher release"></a>
  <img src="https://img.shields.io/badge/Android_TV-5.1%2B-3DDC84?logo=android&logoColor=white" alt="Android TV 5.1+">
</p>

<p align="center"><b>SpotlightLuncher</b> 是 <a href="https://github.com/CVasilakis/luncher">CVasilakis 开发的 Luncher</a> 的独立分支，在上游基础上加入收藏夹、“接着看”和应用内容频道。</p>

<p align="center">SpotlightLuncher 注重隐私和性能，即使在较老、性能较弱的 Android TV 设备上也能流畅运行，同时提供丰富的自定义选项，让你按自己的喜好调整桌面。</p>

<p align="center">其他语言版本：<a href="README.md">English</a></p>

上方横幅沿用上游 Luncher 的美术素材。本页的中文功能说明尚未完全同步，最新功能和操作说明请参阅[英文 README](README.md#features)。

## 截图

| | |
|---|---|
| ![主页](docs/images/screenshots/home.png) | ![精选轮播](docs/images/screenshots/featured.png) |
| 在自定义壁纸上显示应用 | 来自“接着看”和应用频道的精选推荐 |
| ![接着看](docs/images/screenshots/watch-next.png) | ![应用频道](docs/images/screenshots/channels.png) |
| 继续观看，并显示播放进度 | 频道推荐及当前聚焦内容的简介 |
| ![内容卡片菜单](docs/images/screenshots/content-menu.png) | ![应用菜单](docs/images/screenshots/app-menu.png) |
| 长按 OK，将推荐从 SpotlightLuncher 的列表中移除 | 长按应用上的 OK 键，查看更多选项 |
| ![设置](docs/images/screenshots/settings.png) | ![背景编辑器](docs/images/screenshots/background.png) |
| 设置及可选的电视内容功能 | 选择背景图片，并调整明暗或模糊程度 |

截图展示启用了可选电视内容功能的此分支版本。其中的第三方应用标志、海报和壁纸不属于 SpotlightLuncher 的 MIT 许可范围。

## 功能

- [x] 调整应用顺序
- [x] 隐藏不常用的应用
- [x] 调整应用的对齐方式（顶部、底部、左侧、右侧或居中）
- [x] 显示应用名称，并可重命名
- [x] 轻松查看应用详情
- [x] 自定义卡片形状，从方形到胶囊形
- [x] 使用自己的图片作为背景，并调整明暗或模糊程度
- [x] 为应用卡片设置自己的封面（支持透明）
- [x] 为菜单和设置选择强调色，以及深色或浅色主题
- [x] 可选的“接着看”，可按来源应用和内容类型筛选（Android 8.0 及以上）
- [x] 应用内容频道，可分别启用或停用每个频道，并自定义顺序（Android 8.0 及以上）
- [x] 后台加载“接着看”的新内容和应用频道推荐轮播，显示来源应用标志和可用详情

**上游计划中的功能（非本分支承诺）**

- [ ] 更多外观设置，包括卡片大小、间距等
- [ ] 在状态栏显示 Wi-Fi、VPN 和通知
- [ ] 用文件夹整理应用
- [ ] 屏幕保护设置
- [ ] 备份和导入设置及图片库
- [ ] 支持批量导入社区图标包
- [ ] 轻量的动态背景（如可行）
- [ ] CPU 温度等更多功能（如可行）

有建议或想法，欢迎在本分支的 [Issues](https://github.com/User65k/SpotlightLuncher/issues) 中提出。请参考 SpotlightLuncher 的[设计原则](#设计原则)；本分支的计划见[英文 README](README.md#features)。

## 设计原则

- **启动迅速、内存占用少**，不运行后台服务。
- **应用网格可离线使用**：无需账号，也不提供跟踪服务。可选的电视内容功能会从来源应用提供的网址加载海报。
- **不使用框架或依赖**，只使用 Kotlin。

详细操作和行为规范见开发文档中的[收藏夹和应用](feature/home/README.md#favorites-and-apps)及[可选内容行](feature/home/README.md#optional-content-rows)；ADB 授权命令和限制见[电视节目列表访问权限](feature/home/README.md#tv-listings-access)（英文）。

**电视内容与隐私：** “接着看”和应用频道默认关闭。启用后，远程图片请求会向图片服务器公开设备的 IP 地址和所请求的图片网址（URL）；HTTP 未加密。关闭这两项功能即可停止这些请求，应用网格和图片库仍可离线使用。

## 安装

请从本分支的 [GitHub Releases](https://github.com/User65k/SpotlightLuncher/releases/latest) 下载 SpotlightLuncher。APK 文件名仍为 `luncher-vX.Y.Z.apk`。

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/User65k/SpotlightLuncher"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get SpotlightLuncher on Obtainium" height="80"></a>
  <a href="https://github.com/User65k/SpotlightLuncher/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get SpotlightLuncher on GitHub" height="80"></a>
</p>

正式版的应用名称为 **SpotlightLuncher**，应用 ID 为 `io.github.user65k.spotlightluncher`；调试版的应用名称为 **SpotlightLuncher (debug)**，应用 ID 为 `io.github.user65k.spotlightluncher.debug`。

它们是独立的应用：正式版和调试版可相互共存，也可与上游 Luncher 或使用旧 ID `com.luncher.launcher`（调试版为 `com.luncher.launcher.debug`）的早期分支构建并排安装，不会覆盖更新这些应用。**Luncher 或旧 ID 构建的设置、收藏夹和图片库不会自动迁移。** 上游 Luncher 在 GitHub、F-Droid 或 Google Play 上的下载不能用于更新本分支。

安装后，SpotlightLuncher 会出现在电视的应用列表中。你可以从列表中打开试用，但遥控器的主页键仍会返回当前的默认桌面。设为默认桌面的方法因设备而异。如果同时安装了 Luncher 等其他桌面，请在桌面选择器或设备的默认应用设置中选择 **SpotlightLuncher**。下面介绍两种常见系统：许多智能电视、投影仪和电视棒使用的 Google TV，以及亚马逊 Fire TV 设备使用的 Fire OS。最新的 Fire TV 设备改用了 Vega OS，无法运行 Android 应用，因此不支持 SpotlightLuncher。运行命令前，请先理解它的作用；不确定时，可以在本分支的 [Issues](https://github.com/User65k/SpotlightLuncher/issues) 中询问。

<details>
<summary><b>Google TV</b></summary>

先在电视的开发者选项中开启 USB 或网络调试，再通过 adb 连接电视。使用网络连接时，运行 `adb connect <TV's IP address>`。然后安装下载的 APK：

```bash
adb install luncher-vX.Y.Z.apk
```

在电视原有桌面显示时，查看它属于哪个应用：

```bash
adb shell dumpsys window | grep mCurrentFocus
```

在 Android 7.0 及更新版本上，也可以在任意界面运行以下命令：

```bash
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Google 原版系统镜像中的默认桌面如下：

| 系统 | 默认桌面 |
|---|---|
| Android TV 5.1 至 7.1 | `com.google.android.leanbacklauncher` |
| Android TV 8.0 及更新版本 | `com.google.android.tvlauncher` |
| Google TV | `com.google.android.apps.tv.launcherx` |

电视厂商可能替换默认桌面，因此请先用上面的命令确认。停用系统桌面，让主页键打开 SpotlightLuncher：

```bash
adb shell pm disable-user --user 0 <package>
```

然后用上面的 `resolve-activity` 命令确认按主页键会打开 SpotlightLuncher。有些电视带有备用桌面，停用系统桌面后会优先打开它。如果命令显示的是其他应用，也将其停用。在部分 Google TV 设备上，它是设置向导的恢复界面：

```bash
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith/.RecoveryActivity
```

要恢复，对每个停用过的名称运行 `adb shell pm enable`。系统桌面停用期间，除非另有可用的桌面应用，否则请勿卸载 SpotlightLuncher，以免主页键没有可打开的桌面。

</details>

<details>
<summary><b>Fire TV（Fire OS）</b></summary>

先在 Fire TV 的开发者选项中开启 ADB 调试，再运行 `adb connect <Fire TV's IP address>` 连接设备。然后安装下载的 APK：

```bash
adb install luncher-vX.Y.Z.apk
```

在 Fire OS 上，将 SpotlightLuncher 设为默认桌面最简单的方法是使用专门用于管理默认桌面的 Launcher Manager：

- [Launcher Manager（适用于 Fire OS）](https://xdaforums.com/t/app-firetv-noroot-launcher-manager-change-launcher-without-root.4176349/)（XDA 论坛）

如果 Launcher Manager 不支持你的 Fire OS 版本，目前还有一个适用于多数 Fire TV 设备的漏洞利用方法，可以解锁引导加载程序、获取 root 权限，甚至降级到较早的 Fire OS 版本。在下面的论坛中查找对应设备的“UNLOCK”帖子：

- [Fire TV 原生 Android 开发](https://xdaforums.com/f/fire-tv-original-android-development.3083/)（XDA 论坛）

</details>

## Luncher 的由来

以下为[上游 Luncher 作者 CVasilakis](https://github.com/CVasilakis/luncher) 的自述，保留用于致谢，并非 SpotlightLuncher 分支的起源说明。

最近买到一台二手第三代 Fire TV Stick 后，我很快就喜欢上了这个小设备。它运行 Android，普通 USB 接口就能供电，还支持 H.265/H.264 视频硬件解码（[规格](https://developer.amazon.com/docs/device-specs/device-specifications-comparison-table.html)）。能做的事情很多，桌面体验却很糟糕：广告到处都是，操作卡顿，想打开一个应用还要点好几次。我理解默认桌面为什么会这样，毕竟每家公司都想推广自己的产品，这也无可厚非。但我想要更简洁、更快的桌面，于是开始在开源社区寻找 Android TV 桌面的替代方案。

没想到，开源的选择相当有限。仍在维护的桌面应用很少，GitHub 上的大多数项目也不公开源代码，只提供 APK 下载。此外，不少应用虽然外观精致，却有很多问题，或者将部分功能设为付费。这里有一份维护得不错的 [Android TV 桌面应用列表](https://gist.github.com/denilsonsa/80cbb3a14b3bf63de75e6bf81c89ee05)。

当时我有两个选择：复刻现有的开源桌面并改进，或者从头开发一个。复刻需要大量修改，也无法保证最终接近我想要的样子。于是我选择了后者，也想看看这件事究竟有多难。凭借对软件架构原则的了解、软件工程经验，当然还有 AI 代理的一些帮助，实际做起来并不困难，我也从中学到了很多。Luncher 就这样诞生了。开发时间主要用于设计和改进软件架构，让每项功能都以简单、轻量的方式实现，以及为它们编写自动化测试。目前这是我的业余项目，我计划长期维护。希望你喜欢。

## 开发者说明

构建方法、代码组织和测试方式见 [`docs/`](docs/README.md)。Kotlin 命名空间和类名保留上游名称；安装后的应用 ID 见[安装](#安装)。如果使用 WSL2 开发，[android-tv-wsl-dev-tools](https://github.com/CVasilakis/android-tv-wsl-dev-tools) 提供了从命令行创建、启动和停止 Android TV 模拟器的脚本，无需 Android Studio。开发在 `main` 分支上进行。欢迎提交新功能和翻译的 Pull Request，请以 `main` 为目标分支。

## 许可协议

SpotlightLuncher 及其上游 Luncher 使用 MIT 许可证（[`LICENSE`](LICENSE)）。图标和应用横幅、应用商店页面的图片、本页横幅，以及归档的启动画面素材除外：这些素材衍生自 Android 开源项目的作品，使用 Apache License 2.0（[`app/README.md`](app/README.md#license)）。太空背景图片来源：NASA、ESA、CSA、STScI。

## 上游 Luncher 的 Star 历史

如果你喜欢 SpotlightLuncher，欢迎为[本分支](https://github.com/User65k/SpotlightLuncher)点亮一颗星。下图保留上游 Luncher 的 Star 历史，以感谢原项目。

<a href="https://www.star-history.com/?repos=cvasilakis%2Fluncher&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&theme=dark&legend=top-left" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&legend=top-left" />
   <img alt="Star 历史图表" src="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&legend=top-left" />
 </picture>
</a>
