# SpotlightLuncher

<p align="center">
  <img src="docs/images/readme-banner.png" alt="Inherited Luncher banner" width="100%">
</p>

<p align="center"><b>A lightweight and customizable Android TV launcher with an optional content feed.</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/APK-~370_KB-blue" alt="APK ~370 KB">
  <a href="https://github.com/User65k/SpotlightLuncher/releases/latest"><img src="https://img.shields.io/github/v/release/User65k/SpotlightLuncher?logo=github" alt="SpotlightLuncher release"></a>
  <img src="https://img.shields.io/badge/Android_TV-5.1%2B-3DDC84?logo=android&logoColor=white" alt="Android TV 5.1+">
</p>

<p align="center"><b>SpotlightLuncher</b> is an independent fork of <a href="https://github.com/CVasilakis/luncher">Luncher by CVasilakis</a>, adding favorites, Watch Next and app content channels.</p>

<p align="center">It's made with privacy and performance in mind, to run smoothly even on old and weak Android TV devices, and still gives you plenty of customization options to shape it to your taste.</p>

<p align="center">Also available in: <a href="README.zh-CN.md">简体中文</a></p>

The banner artwork above is inherited from Luncher.

## Screenshots

| | |
|---|---|
| ![The home screen](docs/images/screenshots/home.png) | ![The Featured slideshow](docs/images/screenshots/apps.png) |
| Featured picks from Watch Next and app channels | Your apps over a custom wallpaper |
| ![Watch Next](docs/images/screenshots/watch-next.png) | ![App channels](docs/images/screenshots/channels.png) |
| Continue watching with playback progress | Channel recommendations with details for the focused item |
| ![A content card's menu](docs/images/screenshots/content-menu.png) | ![An app's menu](docs/images/screenshots/home-menu.png) |
| Hold OK to remove a recommendation from SpotlightLuncher's list | Hold OK on an app for more options |
| ![The settings](docs/images/screenshots/settings.png) | ![The background editor](docs/images/screenshots/background.png) |
| Settings and optional TV content | Pick a wallpaper, and dim or blur it |

Screenshots show this fork with optional TV content enabled. Third-party app logos, posters and
wallpaper shown in them are not covered by SpotlightLuncher's MIT license.

## Features

- [x] Reorder your apps
- [x] Hide the apps you don't use
- [x] Change the apps' alignment (top / bottom / left / right / center)
- [x] Show the app names and rename them
- [x] Access app details easily
- [x] Customize the tile shape, from square to pill-shaped
- [x] Set your own pictures as wallpaper, with dim and blur options
- [x] Set your own custom banners for app tiles (transparency supported)
- [x] Pick an accent color and a dark or light theme for menus and settings

**This Fork**

- [x] Keep favorites in two independently ordered lines, with the full app grid one arrow away
- [x] Optional Watch Next with source-app and content-type filters (Android 8.0+)
- [x] App content channels with individual channel toggles and custom ordering (Android 8.0+)
- [x] A Featured slideshow of Watch Next new releases and app channel picks (Android 8.0+)

Detailed behavior for developers and agents: [home-screen specification](feature/home/README.md#the-home-screen).

**On the way**

- [ ] Keep up with upstream Luncher and merge new features and fixes
- [ ] Some kind of plugin system for streaming guides?

Have an idea? Suggest it in this fork's [issues](https://github.com/User65k/SpotlightLuncher/issues). If it fits SpotlightLuncher's [design principles](#design-principles), it has a good chance of joining the list above.

## Design principles

- **Instant startup** and **minimal memory usage**, with no background services.
- **Offline app grid:** no account, analytics or tracking service.
- **No frameworks or dependencies:** just plain Kotlin.
- **No APP Specific Features:** no special support for any app, just a generic android APIs.

**TV content and privacy:** Watch Next and app channels are off by default. When enabled,
remote artwork requests disclose your IP address and requested image URLs to image hosts;
plain HTTP is unencrypted. Turning both features off stops these requests; the app grid and
picture library work offline. See [artwork and privacy details](feature/home/README.md#artwork-and-privacy).

## Install

Download SpotlightLuncher from this fork's [GitHub releases](https://github.com/User65k/SpotlightLuncher/releases/latest). APK filenames remain `luncher-vX.Y.Z.apk`.

<p align="center">
  <a href="https://github.com/User65k/SpotlightLuncher/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get SpotlightLuncher on GitHub" height="80"></a>
</p>

Release builds appear as **SpotlightLuncher** and use application ID `io.github.user65k.spotlightluncher`. Debug builds appear as **SpotlightLuncher (debug)** and use `io.github.user65k.spotlightluncher.debug`.

These are separate apps: release and debug builds can be installed side by side with each other and alongside upstream Luncher or prior fork builds using the old `com.luncher.launcher` ID (`com.luncher.launcher.debug` for debug). They are not in-place updates for Luncher or old-ID builds, and **settings, favorites and the picture library are not migrated automatically** from those apps. Do not use upstream Luncher's GitHub, F-Droid or Google Play downloads as updates for this fork.

Once installed, SpotlightLuncher shows up in your TV's list of apps. You can open it from there to try it out, but the Home button on the remote still takes you back to your current default launcher. The steps to make it your default home screen depend on the device. If another launcher such as Luncher is also installed, choose **SpotlightLuncher** in the home-app chooser or your device's default-app settings. The guides below cover the two most common systems: Google TV, found on many smart TVs, projectors and streaming sticks, and Fire OS, found on Amazon's Fire TV devices. The newest Fire TV devices run Vega OS instead, which can't run Android apps, so SpotlightLuncher doesn't work on them. Make sure you understand a command before you run it, and if you're unsure, feel free to ask in this fork's [issues](https://github.com/User65k/SpotlightLuncher/issues).

<details>
<summary><b>Google TV</b></summary>

Connect to the TV with adb: turn on USB or network debugging in its developer options (over the network, connect with `adb connect <TV's IP address>`). Then install the APK you downloaded:

```bash
adb install luncher-vX.Y.Z.apk
```

With the TV's own home screen in front, see which app it is:

```bash
adb shell dumpsys window | grep mCurrentFocus
```

On Android 7.0 and newer, this also works from any screen:

```bash
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

On Google's own system images, the stock launcher is:

| System | Stock launcher |
|---|---|
| Android TV 5.1 to 7.1 | `com.google.android.leanbacklauncher` |
| Android TV 8.0 and newer | `com.google.android.tvlauncher` |
| Google TV | `com.google.android.apps.tv.launcherx` |

TV makers may replace it with their own, so check with the commands above. Disable the stock launcher so that Home opens SpotlightLuncher:

```bash
adb shell pm disable-user --user 0 <package>
```

Then check that Home opens SpotlightLuncher, with the `resolve-activity` command above. Some TVs have a fallback home screen that comes first once the stock launcher is disabled. If the command names another app, disable that one too. On some Google TV devices, it's the setup wizard's recovery screen:

```bash
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith/.RecoveryActivity
```

To undo it, run `adb shell pm enable` with each name you disabled. Don't uninstall SpotlightLuncher while the stock launcher is disabled unless another home app is available, or Home has nowhere to go.

</details>

<details>
<summary><b>Fire TV (Fire OS)</b></summary>

Connect to the Fire TV with adb: turn on ADB debugging in its developer options, then connect with `adb connect <Fire TV's IP address>`. Then install the APK you downloaded:

```bash
adb install luncher-vX.Y.Z.apk
```

On Fire OS, the simplest way to make SpotlightLuncher your default home screen is Launcher Manager, an app made for exactly that:

- [Launcher Manager (for Fire OS)](https://xdaforums.com/t/app-firetv-noroot-launcher-manager-change-launcher-without-root.4176349/) (XDA Forums)

If Launcher Manager doesn't support your Fire OS version, there's currently an exploit that works on most Fire TV devices: it lets you unlock the bootloader, root your device and even downgrade it to an older Fire OS version. Look for the "UNLOCK" thread of your device in the forum below:

- [Fire TV Original Android Development](https://xdaforums.com/f/fire-tv-original-android-development.3083/) (XDA Forums)

</details>

## The story behind this Fork

I ran [Clean Your Tv](https://cleanyour.tv/) on my Sonny TV and liked that the Ads where gone, but the included homescreen felt very basic.
I liked that the google homescreen had the content of my apps on it, so I wanted to bring it back.
Luncher felt like a good base to start from, since its code is clean, has tests and offers a lot of customization options.

## For developers

For how to build SpotlightLuncher, how the code is organized and how it's tested, see [`docs/`](docs/README.md). Kotlin namespaces and class names retain the upstream names; the installed application IDs are listed [above](#install). If you're developing under WSL2, the [android-tv-wsl-dev-tools](https://github.com/CVasilakis/android-tv-wsl-dev-tools) scripts create, start and stop Android TV emulators from the command line, without the need for Android Studio. Development happens on the `main` branch. Pull requests with new features and translations are welcome, targeting `main`.

## License

SpotlightLuncher and its upstream Luncher are under the MIT License ([`LICENSE`](LICENSE)), except the icon and banner, the store listing's images, this page's banner and the archived launch screen's graphics, which are derived from Android Open Source Project artwork and are under the Apache License 2.0 ([`app/README.md`](app/README.md#license)). Wallpaper credit: [Guang Cao/Getty Images](https://bingwallpaper.anerg.com/detail/us/AbrahamCanada).
