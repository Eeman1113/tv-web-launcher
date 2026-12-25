# Hoichoi TV launcher

A tiny Android TV / projector app (Android 4.4 and newer) that opens https://hoichoi.tv full screen: no app bar, no
system bars, just the website. Remote control works through an on-screen pointer.

**Download the APK:** https://github.com/Eeman1113/tv-web-launcher/releases/latest/download/hoichoi-tv.apk

| Remote button | What it does |
|---|---|
| Arrows | Move the pointer (hold to go faster; push past the top/bottom edge to scroll) |
| OK | Click |
| Back | Go back; press twice on the home page to exit |
| Play/Pause | Play or pause the video |
| Fast-forward / Rewind, or Left/Right while a video is full screen | Skip 10 s |

## Install on the TV
1. On the TV, install the free **Downloader** app (by AFTVnews) from the app store.
2. Open it and type `eeman1113.github.io/tv-web-launcher/hoichoi.apk`.
3. Allow installing from unknown sources when asked, then install.
4. "Hoichoi TV" appears on the home screen. Sign in once; it stays signed in.

To wrap a different site, change `START_URL` in `app/build.gradle.kts`. GitHub Actions builds
and publishes the APK on every push to `main`.
