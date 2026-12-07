<div align="center">

  <img src="assets/brand/app_logo_wordmark.png" alt="Nuvio" width="300" />

  <p>
    A free, open-source media app for your phone, your desktop, and the TV you already own.
    <br />
    Bring your own sources. Nuvio turns them into a library with artwork, ratings, subtitles, and your place saved on every screen.
  </p>

  [Website](https://nuvio.tv) · [GitHub releases](https://github.com/NuvioMedia/NuvioTV/releases/latest) · [Support Nuvio](https://nuvio.tv/support)

</div>

## Nuvio Live Sports (this fork)

An unofficial fork of Nuvio TV with a **Sports & Live** section for the live and sports catalogs of the addons you
already use. It installs next to the official app (`io.github.edetruth.nuviotv`) and follows upstream daily.

- **Install:** [latest universal APK](https://github.com/edetruth/NuvioTV/releases/latest/download/app-full-universal-release.apk) (in-app updates on the Beta channel).
- **What's in it:** Live Now, Upcoming, Replays, Results and Channels tabs; one card per game across addons; live
  scores and rankings with spoiler controls (Scores Show / Hide / Off, Watch later); Game, Team and Player pages;
  followed teams, reminders and alerts; channel zapping with an in-player games panel; dual screen and a mini player;
  stream health with automatic failover and fast starts; "Report a problem" (hold OK on any screen) with
  privacy-safe reports; settings synced with your Nuvio account.
- **Latest release:** <!-- latest-release -->[v1.2.0-beta.5.live.34](https://github.com/edetruth/NuvioTV/releases/tag/v1.2.0-beta.5.live.34) - Sports and Live fixes and polish.<!-- /latest-release -->
- **More:** [Releases](https://github.com/edetruth/NuvioTV/releases) · [Issues](https://github.com/edetruth/NuvioTV/issues) · [Contributing](CONTRIBUTING.md)

## Get Nuvio TV

- [Android TV on Google Play](https://play.google.com/store/apps/details?id=com.nuvio.app)
- [Android TV APK](https://github.com/NuvioMedia/NuvioTV/releases/latest)

## Build from source

```bash
git clone https://github.com/NuvioMedia/NuvioTV.git
cd NuvioTV
./gradlew :app:assembleFullDebug
```

Nuvio TV is built with Kotlin, Jetpack Compose, TV Material 3, and Media3. Development requires Android Studio, a JDK, and the Android SDK.

## License

[GNU General Public License v3.0](./LICENSE)
