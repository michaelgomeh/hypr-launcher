# Hypr Launcher

An Android home screen that brings the feel of a Hyprland tiling desktop to a phone: tiled workspaces, a bottom bar and custom gestures.

<p>
<img src="screenshots/1.png" width="24%" alt="Home workspace with an agenda tile, app groups and the bottom bar">
<img src="screenshots/2.png" width="24%" alt="Month calendar on its own workspace">
<img src="screenshots/5.png" width="24%" alt="Rules that switch workspace, dock or theme">
<img src="screenshots/7.png" width="24%" alt="Theme and accent settings">
</p>

The screenshots are drawn by the app's own code in a simulated Android, with made-up apps, events and contacts. More are in [`screenshots/`](screenshots).

## What it does

- **Workspaces:** 1 to 9 of them, on a grid whose columns, rows and gaps you set. Apps, groups and widgets are tiles you can drag and resize.
- **Gestures:** 13 on the desktop, including two-finger swipes and pinches. Each one runs an action or opens an app, and icons can have their own.
- **Calendar:** agenda and month tiles that read the phone's calendars.
- **Search:** apps, contacts, events, widgets, settings and sums in one box.
- **Assistant:** opens apps, sets timers and alarms, and prepares calls, messages and events from requests in English or Hebrew. It can be set as the phone's default assistant.
- **Rules:** change workspace, dock or theme when headphones connect, while charging, on low battery or at certain hours.
- **Look:** 10 themes, icon packs, and settings for borders, corners, opacity and font.
- **Private:** the launcher has no internet permission, ads, analytics or accounts.

## In this repository

- [`launcher/`](launcher): the launcher, version 0.16. Kotlin and Android's own views, with no third-party libraries in the app. Android 12 or later.
- [`icon-pack/`](icon-pack): Hypr Icons, a separate icon pack app with line icons for about 2,000 popular apps. It also uses the ADW and Nova icon pack format.

## Build

You need JDK 17 or later, Gradle 8.13 or later (8.x) and Android SDK 36. In `launcher/` or `icon-pack/`:

```
gradle :app:assembleRelease
gradle :app:testDebugUnitTest
```

Without a `keystore.properties` file, release builds are signed with the debug key. The tests use JUnit and Robolectric.

## Credits

- Most icon shapes in the icon pack are adapted from [Arcticons](https://github.com/Arcticons-Team/Arcticons). The pack's icons are shared under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
- The font is JetBrains Mono, under the SIL Open Font License.
- App names and logos belong to their owners. This is an independent project, not affiliated with Hyprland.

## License

[MIT](LICENSE): use, fork and share it, as long as you keep the copyright notice crediting Michael Gomeh.

The icons in `icon-pack/` are the exception: they are shared under CC BY-SA 4.0, as described in Credits. Fonts keep their own licenses.
