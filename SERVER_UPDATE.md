# Server update (already inside this repo's server/ folder)
Render > Environment, set:
- ADMIN_SESSION_SECRET (64+ random characters), OWNER_ADMIN_USERNAME, OWNER_ADMIN_PASSWORD, IMGBB_API_KEY
- FIREBASE_API_KEY, FIREBASE_AUTH_DOMAIN, FIREBASE_PROJECT_ID, FIREBASE_STORAGE_BUCKET, FIREBASE_MESSAGING_SENDER_ID, FIREBASE_APP_ID
  (Firebase console > Project settings > Your apps > Web app; the admin content pages need them)
- Optional: RELEASES_REQUIRE_APPROVAL=true makes /app/latest serve only releases you publish in the admin site (no fallback to GitHub builds).
Already set and reused: GITHUB_TOKEN, GITHUB_REPO, CLOUDINARY_*.
After deploy, Render logs should show `[bots] BotFather ready`. Use an always-on instance.

App links: holidaylink.org/g/<group id> and holidaylink.org/u/<username>. The website serves the preview page;
.well-known/assetlinks.json holds the signing fingerprint that lets Android open the app directly. Confirm it matches your
release key: keytool -printcert -jarfile app.apk (SHA256) and edit the website file if it differs.
