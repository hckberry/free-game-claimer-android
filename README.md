# Free Game Claimer for Android

Claims free-to-keep games on **Steam** and **Epic Games** for you, automatically, in the background, on your phone. No PC and no browser extension needed.

Log in to each store once. The app then checks on a schedule you choose and adds any free game you don't own yet to your account. You get a notification listing what it claimed.

![Main screen](docs/main.png)

## Features

- Steam and Epic Games, each switchable on its own
- Runs as a foreground service, so it keeps going after you swipe the app away
- Checks every 1, 3, 6, 12 or 24 hours, or on demand
- Very light when idle: the always-on part never loads a browser. The browser runs in a separate process only during a check, then that process is killed to release its memory
- Notification when games are claimed or when a login expires
- No account with us, no analytics, no servers. Your sessions stay inside the phone's WebView cookie store
- Zero third-party libraries

## Install

1. Open the [latest release](../../releases/latest) on your phone and download the `.apk`.
2. Allow "Install unknown apps" for your browser when Android asks, then open the file.
3. Open the app and sign in to Steam and/or Epic Games with the buttons on the main screen.
4. Allow notifications. When asked, let the app ignore battery optimization.

Requires Android 7.0 (API 24) or newer. Developed and tested on Android 9.

### If checks stop after a while

Some phones aggressively kill background apps. Allow **Autostart** for this app, set its battery use to **unrestricted**, and if your phone has a "lock app in recents" option, use it. See [dontkillmyapp.com](https://dontkillmyapp.com) for per-brand steps.

## How it works

Two processes:

| Process | Does | Loads a browser? |
| --- | --- | --- |
| main | Notification, alarm scheduling, screen | No |
| `:web` | Sign-in screen and the claiming engine | Yes, only while needed |

The main process wakes on an inexact alarm and starts the engine. The engine loads a headless WebView with your saved cookies and does what the original extension does:

- **Steam:** loads the store's "free to keep" search, skips games you own, passes age gates, and submits the free-license form for items discounted 100%.
- **Epic:** reads Epic's public free-games list, opens each game page, clicks "Get", and completes checkout only when the order total is free.

Then it reports back and the `:web` process exits.

The page logic lives in [`app/src/main/assets/claim.js`](app/src/main/assets/claim.js). When a store changes its layout, that file is usually the only thing that needs fixing.

## Build it yourself

**GitHub Actions (no PC needed):** fork the repo, open the *Actions* tab, run **Build**, and download the APK from the run's artifacts.

**Android Studio:** open the folder, let Gradle sync, then *Build > Build APK(s)*. Needs JDK 17.

**Command line:** `gradle :app:assembleRelease` (Gradle 8.7, JDK 17, Android SDK 34).


## Known limitations

- Epic sometimes asks for a captcha. The app can't solve it, so it skips that game and tells you.
- Epic's checkout flow changes now and then and is the most likely thing to break.
- Epic login detection is heuristic; if it keeps asking you to sign in again, open an issue with details.
- Steam and Epic only. The original extension also supports GOG, Prime Gaming and others; those are not ported.

## Disclaimer

This is an unofficial tool. It is not affiliated with, endorsed by, or sponsored by Valve, Steam, Epic Games, or the authors of the original extension. Automating a store account may be against a store's terms of service. You use this at your own risk, and the authors accept no responsibility for any account action taken by a store. Only claims games that the stores themselves currently offer for free; it does not buy anything, and the Epic flow aborts if the total is not free.

## Credits and license

This project is a port of the claiming logic from the browser extension **Free Game Claimer: Epic, Steam, GOG, Prime** (version 4.3.0), which is licensed under GPL-3.0. The app icon is also taken from that extension. Upstream project: [spin311/epic-free-games-claim](https://github.com/spin311/epic-free-games-claim)

Because it derives from GPL-3.0 code, this project is licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE). If you fork or redistribute it, you must keep the same license and make your source available.

## Contributing

Issues and pull requests are welcome. For a broken claim, include which store, roughly when it failed, and any text the app showed. Never paste cookies, tokens or screenshots showing your account details.

# Made By SaWXD_