<p align="center">
  <img src="docs/images/readme-banner.png" alt="Luncher" width="100%">
</p>

<p align="center"><b>A lightweight and customizable Android TV launcher with an optional content feed.</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/APK-~310_KB-blue" alt="APK ~310 KB">
  <a href="https://f-droid.org/packages/com.luncher.launcher/"><img src="https://img.shields.io/f-droid/v/com.luncher.launcher?logo=fdroid" alt="F-Droid version"></a>
  <a href="https://github.com/CVasilakis/luncher/releases/latest"><img src="https://img.shields.io/github/v/release/CVasilakis/luncher?logo=github" alt="GitHub release"></a>
  <img src="https://img.shields.io/badge/Android_TV-5.1%2B-3DDC84?logo=android&logoColor=white" alt="Android TV 5.1+">
</p>

<p align="center">This fork exists solely to add the Watch Next API and Content Channels to upstream.</p>

<p align="center">It's made with privacy and performance in mind, to run smoothly even on old and weak Android TV devices, and still gives you plenty of customization options to shape it to your taste.</p>

<p align="center">Also available in: <a href="README.zh-CN.md">简体中文</a></p>

## Screenshots

| | |
|---|---|
| ![The home screen](docs/images/screenshots/home.png) | ![The Featured slideshow](docs/images/screenshots/featured.png) |
| Your apps over a custom wallpaper | Featured picks from Watch Next and app channels |
| ![Watch Next](docs/images/screenshots/watch-next.png) | ![App channels](docs/images/screenshots/channels.png) |
| Continue watching with playback progress | Channel recommendations with details for the focused item |
| ![A content card's menu](docs/images/screenshots/content-menu.png) | ![An app's menu](docs/images/screenshots/app-menu.png) |
| Hold OK to remove a recommendation from Luncher's list | Hold OK on an app for more options |
| ![The settings](docs/images/screenshots/settings.png) | ![The background editor](docs/images/screenshots/background.png) |
| Settings and optional TV content | Pick a wallpaper, and dim or blur it |

Screenshots show this fork with optional TV content enabled. Third-party app logos, posters and
wallpaper shown in them are not covered by Luncher's MIT license.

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

- [x] Optional Watch Next with source-app and content-type filters (Android 8.0+)
- [x] App content channels with individual channel toggles and custom ordering (Android 8.0+)
- [x] A Featured slideshow of Watch Next new releases and app channel picks, with app branding and details, above the app grid

**On the way**

- [ ] More appearance settings: tile size, spacing and much more
- [ ] Wi-Fi, VPN and notifications in the status bar
- [ ] Folders to group your apps
- [ ] Screensaver options
- [ ] Backup and import functionality for settings and the gallery
- [ ] Support batch import of community icon packs
- [ ] A lightweight animated background option (if possible)
- [ ] More exotic features, such as the CPU temperature (if possible)

Have an idea? Suggest it in the [issues](https://github.com/CVasilakis/luncher/issues). If it fits Luncher's [design principles](#design-principles), it has a good chance of joining the list above.

## Design principles

- **Instant startup** and **minimal memory usage**, with no background services.
- **Offline app grid:** no account or tracking service. Optional TV content can load posters from the publishing apps' image URLs.
- **No frameworks or dependencies:** just plain Kotlin.
- **No APP Specific Features:** no special support for any app, just a generic android APIs.

## Watch Next and app channels

The existing app grid stays in place. In **Settings → TV content**, allow access to TV listings,
then enable Watch Next, app channels, or both. Open **Watch Next apps** to choose among apps
that publish Watch Next content, or **Channels** to turn individual published channels on or off.
In Channels, press **Right** on a channel, then **Up/Down** to reorder it; **Left**, **OK** or
**Back** ends moving. These choices affect only Luncher. Watch Next also has Continue watching,
Next episode, New, and Watchlist filters, and shows playback progress when the app provides a
duration. Both features are off by default, and require Android 8.0 or newer with a compatible
TV listings provider.

Content cards use the app grid's image size and spacing, keeping the publisher's poster proportions,
including narrow portrait posters, without cropping them to landscape. Long titles scroll while
their card is focused. Channel headings identify the source app instead of repeating it under
every card. A two-line area below the channel row shows only the focused card's description and
clears when focus leaves, without moving the row.

Hold **OK** on a Watch Next or channel card and choose **Remove from list** to hide it. Luncher
remembers the removal locally; it does not change the source app's lists or TV listings. Matching
copies across that app's channels are hidden together, but a channel removal does not hide its
Watch Next copy. Removed items are also excluded from Featured. Removing a Continue watching
card does not make its show return as a channel recommendation in Featured while it remains in
enabled Watch Next content.

The Featured slideshow above the app grid shows Watch Next new releases while its **New**
filter is enabled, plus up to four picks from each enabled app channel. Channel picks exclude
content already in Watch Next; for a show, no other episode is featured while one is in Watch
Next. Channel picks also work with Watch Next off. Picks alternate between publishing apps:
the first item from each app, then the second, and so on. Each slide shows the publishing app's logo
and available details. Press **Up** from the first app row
to focus it, **Left/Right** to browse, and **OK** to open the shown content. **Down** returns to
the app you left; **Up** reaches settings. It advances every 10 seconds when not focused, without
taking focus from your apps. Artwork starts at the screen's top behind the clock and settings,
fading into your wallpaper at the left and underneath the app grid, fully transparent before
the TV's bottom margin.
The focus outline surrounds only the source branding and title, not the description. Nothing is
shown or reserved while the first poster and branding load in the background. The slideshow
respects the same source filters and hidden apps; its captions and artwork scroll away as you
move down to the content rows.

Only content the source apps publish and make readable can appear. This is not access to a
streaming service's whole catalog, and some apps publish nothing a third-party launcher can read.
Selecting a card opens its publishing app, which handles playback, sign-in and subscriptions.
Hiding an app also hides its published cards.

Posters load asynchronously for visible cards, with accessible local artwork or the app's image
as a placeholder. Missing, refused or failed artwork keeps that fallback. Remote image requests
disclose the device's IP address and the requested image URL to the image host. Luncher adds no
account, analytics or tracking service. Turning off both content features stops these requests;
the app grid and picture library still work offline. HTTPS and plain HTTP artwork are supported,
including images published by home media servers. HTTP is unencrypted: others on the network
may read or alter the picture and its URL, including any access parameters the publisher puts
in it. HTTPS certificate verification stays enabled, and HTTPS-to-HTTP redirects are refused.

TV listings access is requested only from the content settings. Being the default home app does
not itself grant it. Firmware that does not offer a working permission prompt may need an ADB
grant, if its provider supports the standard permission:

```bash
adb shell pm grant com.luncher.launcher android.permission.READ_TV_LISTINGS
```

For a debug build use `com.luncher.launcher.debug`. This grant does not expose private or
non-searchable listings, and cannot add a missing TV provider.

## Install

You can download Luncher from any of the sources below. Its builds are [reproducible](https://f-droid.org/en/docs/Reproducible_Builds/) and signed with my key, so all three sources offer the exact same app, and you can switch between them for updates without reinstalling.

<p align="center">
  <a href="https://f-droid.org/packages/com.luncher.launcher/"><img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/CVasilakis/luncher"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a>
  <a href="https://github.com/CVasilakis/luncher/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get it on GitHub" height="80"></a>
</p>

Once installed, Luncher shows up in your TV's list of apps. You can open it from there to try it out, but the Home button on the remote still takes you back to the TV's own launcher. The steps to make it your default home screen depend on the device. The guides below cover the two most common systems: Google TV, found on many smart TVs, projectors and streaming sticks, and Fire OS, found on Amazon's Fire TV devices. The newest Fire TV devices run Vega OS instead, which can't run Android apps, so Luncher doesn't work on them. Make sure you understand a command before you run it, and if you're unsure, feel free to ask in the [issues](https://github.com/CVasilakis/luncher/issues).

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

TV makers may replace it with their own, so check with the commands above. Disable the stock launcher so that Home opens Luncher:

```bash
adb shell pm disable-user --user 0 <package>
```

Then check that Home opens Luncher, with the `resolve-activity` command above. Some TVs have a fallback home screen that comes first once the stock launcher is disabled. If the command names another app, disable that one too. On some Google TV devices, it's the setup wizard's recovery screen:

```bash
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith/.RecoveryActivity
```

To undo it, run `adb shell pm enable` with each name you disabled. Don't uninstall Luncher while the stock launcher is disabled, or Home has nowhere to go.

</details>

<details>
<summary><b>Fire TV (Fire OS)</b></summary>

Connect to the Fire TV with adb: turn on ADB debugging in its developer options, then connect with `adb connect <Fire TV's IP address>`. Then install the APK you downloaded:

```bash
adb install luncher-vX.Y.Z.apk
```

On Fire OS, the simplest way to make Luncher your default home screen is Launcher Manager, an app made for exactly that:

- [Launcher Manager (for Fire OS)](https://xdaforums.com/t/app-firetv-noroot-launcher-manager-change-launcher-without-root.4176349/) (XDA Forums)

If Launcher Manager doesn't support your Fire OS version, there's currently an exploit that works on most Fire TV devices: it lets you unlock the bootloader, root your device and even downgrade it to an older Fire OS version. Look for the "UNLOCK" thread of your device in the forum below:

- [Fire TV Original Android Development](https://xdaforums.com/f/fire-tv-original-android-development.3083/) (XDA Forums)

</details>

## The story behind Luncher

Having recently acquired a second-hand 3rd gen Fire TV Stick, I was immediately impressed by it. This little device runs Android, can be powered from a typical USB port and has hardware acceleration for the H.265/H.264 video formats ([specs](https://developer.amazon.com/docs/device-specs/device-specifications-comparison-table.html)). So many possibilities, but what a bad home screen! I get why the default home screen is like that (ads everywhere, lagging, too many clicks to reach what you want). After all, every company wants to promote its products, and that's fair. But I wanted something more minimal and faster, so I started digging into the open source community for Android TV launcher alternatives.

I was surprised by the limited availability of open source options. Few launchers were still maintained, and most of the ones on GitHub don't make their source code available (they provide just the APK for download). Also, while many of them looked fancy, they were quite buggy, or kept features behind a paywall. A well-maintained list of the available Android TV launchers can be found [here](https://gist.github.com/denilsonsa/80cbb3a14b3bf63de75e6bf81c89ee05).

At that point I had two options: fork one of the existing open source launchers and try to improve it, or build a new one from the ground up. Forking would have meant substantial changes, with no guarantee that the result would end up close to what I wanted. So I went for the second option, wondering how difficult it could be. With a good knowledge of software architecture principles, a background in software engineering and, of course, some help from AI agents, it turned out to be quite easy, and I learned a lot along the way. So here we are. Most of the development time goes into designing and improving the project's software architecture, to make sure each feature is implemented in a simple and lightweight manner, and into automating the tests it needs. The project is currently a hobby that I plan to maintain for the long term. Enjoy!

## For developers

For how to build Luncher, how the code is organized and how it's tested, see [`docs/`](docs/README.md). If you're developing under WSL2, the [android-tv-wsl-dev-tools](https://github.com/CVasilakis/android-tv-wsl-dev-tools) scripts create, start and stop Android TV emulators from the command line, without the need for Android Studio. Development happens on the `beta` branch. Pull requests with new features and translations are welcome, targeting `beta`.

## License

Luncher is under the MIT License ([`LICENSE`](LICENSE)), except its icon and banner, the store listing's images, this page's banner and the archived launch screen's graphics, which are derived from Android Open Source Project artwork and are under the Apache License 2.0 ([`app/README.md`](app/README.md#license)). Space wallpaper credit: NASA, ESA, CSA, STScI.

## Star History

If Luncher gave your TV a second life, or you simply like it, consider leaving a star.

<a href="https://www.star-history.com/?repos=cvasilakis%2Fluncher&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&theme=dark&legend=top-left" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&legend=top-left" />
   <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=cvasilakis/luncher&type=date&legend=top-left" />
 </picture>
</a>
