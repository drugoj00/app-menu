[English](README.md) · [Русский](README.ru.md) · [Українська](README.uk.md)

🌐 All our programs: https://drugoj00.github.io/

<img src="https://drugoj00.github.io/phone-in-window-with-sound/app_menu_icon.png" alt="" width="96" align="right">

# App Menu

A full-screen app menu for Android TV boxes, car head units and phones: remote, touch, mouse and air mouse. Long press an icon for stop, cache, data, permissions, folders and any app version. No ads.

App Menu replaces the stock app list with a big grid made for a remote and for touch. It has what stock launchers lack: a One UI style action card on every icon, folders, installing and removing apps in batches, backups before deleting and installing any version, including an older one.

⭐ If the app is useful, please star this repository: it costs nothing and helps others find it.

## Download

**Version 28.0.** [AppMenu-28.0.apk](https://github.com/drugoj00/app-menu/releases/latest/download/AppMenu-28.0.apk) · [Releases](https://github.com/drugoj00/app-menu/releases)

SHA-256: `3bfb99fd4b13e747f8b32a515f0a6e425d5e831d9483b544304b49d48d1900f0`

## What's new in 28.0

- After power on, the TV can open straight on an HDMI input
- "Recent" and the HDMI inputs open with a remote button
- Unneeded HDMI inputs can be hidden or renamed
- Network icon "connected, but no internet"
- Wrap-around scrolling in a row
- A single card in "Continue watching" or in a channel can be hidden
- Power off by timer or schedule
- OK on a system widget opens its app
- Wallpaper slideshow changing by time and a folder of clips, in order or shuffled
- Home background follows the selected movie card
- Sound under the video background
- While the video background starts after returning from an app, the last frame is shown
- The video background plays through its own "HW+" player right on the chip decoder and opens more formats (ts, flv, mpg and others)
- Heavy video without a hardware decoder is replaced by a still frame, and software playback can be turned on in "Screen background"
- Background from a folder: if there is no file access, the list has a "Allow access to files" button
- System and live Android wallpapers behind Home
- Background blur when Home scrolls down
- Folders in Home rows
- One view for all rows at once and your own templates
- Row layouts with a large main tile
- 16:9 banners from TV icon packs, own pack per row
- Top margin and an empty row between rows: rows move down, the background and video stay visible
- Several Home screens with their own name, picture and transition
- Share only the look, ready-made screen sets
- Home settings lock by code or a ban on changes
- "Now playing" widget with cover art and controls
- "Continue" includes what was watched inside apps
- New widgets: guest Wi-Fi QR, calendar, processor and network
- The Home button is intercepted by the accessibility service where there is no ADB and root
- A shortcut to any system or app screen, including HDMI inputs that the TV does not provide

## Features

- **Home screen.** A separate screen of rows: widgets (weather, clock, date, memory, Android widgets), app banners and icons, cards from Android TV channels and from the catalogue of any app (SmartTube, MEGOGO, HD VideoBox, Seena), favourites and history. Banners are made from the icon when an app has none. Optional: turn it on in Settings. Iron mode switches off the stock home screen (ADB or root), one button brings it back.
- **3D wallpapers and a large clock.** A neural network on the device splits a picture into near and far: wind, ripples and clouds move, and large clock digits can go behind the trees. The depth add-on (MiDaS, about 70 MB) is downloaded only when you press the button. Optional flying money, leaves, snow or petals, and an own live wallpaper file.
- **Menu for remote, touch, mouse and air mouse.** A full-screen grid: OK opens, holding OK or the Menu key shows actions, touch and mouse work as usual (left button opens, right button shows actions, wheel scrolls). Columns, icon size down to tiny (5 columns on a phone), labels, sorting (name, new, old, most used, your own), search, hiding, list mode.
- **Several desks.** Optional: pages without scrolling, up to 9, switching in a loop. The desk menu opens on an empty spot and on the header.
- **Action card on every icon.** Like in One UI: stop, clear cache, clear data, permissions, special access (with automatic restore after a reboot), battery, hide, uninstall, icon, folder, versions. Needs ADB of the same device (see below).
- **Memory clean.** A button in the menu and on Home, optionally on the Home button.
- **Icon plates.** The plate under an icon can be turned on or off.
- **App shortcuts.** In a separate panel next to the action card.
- **Folders.** Drag one icon onto another to make a folder, drag icons into it or add them from inside; rename and delete. The folder window is a 5×5 grid.
- **Install from anywhere.** APK, split packages (APKS, APKM, XAPK, ZIP with APK and OBB: the parts that fit the device are chosen automatically), from a folder or an archive (ZIP, 7z, RAR, TAR), from the built-in file manager, from USB drives (through ADB, when the system hides them), from network folders (SMB, with search in the local network), from a phone or a computer over the local Wi‑Fi network (a page in the browser) or directly over Wi‑Fi Direct without a router (the device is visible on the network by name) and from the internet (F-Droid, GitHub, a direct link). Batch install and batch delete.
- **Backups and any version.** Before an app is deleted its APK is saved. Install any saved version, a version from the F-Droid catalogue or your own file, an older one too (the current version is saved first).
- **Launcher mode.** Home shows this menu, a second press of Home opens the native home screen, Back returns from an app to the menu. Turn it on and off in Settings.
- **App updates.** An “Updates” button on an icon card and in the header: versions by source (F-Droid, IzzyOnDroid, Aptoide, GitHub, Codeberg; AppGallery and RuStore optional), “Update” and “Update all”. Before installing, the package, CPU, version and signature are checked, and the previous version is saved as a copy. The scheduled check is off until you turn it on.
- **Look and language.** Dark, black (OLED), light or like the system theme, six accent colours, Russian, Ukrainian and English, own icons and icon packs, backup and restore of settings.
- **Simple ADB connection.** On Android 9 TV boxes with network ADB it connects by itself. On Android 11+ press “Connect automatically”: the app turns on wireless debugging, reads the pairing code and pairs on its own (needs its accessibility service, which acts only after you press the button). Android 10 and older: one command from a computer, then it connects by itself.
- **Free.** No ads, open source.

## Screenshots

![Home screen with a highlighted banner.](screenshots/en/01_dom.png)

![App menu with a highlighted icon.](screenshots/en/02_menu.png)

![Settings: accent color and selection frame color.](screenshots/en/03_settings.png)

![Home screen dialog with “Program settings”.](screenshots/en/04_dialog.png)

![Home with the “Dock panel” button in the top bar and the dock (dark).](screenshots/8.0/dock_dark.png)

![The dock in a light style.](screenshots/8.0/dock_light.png)

## Quick start

1. Download AppMenu-28.0.apk and install it (allow installing from this source if Android asks). The icon “App Menu” appears in the list of apps (on a TV box in the Leanback launcher).
2. Open it: apps are launched with OK or a tap, a long press (or holding OK, or the Menu key) opens the action card. To use it instead of the stock menu turn on “Launcher mode” in Settings.
3. To act on other apps connect ADB: Settings → “Connect ADB”. Android 9 and older TV boxes with network ADB connect by themselves. Android 11+: turn on the “App Menu” service in Accessibility once, press “Connect automatically”. Android 10 and older: run adb tcpip 5555 once from a computer (repeat after a reboot). With root none of this is needed: allow root for the app once and it connects by itself.

## Requirements

Android 6.0 or newer (ARMv7, ARM64, x86). ADB (or root) of the same device is needed only for actions on other apps (stop, cache, data, permissions, special access, silent install and uninstall, OBB on Android 11+, downgrade); the menu, folders, sorting and launching work without it. Tested on a TV box with Android 9, 11 and 12, Samsung S9 (Android 10) , A14 (Android 15) and an Android 7.1.1 emulator.

## Limitations and warnings

- Actions on other apps need ADB debugging of the same device or root. App Menu works locally and sends nothing anywhere; the only network requests are the ones you start yourself (F-Droid and GitHub search, a link you type, an update check); the scheduled check stays off until you turn it on.
- The automatic ADB connection on Android 11+ uses an accessibility service. It reads only the system settings windows and acts only for three minutes after you press “Connect automatically”. It is tested on Samsung One UI; other firmwares may word the settings differently, then use the manual way.
- Receiving files: over a page in a browser in the same network or directly (Wi‑Fi Direct, no router; the device itself must support Wi‑Fi Direct, and on devices with a single Wi‑Fi radio the connection to the router may drop during the transfer). OBB files on Android 11 and newer can only be copied through ADB.
- System apps cannot be uninstalled. Not on Google Play: download the APK here; Android may warn about an unknown source.
- Tested on Android 9, 10, 11, 12 and 15. Android 13 and 14 and other makers’ firmwares are not tested yet; reports are welcome. Known: Samsung Dual Messenger copies show up as separate icons.

## Built with

Kotlin and Jetpack Compose; ADB client libadb-android (MuntashirAkon, GPL-3.0 or Apache-2.0), Conscrypt, Apache Commons Compress, XZ for Java, junrar, jcifs-ng (LGPL-2.1). The app is independent and not related to Google. Licensed under GPL-3.0.

## News and help

- Telegram: [t.me/PhoneInWindowSound](https://t.me/PhoneInWindowSound)

## Support the project

The app is free. If it is useful you can support its development by card, Google Pay or USDT. For USDT use only the TRON network (TRC20): coins sent over another network are lost.

- By card or Google Pay (from 50 UAH): https://secure.wayforpay.com/button/bba92579a4647
- USDT (TRON TRC20): `TXk32CLkwJryTqhmkw6urcM5CacJgPsSpJ`
