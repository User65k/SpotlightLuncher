<p align="center">
  <img src="docs/images/readme-banner.png" alt="Luncher" width="100%">
</p>

<p align="center"><b>一款轻量、可自定义的 Android TV 桌面，可选择显示影视内容。</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/APK-~310_KB-blue" alt="APK ~310 KB">
  <a href="https://f-droid.org/packages/com.luncher.launcher/"><img src="https://img.shields.io/f-droid/v/com.luncher.launcher?logo=fdroid" alt="F-Droid version"></a>
  <a href="https://github.com/CVasilakis/luncher/releases/latest"><img src="https://img.shields.io/github/v/release/CVasilakis/luncher?logo=github" alt="GitHub release"></a>
  <img src="https://img.shields.io/badge/Android_TV-5.1%2B-3DDC84?logo=android&logoColor=white" alt="Android TV 5.1+">
</p>

<p align="center">Luncher 注重隐私和性能，即使在较老、性能较弱的 Android TV 设备上也能流畅运行，同时提供丰富的自定义选项，让你按自己的喜好调整桌面。</p>

<p align="center">其他语言版本：<a href="README.md">English</a></p>

## 截图

| | |
|---|---|
| ![主页](docs/images/screenshots/home.png) | ![精选轮播](docs/images/screenshots/featured.png) |
| 在自定义壁纸上显示应用 | 来自“接着看”和应用频道的精选推荐 |
| ![接着看](docs/images/screenshots/watch-next.png) | ![应用频道](docs/images/screenshots/channels.png) |
| 继续观看，并显示播放进度 | 频道推荐及当前聚焦内容的简介 |
| ![内容卡片菜单](docs/images/screenshots/content-menu.png) | ![应用菜单](docs/images/screenshots/app-menu.png) |
| 长按 OK，将推荐从 Luncher 的列表中移除 | 长按应用上的 OK 键，查看更多选项 |
| ![设置](docs/images/screenshots/settings.png) | ![背景编辑器](docs/images/screenshots/background.png) |
| 设置及可选的电视内容功能 | 选择背景图片，并调整明暗或模糊程度 |

截图展示启用了可选电视内容功能的此分支版本。其中的第三方应用标志、海报和壁纸不属于 Luncher 的 MIT 许可范围。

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

**计划中的功能**

- [ ] 更多外观设置，包括卡片大小、间距等
- [ ] 在状态栏显示 Wi-Fi、VPN 和通知
- [ ] 用文件夹整理应用
- [ ] 屏幕保护设置
- [ ] 备份和导入设置及图片库
- [ ] 支持批量导入社区图标包
- [ ] 轻量的动态背景（如可行）
- [ ] CPU 温度等更多功能（如可行）

有建议或想法，欢迎在 [Issues](https://github.com/CVasilakis/luncher/issues) 中提出。只要符合 Luncher 的[设计原则](#设计原则)，就有机会加入上面的计划。

## 设计原则

- **启动迅速、内存占用少**，不运行后台服务。
- **应用网格可离线使用**：无需账号，也不提供跟踪服务。可选的电视内容功能会从来源应用提供的网址加载海报。
- **不使用框架或依赖**，只使用 Kotlin。

## 接着看和应用频道

应用网格保持不变。在“设置 → 电视内容”中允许读取电视节目列表，然后启用“接着看”、应用频道或两者。在“接着看的应用”中选择实际发布内容的来源应用，在“频道”中分别启用或停用已发布的频道。在频道上按右键进入移动模式，按上/下键调整顺序，按左键、确定或返回结束移动。这些选择只影响 Luncher。“接着看”还可以按继续观看、下一集、新内容和观看清单筛选，并在来源应用提供时长时显示播放进度。两项功能默认关闭，需要 Android 8.0 及以上版本和兼容的电视内容提供程序。

内容卡片保留来源应用提供的海报比例，竖版海报保持窄幅，不会裁成横版。频道标题标明来源应用，不在每张卡片下重复显示。频道行下方的两行简介区只显示当前聚焦卡片的简介，焦点离开后清空，行的位置保持不变。

在“接着看”或频道卡片上长按 **OK**，选择“从列表中移除”，即可隐藏该内容。Luncher 会在本地记住移除操作，不会更改来源应用的列表或电视节目数据。同一应用各频道中匹配的副本会一并隐藏，但移除频道卡片不会隐藏它在“接着看”中的副本。已移除的条目也不会出现在精选中。移除“继续观看”卡片后，只要它仍属于已启用的“接着看”内容，该剧就不会以频道推荐的形式重新出现在精选中。

应用网格上方的精选轮播会显示“接着看”中已启用的“新内容”，以及每个已启用应用频道中最多四条推荐。频道推荐会排除“接着看”中已有的内容；如果其中已有某部剧的一集，该剧的其他集也不会被推荐。关闭“接着看”时，频道推荐仍可显示。轮播显示来源应用标志和可用详情。海报从屏幕顶部开始，位于时钟和设置按钮后方，左侧和底部平滑淡出以露出壁纸，并在电视底部安全边距之前完全透明。焦点轮廓只围住来源标志、名称和标题，不包含简介。首张海报及标志在后台加载完成前，轮播完全隐藏，也不占用空间。轮播遵循相同的来源筛选和隐藏应用设置；向下进入内容行时，文字和海报会随页面滚出屏幕。

只能显示来源应用发布并允许读取的内容，不能保证所有流媒体应用都会提供内容。选择卡片会打开发布它的应用，由该应用处理播放、登录和订阅。隐藏应用也会隐藏它发布的卡片。

可见卡片的海报在后台加载，加载期间显示可读取的本地图片或应用图片。图片不可读取或加载失败时保留占位图。远程图片请求会向图片服务器公开设备的 IP 地址和请求的图片网址。Luncher 不添加账号、分析或跟踪服务。关闭两项内容功能即可停止这些请求，应用网格和图片库仍可离线使用。支持 HTTPS 和明文 HTTP 图片，包括家庭媒体服务器发布的图片。HTTP 未加密，网络中的其他人可能读取或篡改图片及其网址，包括来源应用附加的访问参数。HTTPS 证书验证保持启用，并拒绝从 HTTPS 重定向到 HTTP。

仅在内容设置中请求读取电视节目列表的权限。设为默认桌面不会自动获得此权限。某些固件可能需要通过 ADB 授权，具体命令和限制见 [English README](README.md#watch-next-and-app-channels)。

## 安装

可以从以下任一来源下载 Luncher。构建[可复现](https://f-droid.org/en/docs/Reproducible_Builds/)，并由原作者的密钥签名，因此这三个来源提供的是同一个应用，可以切换下载来源更新，无需重新安装。

<p align="center">
  <a href="https://f-droid.org/packages/com.luncher.launcher/"><img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/CVasilakis/luncher"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a>
  <a href="https://github.com/CVasilakis/luncher/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get it on GitHub" height="80"></a>
</p>

安装后，Luncher 会出现在电视的应用列表中。你可以从列表中打开试用，但遥控器的主页键仍会返回电视原有的桌面。设为默认桌面的方法因设备而异。下面介绍两种常见系统：许多智能电视、投影仪和电视棒使用的 Google TV，以及亚马逊 Fire TV 设备使用的 Fire OS。最新的 Fire TV 设备改用了 Vega OS，无法运行 Android 应用，因此不支持 Luncher。运行命令前，请先理解它的作用；不确定时，可以在 [Issues](https://github.com/CVasilakis/luncher/issues) 中询问。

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

电视厂商可能替换默认桌面，因此请先用上面的命令确认。停用系统桌面，让主页键打开 Luncher：

```bash
adb shell pm disable-user --user 0 <package>
```

然后用上面的 `resolve-activity` 命令确认按主页键会打开 Luncher。有些电视带有备用桌面，停用系统桌面后会优先打开它。如果命令显示的是其他应用，也将其停用。在部分 Google TV 设备上，它是设置向导的恢复界面：

```bash
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith/.RecoveryActivity
```

要恢复，对每个停用过的名称运行 `adb shell pm enable`。系统桌面停用期间，请勿卸载 Luncher，否则主页键将没有可打开的桌面。

</details>

<details>
<summary><b>Fire TV（Fire OS）</b></summary>

先在 Fire TV 的开发者选项中开启 ADB 调试，再运行 `adb connect <Fire TV's IP address>` 连接设备。然后安装下载的 APK：

```bash
adb install luncher-vX.Y.Z.apk
```

在 Fire OS 上，将 Luncher 设为默认桌面最简单的方法是使用专门用于管理默认桌面的 Launcher Manager：

- [Launcher Manager（适用于 Fire OS）](https://xdaforums.com/t/app-firetv-noroot-launcher-manager-change-launcher-without-root.4176349/)（XDA 论坛）

如果 Launcher Manager 不支持你的 Fire OS 版本，目前还有一个适用于多数 Fire TV 设备的漏洞利用方法，可以解锁引导加载程序、获取 root 权限，甚至降级到较早的 Fire OS 版本。在下面的论坛中查找对应设备的“UNLOCK”帖子：

- [Fire TV 原生 Android 开发](https://xdaforums.com/f/fire-tv-original-android-development.3083/)（XDA 论坛）

</details>

## Luncher 的由来

以下为原作者自述。

最近买到一台二手第三代 Fire TV Stick 后，我很快就喜欢上了这个小设备。它运行 Android，普通 USB 接口就能供电，还支持 H.265/H.264 视频硬件解码（[规格](https://developer.amazon.com/docs/device-specs/device-specifications-comparison-table.html)）。能做的事情很多，桌面体验却很糟糕：广告到处都是，操作卡顿，想打开一个应用还要点好几次。我理解默认桌面为什么会这样，毕竟每家公司都想推广自己的产品，这也无可厚非。但我想要更简洁、更快的桌面，于是开始在开源社区寻找 Android TV 桌面的替代方案。

没想到，开源的选择相当有限。仍在维护的桌面应用很少，GitHub 上的大多数项目也不公开源代码，只提供 APK 下载。此外，不少应用虽然外观精致，却有很多问题，或者将部分功能设为付费。这里有一份维护得不错的 [Android TV 桌面应用列表](https://gist.github.com/denilsonsa/80cbb3a14b3bf63de75e6bf81c89ee05)。

当时我有两个选择：复刻现有的开源桌面并改进，或者从头开发一个。复刻需要大量修改，也无法保证最终接近我想要的样子。于是我选择了后者，也想看看这件事究竟有多难。凭借对软件架构原则的了解、软件工程经验，当然还有 AI 代理的一些帮助，实际做起来并不困难，我也从中学到了很多。Luncher 就这样诞生了。开发时间主要用于设计和改进软件架构，让每项功能都以简单、轻量的方式实现，以及为它们编写自动化测试。目前这是我的业余项目，我计划长期维护。希望你喜欢。

## 开发者说明

构建方法、代码组织和测试方式见 [`docs/`](docs/README.md)。如果使用 WSL2 开发，[android-tv-wsl-dev-tools](https://github.com/CVasilakis/android-tv-wsl-dev-tools) 提供了从命令行创建、启动和停止 Android TV 模拟器的脚本，无需 Android Studio。开发在 `beta` 分支上进行。欢迎提交新功能和翻译的 Pull Request，请以 `beta` 为目标分支。

## 许可协议

Luncher 使用 MIT 许可证（[`LICENSE`](LICENSE)）。图标和应用横幅、应用商店页面的图片、本页横幅，以及归档的启动画面素材除外：这些素材衍生自 Android 开源项目的作品，使用 Apache License 2.0（[`app/README.md`](app/README.md#license)）。太空背景图片来源：NASA、ESA、CSA、STScI。

## Star 历史

如果 Luncher 让你的电视重获新生，或者你只是喜欢它，欢迎点亮一颗星。

<a href="https://www.star-history.com/?repos=cvasilakis%2Fluncher&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&theme=dark&legend=top-left" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&legend=top-left" />
   <img alt="Star 历史图表" src="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&legend=top-left" />
 </picture>
</a>
