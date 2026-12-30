# HolidayLink 2.4.8

## What's new
- Fixed raw server and network errors appearing in the app: failures now show a short friendly message and never a server address.
- Premium, access fee and gift payments start and confirm more reliably, including card-free mobile money prompts and payment callbacks.
- Fixed the Premium plan summary clipping or repeating the monthly rate; plans now show one compact price line.
- Voice notes: the play button stays white until a voice note is opened, then switches to the app colour and stays marked as heard.
- Tap any sticker in a chat to open its options, including Add to Favourites and Remove from Favourites. Custom picture stickers also show in Favourites.
- Photo and video status editor now has a visible "@ Mention" button. Mentions stay hidden on the status itself and are delivered privately as a tappable card in the mentioned person's or group's chat.
- New status reshare: tap Share on any status to reshare it to your status for 24 hours with a "Reshared from ..." label, send it in a chat, or share outside HolidayLink. Tap the label to open the original while it is still live.
- Fixed cut-off controls in status: the reply bar, owner Seen-by pill, viewers sheet and share sheet now stay clear of the navigation bar and keyboard.
- Premium page plans now open as one compact summary row with the Monthly plan selected by default; tap Change to expand all plans, and picking one folds the list back.
- Premium page payment details are now a compact expandable "Mobile money" row and open automatically when the number is missing.
- Premium status rings now show read state: vivid gradient while there are new updates, muted gradient with a check badge once all are seen.
- Website downloads now include the release picked by the admin from the HolidayLink server alongside GitHub builds, marked Admin pick.
- Status privacy: updates are Public by default so everyone on HolidayLink can see them. You can switch to Friends only or Friends except... and pick the friends who can't see, from the status screen or Settings > Privacy.
- Status screen and viewer refreshed WhatsApp-style: Recent updates and Viewed updates, an audience pill under My status, tap left or right to move between updates, and private replies.
- My status now shows an eye icon with "Seen by N". Tap it and the viewers sheet peeks up from the bottom; tap its header to expand it and tap outside to close.
- Mentions work like WhatsApp: nothing about a mention is shown on the status itself. The mentioned person or group gets a tappable card in their chat that opens that status.
- Video trimming now shows a white playhead line on the filmstrip that moves with the preview; tap the strip to jump there.
- HolidayLink Premium redesigned to match the app theme: a slowly spinning 3D Premium star above the page, plans right under the title, and a rounded feature list.
- Premium badge now sits at the top of profiles as a gold pill, above the verified line.
- Profile banners are always a 16:7 cover: portrait videos and pictures are cropped to fill, never stretched or given extra height.
- Settings > Preferences now lists Appearance first.
- Premium plans with extra perks, including 5-minute voice statuses and a premium badge.
- User typing name display in group
- Motion-style sticker packs: added Orangoutang, OwledDidi, SnappyCrab, and UtyaDuck packs with in-chat pack picker.
- App updates: checks for new releases on open, shows updates immediately, and requires updating after 24 hours from release.
- Push notification delivery flow verified and kept active (FCM token registration, server relay, and message/call alerts).

HolidayLink 2.4.4

• In-app updates now check the latest GitHub Actions build automatically.
• Settings → App updates downloads the new APK and opens the Android installer.
• Calls use WebRTC with STUN/TURN relay, so carrier-grade NAT no longer blocks audio or video.
• Chat wallpapers apply only inside chats, with brightness control.
• Typing indicators, online presence and read-receipt privacy are fixed.
• Calls can be minimized while you keep using the app.
• Background notifications work when the app is closed.
## In-app updates

GitHub Actions publishes each successful main-branch APK as the latest GitHub Release asset. The Android Settings > App updates screen checks the HolidayLink server feed and GitHub Releases, compares version codes, downloads the APK, and opens the Android package installer.

For seamless installation over an existing app, configure the same signing keystore in the GitHub Actions secret `HL_KEYSTORE_BASE64` that was used to sign the installed app. Without the matching key, Android may reject an update because of a signature mismatch. On Render, set `GITHUB_REPO=claudeuse256-cmd/holidaylinkapp` and `GITHUB_TOKEN` with permission to read the repository releases.
