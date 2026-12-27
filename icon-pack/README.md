# Hypr Icons

An icon pack app for about 2,000 of the most installed Google Play apps, in the Shizuku line style of Hypr Launcher.
Launchers find it through `org.adw.launcher.THEMES`, `com.novalauncher.THEME` or `com.gau.go.launcherex.theme` and read `appfilter.xml` (in `res/xml` and `assets`).

- `app/src/main/assets/apps.csv`: the ranked list. It comes from AndroidRank, 25 and 26 December 2026, without system services that have no home screen icon.
- `app/src/main/res/drawable/`: the icons, as Android vectors.

Build: `gradle :app:assembleRelease`. Test: `gradle :app:testDebugUnitTest`.
A release is signed with the key named in `keystore.properties` (`storeFile`, `password`, `alias`), which is not in this repository. Without it, the debug key is used.

Icons: CC BY-SA 4.0, mostly adapted from Arcticons (github.com/Arcticons-Team/Arcticons). Keep that credit if you share the pack.
