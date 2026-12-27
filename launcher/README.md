# Hypr Launcher

An Android home screen with a Hyprland feel, for any phone with Android 12 or later. It shows the phone's own apps and icons, or an installed icon pack.

- `Core.kt`: grid placement, gesture names and spoken commands. No Android code, so it has plain unit tests.
- `HomeActivity.kt`, `Desk.kt`: workspaces, tiles, drag, widgets, the bottom bar and touch handling.
- `Search.kt`: search over apps, app shortcuts, contacts, events, widgets, settings, actions and sums. `Sheets.kt`: menus and settings.
- `Resize.kt`: the handles that resize a tile.
- `Picker.kt`: the list of widgets with their pictures.
- `Dots.kt`: which apps have a notification waiting. It keeps package names only.
- `Calendars.kt`: the agenda and month tiles. They only read the phone's calendars.
- `Assist.kt`: the assistant that the side button opens. `Requests.kt`: understands requests in English and Hebrew, in plain Kotlin. `Doing.kt`: hands them to the app that does them.
- `Rules.kt`: does something when headphones connect, while charging or at certain hours.
- `Settings.kt`: every setting in one list, which the settings screens are drawn from. `Style.kt`: the themes.
- `Icons.kt`: icon styles, shapes and icon packs. `Backup.kt`: save and restore. `Seed.kt`: the first layout.

There is no internet permission. Discover can only be shown by the Google app, so the feed action opens that.

Build: `gradle :app:assembleRelease`. Test: `gradle :app:testDebugUnitTest`.
A release is signed with the key named in `keystore.properties` (`storeFile`, `password`, `alias`). Keep that key: Android installs an update only if it has the same signature.

The font is JetBrains Mono, under the SIL Open Font License in `JetBrainsMono-OFL.txt`.
