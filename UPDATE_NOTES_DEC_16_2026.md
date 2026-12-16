# Update notes, 16 Dec 2026

## 1. Time no longer depends on each phone's clock
Cause of the wrong chat order and "last seen 1h" while chatting: every phone wrote its own clock
time and compared it with its own clock, so a phone that was an hour off scrambled everything.

- Messages, call rows, chat `lastAt`/`updatedAt`, typing and `lastSeen` are now stamped with
  `FieldValue.serverTimestamp()` (server time).
- New `net/ServerClock.kt`: on every presence heartbeat the app reads the server stamp back and
  works out how far its own clock is off. "Online" checks, the typing indicator and the "5m / 1h"
  labels use that corrected time. Other write sites that need a concrete value use
  `ServerClock.now()` instead of `Timestamp.now()`.
- `safeTimestamp()` reads with `ServerTimestampBehavior.ESTIMATE`, so a message that is still
  being sent shows at the bottom instead of reading as null.
- Both phones need the new build. Old messages keep their old (wrong) timestamps.

## 2. Notification icon
`res/drawable/ic_stat_holidaylink.xml` is now a one-colour silhouette of the logo (arches, band
with the speech bubble cut out, graduation cap) instead of the "H".

## 3. Choose the app icon (Settings > App icon)
- Four icons: original, Gold, Aurora (purple/blue), Neon. Artwork in `res/drawable-nodpi/ic_alt_*.png`,
  adaptive icons in `res/mipmap-anydpi-v26/ic_launcher_*.xml`.
- The launcher entry moved from `MainActivity` to `<activity-alias>` entries in the manifest
  (`IconDefault`, `IconGold`, `IconAurora`, `IconNeon`); exactly one is enabled at a time.
- Premium later: change `AppIcons.canUsePremiumIcons()` in `ui/AppIconScreen.kt`. It returns
  `true` for now. `AppIcons.enforcePremium(context)` puts a non-premium user back on the default.
- After the update, a home-screen shortcut made with the old build may disappear on some phones;
  adding the app again from the app list fixes it.

## 4. Vibration on touch
New `ui/Haptics.kt` (`rememberHaptics()`). Used for: long-press on a chat or message, adding to a
selection, swipe-to-reply threshold, choosing a reaction, hold-to-record mic (start and release),
bottom tabs, every settings switch and the icon picker. Switch: Settings > Appearance >
"Vibration on touch". It also follows the phone's own touch-feedback setting.
