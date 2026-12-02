# Server update (already inside this repo's server/ folder)
Render > Environment, add: ADMIN_SESSION_SECRET (64+ random chars), OWNER_ADMIN_USERNAME, OWNER_ADMIN_PASSWORD, IMGBB_API_KEY.
Already set and reused: GITHUB_TOKEN, GITHUB_REPO, CLOUDINARY_*.
After deploy, Render logs should show `[bots] BotFather ready`. Use an always-on instance so bots and webhooks are not delayed.
New Firestore collections (server-only, no rules needed): bots, botState, botfatherState, bizOptins, bizUsage, bizTemplates, devApplications, adminAudit.
Public statuses are written to the existing `statuses` collection as user `official_holidaylink`.
