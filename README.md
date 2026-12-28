<p align="center">
  <img src="docs/images/logo.svg" width="140" alt="Senpu logo: a whirl of six blades from violet to ice blue">
</p>

<h1 align="center">Senpu</h1>

<p align="center"><b>旋風</b> · <i>whirlwind</i></p>

<p align="center">A nice Launcher for Android with a menu that unfolds from the corner like a fan.<br>No ads, no tracking, no internet permission.</p>

<p align="center">
  <a href="https://github.com/CS1o/Senpu/releases/latest"><img src="docs/images/badge_github.png" height="48" alt="Get it on GitHub"></a>
  &nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.cs1o.senpu%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FCS1o%2FSenpu%22%2C%22author%22%3A%22CS1o%22%2C%22name%22%3A%22Senpu%22%7D"><img src="docs/images/badge_obtainium.png" height="48" alt="Get it on Obtainium"></a>
</p>

---

> **Made with AI.** The code, the texts and the logo were made by an AI (Claude by Anthropic). The idea, the features, the decisions and the testing on real devices come from people.

<p align="center">
  <img src="docs/images/screenshots.png" width="900" alt="Five screenshots: the home screen, the fan menu with favorites, a new folder with suggested apps, the fan menu with tools in dark mode, and the settings">
</p>

## Features

**Fan menu**
- Swipe inwards from a lower corner and the fan opens under your thumb
- Turn it to switch between recent apps, favorites and tools such as flashlight, rotation or screen lock
- The left and the right fan have their own favorites, up to nine each
- Swipe back towards the corner to close it
- You decide how far from the corner the swipe may start and how long it has to be

**Home screen**
- Free grid from 3 × 3 to 8 × 10, several pages with 12 transition effects, endless scrolling
- Widgets with adjustable rounded corners, a large clock with its own fonts
- Search bar at the top, below the dock or not at all
- Newly installed apps can get an icon automatically, if you want that
- Swipes, double tap and long press can be assigned freely

**Folders**
- New folders come with suggestions such as games, media or tools. The app works this out on the device
- Swipe sideways to get to the next folder, pull down to bring the apps closer to your thumb, swipe up to close
- 3 to 6 apps in a row

**Finding apps**
- App list with search and letter bar, optional T9 keypad
- Rename apps, the search still knows the old name
- Hide apps, on request behind fingerprint or device PIN

**Look**
- Senpu's own colors or the colors of your wallpaper, light, dark and true black for OLED screens
- Icon shapes: round, cushion, rounded, square, drop or leaf
- Icon packs, including those from OnePlus, and themed icons on Android 13 and newer

**Moving in and out**
- Reads the layout of your current home screen once and rebuilds apps, folders, pages and dock. Widgets have to be placed again, Android does not allow copying them
- Backup and restore as a file

**Languages**

English, Deutsch, Español, Français, Italiano, Português, Nederlands, Polski, Türkçe, Русский, العربية, हिन्दी, Bahasa Indonesia, 日本語, 한국어, 简体中文

Senpu follows your phone's language and uses English if it doesn't know it. The translations were made by the AI and have not been checked by native speakers. If something reads wrong, please open an issue.

## Privacy

Senpu has no internet permission, so it cannot send anything anywhere. Apart from the Kotlin standard library there is no third-party code in the app.

| Permission | Used for |
| --- | --- |
| Expand status bar | Swipe down opens the notifications |
| Request uninstall | "Uninstall" in the menu of an icon, Android asks you again |
| Set wallpaper | Wallpaper picker |
| Biometrics | Opening hidden apps |
| Modify system settings (optional) | Brightness and rotation in the tools |
| Accessibility service (optional) | One service locks the screen on double tap. A second one reads the old home screen while you move in and then switches itself off |
| Notification access (optional) | Counters on the icons |

Everything marked optional is off until you turn it on.

## Install

You need Android 12 or newer.

1. Download the APK from the [latest release](https://github.com/CS1o/Senpu/releases/latest) and open it.
2. Press the home button and choose Senpu.

For updates, add `https://github.com/CS1o/Senpu` to [Obtainium](https://github.com/ImranR98/Obtainium).

Android may block the optional accessibility and notification access for apps that do not come from a store. In that case open the app info of Senpu, tap the three dots and allow restricted settings.

## Build

Open the folder in Android Studio and press Run, or:

```
./gradlew assembleRelease
```

The APK ends up in `app/build/outputs/apk/release`, signed with the debug key of your computer. The repository contains no signing key.

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains where things are and how the test run works. Comments in the code are in German.

## License

Copyright (C) 2026 CS1o

Senpu is open source under the [GNU General Public License](LICENSE), version 3 or later. You may use, change and share it. If you pass on a changed version, you have to share its source code under the same license. There is no warranty.

Forks and improvements are welcome. For bigger changes, please open an issue first.

The app contains the Kotlin standard library (Apache License 2.0). The license texts are in the app under *Settings → Senpu*.
