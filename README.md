# Gecko-Browser（中文汉化版）

> **中文说明**：本仓库是 [Basket5125/Gecko-Browser](https://github.com/Basket5125/Gecko-Browser) `gecko118` 分支（tag v0.8.0，GeckoView 118.0.20231009140911）的完整汉化版本。应用名「Gecko浏览器」，约 250 条界面文本全部译为简体中文并**作为默认语言**（无英文资源），无需任何设置即中文。上游许可 GPL-3.0，本汉化版沿用同一许可。
>
> 构建环境：Android Studio JBR 21 + Gradle 8.13+（已用 gradle-8.14.3 验证）；GeckoView 118 需从 `maven.mozilla.org` 解析，构建命令 `./gradlew :app:assembleDebug`。已在 Android 4.1 (API 16) x86 模拟器实测：界面全中文、可正常加载渲染必应/example.com 等网页。装机注意：若设备已有官方签名的旧版需先卸载；api16 下若页面黑屏，在应用数据目录 `files/` 放置空文件 `texture-view` 即可。

A lightweight Android web browser built on Mozilla's [GeckoView](https://mozilla.github.io/geckoview/),
made to run well on old phones (Android 4.0+, tested on a Galaxy S4 with Android 4.4) and to stay
usable on newer ones.

Fork of [ethanc8/Gecko-Browser](https://github.com/ethanc8/Gecko-Browser).

<p>
  <img src="docs/screenshots/browsing.png" width="270" alt="Browsing a Wikipedia article">
  <img src="docs/screenshots/menu.png" width="270" alt="Menu opened with the menu key">
</p>

## Features

- GeckoView 118 – the last release that still supports Android 4.x
- Tabs: full-screen tab switcher, optional "keep pages loaded in every tab" mode
- Bottom menu on the hardware menu key, history, bookmarks, downloads, share
- Light, dark and OLED (pure black) themes
- Address bar shows the domain; tap to edit the full address, with history and search suggestions
- **Lite mode** for slow devices, in three levels. Unneeded scripts, widgets and embeds never start
  downloading; Extra lite also loads news sites without scripts. *Menu → Load this site fully* turns
  it off for one site.
- **[Site rules](rules/README.md)** updated from this repository every 10 hours, plus your own blocks
- **Player** button: opens a page's video in the phone's own player or another app (MX Player,
  VLC…), with a local HTTPS proxy so old phones can play videos from modern sites
- Password manager, parental control, privacy options, notifications about new releases
- Ad and tracker blocking (Gecko's built-in lists)
- Private mode, auto-hiding address bar, long-press menu for links and images

## Download

Get the APK from [Releases](https://github.com/Basket5125/Gecko-Browser/releases):

| APK | For |
|---|---|
| `armeabi-v7a` | most older 32-bit phones (e.g. Galaxy S4; NEON is required) |
| `arm64-v8a` | most phones from 2016 on |
| `x86` / `x86_64` | emulators, x86 tablets |
| `universal` | any device (large) |

## Build

Requirements: JDK 17, Android SDK.

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/
./gradlew assembleRelease    # app/build/outputs/apk/release/
```

Release signing reads `keystore.properties` in the project root (git-ignored):

```properties
storeFile=/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file, release APKs are built unsigned.

## Changing the GeckoView version

1. Pick a version from Mozilla's Maven repository:
   <https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/>
   (for Nightly/Beta: `geckoview-nightly/` and `geckoview-beta/` in the same repository).
2. Edit `app/build.gradle`:

   ```groovy
   ext {
       geckoviewChannel = ""   // "-nightly" or "-beta" for those channels
       geckoviewVersion = "118.0.20231009140911"
   }
   ```

3. Update `versionName` to match, then build.

Minimum Android version by GeckoView release:

| GeckoView | Minimum Android | `minSdkVersion` |
|---|---|---|
| up to 118 | 4.0 | 14 |
| 119 – … | 5.0 | 21 |
| current (160+) | 8.0 | 26 |

Raise `minSdkVersion` in `app/build.gradle` when you move past 118. Newer GeckoView versions
may also need a newer `compileSdkVersion` and Android Gradle Plugin.

## License

[GPL-3.0](LICENSE). GeckoView is licensed under the [MPL-2.0](https://www.mozilla.org/MPL/2.0/).

IcsCompat (src/main/java/../icscompat & buildSrc/src/main/java/IcsCompatAsmFactory.java) is licensed under the MIT license.