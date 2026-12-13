# What's New

> Shows a one-time post-update summary on Play builds.

`WhatsNewStore` is a one-boolean `SharedPreferences` flag. `WhatsNewDialog` renders fixed Added, Improved, and Fixed lists. `MainActivity` shows it only when `BuildConfig.PLAY_DISTRIBUTION` is true.

## Module Responsibilities

- **Store**: `WhatsNewStore` records whether the dialog has been shown in the install.
- **Dialog**: `WhatsNewDialog` renders static, curated release-note lists.
- **Gate**: `MainActivity` checks both the Play distribution flag and the stored flag before showing the dialog.

## Boundary Conditions

- The dialog is gated by a generated `BuildConfig` boolean, not a product flavor. `app/build.gradle.kts` sets `PLAY_DISTRIBUTION` from the `distribution` Gradle property.
- `WhatsNewStore` uses the `whats-new` SharedPreferences file and the `seen` boolean key. Marking it is permanent for that install.
- The dialog content is a resource id list grouped into Added, Improved, and Fixed. It does not compare versions.

## Source files

- `app/src/main/java/com/kyrope/ahr/ui/whatsnew/WhatsNewDialog.kt`
- `app/src/main/java/com/kyrope/ahr/ui/whatsnew/WhatsNewStore.kt`
- `app/src/main/java/com/kyrope/ahr/MainActivity.kt`
- `app/src/main/res/values/whats_new_strings.xml`
