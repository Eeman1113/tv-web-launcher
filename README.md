# Hoichoi TV launcher

A tiny Android TV / projector app (Android 4.4 and newer) that opens https://hoichoi.tv full screen: no app bar, no
system bars, just the website. Everything works with the TV remote's arrows and OK button.

**Download the APK:** https://github.com/Eeman1113/tv-web-launcher/releases/latest/download/hoichoi-tv.apk

| Remote button | What it does |
|---|---|
| Arrows | Move the yellow highlight between shows, buttons and menus (rows scroll by themselves) |
| OK | Open the highlighted item; on a search box it opens the keyboard |
| Back | Go back; press twice on the home page to exit |
| While a video plays: Left / Right | Skip back / forward 10 s |
| While a video plays: OK or Play/Pause | Pause / resume |
| While a video plays: Up / Down | Reach the player's own buttons (Back hides them again) |

## Install on the TV
1. On the TV, install the free **Downloader** app (by AFTVnews) from the app store.
2. Open it and type `eeman1113.github.io/tv-web-launcher/hoichoi.apk`.
3. Allow installing from unknown sources when asked, then install.
4. "Hoichoi TV" appears on the home screen. Sign in once; it stays signed in.

To wrap a different site, change `START_URL` in `app/build.gradle.kts`. GitHub Actions builds
and publishes the APK on every push to `main`.
