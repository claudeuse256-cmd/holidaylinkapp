// server/functions/admin-app.js
//
// Lets an admin (owner or a sub-admin with edit permission on the "app"
// page) control the "Download our app" prompts shown across the site:
//   - the static banner pinned to the top of index.html
//   - the closable popup shown on every other user-facing page
//
// Same reasoning as admin-quicklinks.js: admin.html authenticates through
// this app's own username/password + signed-session-token system, not
// Firebase Auth, so it's unauthenticated from Firestore's point of view.
// Routing the write through this server-side function lets us verify the
// admin session ourselves, then use the Firebase Admin SDK (which bypasses
// firestore.rules) to make the change.
//
// Stored at a single doc: settings/appDownload
//   {
//     enabled: bool,               // master switch — off hides everything everywhere
//     androidEnabled: bool,
//     androidUrl: string,
//     iosEnabled: bool,
//     iosUrl: string,
//     title: string,               // shown on both the banner and the popup
//     message: string,
//     indexEnabled: bool,          // show the static banner on index.html
//     promptEnabled: bool,         // show the popup on other pages
//     promptRepeatValue: number,   // paired with promptRepeatUnit below
//     promptRepeatUnit: 'seconds'|'minutes'
//   }

const { getAdmin, sessionFromEvent, hasPermission, json } = require('./_lib/admin-core.cjs');

const DEFAULTS = {
  enabled: true,
  androidEnabled: false,
  androidUrl: '',
  iosEnabled: false,
  iosUrl: '',
  title: 'Get the HolidayLink App',
  message: 'Faster, with notifications — download the app for the best experience.',
  indexEnabled: true,
  promptEnabled: true,
  promptRepeatValue: 60,
  promptRepeatUnit: 'seconds',
};

function clean(body) {
  const androidUrl = String(body.androidUrl || '').trim().slice(0, 500);
  const iosUrl = String(body.iosUrl || '').trim().slice(0, 500);
  const title = String(body.title || '').trim().slice(0, 80) || DEFAULTS.title;
  const message = String(body.message || '').trim().slice(0, 200) || DEFAULTS.message;

  let repeatValue = Number(body.promptRepeatValue);
  if (!Number.isFinite(repeatValue) || repeatValue <= 0) repeatValue = DEFAULTS.promptRepeatValue;
  repeatValue = Math.min(Math.max(Math.round(repeatValue), 5), 100000);

  const repeatUnit = body.promptRepeatUnit === 'minutes' ? 'minutes' : 'seconds';

  const androidEnabled = !!body.androidEnabled && !!androidUrl;
  const iosEnabled = !!body.iosEnabled && !!iosUrl;

  return {
    enabled: !!body.enabled,
    androidEnabled,
    androidUrl,
    iosEnabled,
    iosUrl,
    title,
    message,
    indexEnabled: !!body.indexEnabled,
    promptEnabled: !!body.promptEnabled,
    promptRepeatValue: repeatValue,
    promptRepeatUnit: repeatUnit,
  };
}

exports.handler = async (event) => {
  if (event.httpMethod !== 'POST') return json(405, { error: 'Method not allowed' });

  const session = sessionFromEvent(event);
  if (!session) return json(401, { error: 'Please log in again.' });

  let body;
  try { body = JSON.parse(event.body || '{}'); } catch (e) { return json(400, { error: 'Invalid request body' }); }
  const action = body.action;

  try {
    const admin = getAdmin();
    const db = admin.firestore();
    const ref = db.collection('settings').doc('appDownload');

    if (action === 'list') {
      if (!hasPermission(session, 'app', false)) return json(403, { error: 'You do not have permission to view this.' });
      const snap = await ref.get();
      const settings = snap.exists ? { ...DEFAULTS, ...snap.data() } : DEFAULTS;
      return json(200, { settings });
    }

    if (action === 'save') {
      if (!hasPermission(session, 'app', true)) return json(403, { error: 'You do not have permission to edit this.' });
      if (typeof body.settings !== 'object' || !body.settings) return json(400, { error: 'settings must be an object.' });

      const cleaned = clean(body.settings);
      if (cleaned.enabled && !cleaned.androidEnabled && !cleaned.iosEnabled) {
        return json(400, { error: 'Turn on at least one of Android or Apple (with a link) — or turn the whole feature off.' });
      }

      await ref.set({ ...cleaned, updatedAt: new Date().toISOString(), updatedBy: session.username }, { merge: true });
      return json(200, { ok: true, settings: cleaned });
    }

    return json(400, { error: 'Unknown action.' });
  } catch (err) {
    console.error('admin-app error:', err);
    return json(500, { error: err.message || 'Could not update app download settings.' });
  }
};
