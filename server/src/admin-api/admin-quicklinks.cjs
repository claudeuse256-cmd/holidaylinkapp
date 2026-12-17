// server/functions/admin-quicklinks.js
//
// Lets an admin (owner or a sub-admin with edit permission on the new
// "quicklinks" page) add, remove, or reorder the quick-link tiles shown on
// every user's dashboard (the 4-item row above the feed — AI Homework,
// Past Papers, Video Lessons, Chat, etc).
//
// WHY THIS IS A SERVER FUNCTION AND NOT A DIRECT CLIENT WRITE FROM
// admin.html: admin.html authenticates through this app's own
// username/password + signed-session-token system (see admin-core.js) —
// it is NOT a Firebase Auth user. From Firestore's point of view,
// admin.html's browser is completely unauthenticated (request.auth ==
// null), so firestore.rules can't grant it write access to
// dashboardQuickLinks (or shouldn't — doing so would mean literally
// anyone could write to that collection, since there's no Firebase-level
// identity to check). Routing the write through this server-side function
// lets us verify the admin session token ourselves, then use the Firebase
// Admin SDK (which always bypasses firestore.rules) to make the change.
//
// Stored at a single doc: dashboardQuickLinks/settings
//   { links: [ { id, label, icon, iconBg, iconColor, url }, ... ] }
// `icon` is a Font Awesome class suffix (e.g. "fa-wand-magic-sparkles") so
// the dashboard can render <i class="fas {icon}"> without needing an icon
// picker library.

const { getAdmin, sessionFromEvent, hasPermission, json } = require('./_lib/admin-core.cjs');

const DEFAULT_LINKS = [
  { id: 'ai', label: 'AI Homework', icon: 'fa-wand-magic-sparkles', iconBg: '#eef2ff', iconColor: '#4f46e5', url: 'aihelp.html' },
  { id: 'papers', label: 'Past Papers', icon: 'fa-file-alt', iconBg: '#fef3c7', iconColor: '#d97706', url: 'papers.html' },
  { id: 'videos', label: 'Video Lessons', icon: 'fa-play-circle', iconBg: '#dcfce7', iconColor: '#059669', url: 'videos.html' },
  { id: 'chat', label: 'Chat', icon: 'fa-comments', iconBg: '#fee2e2', iconColor: '#dc2626', url: 'room.html' }
];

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
    const ref = db.collection('dashboardQuickLinks').doc('settings');

    if (action === 'list') {
      if (!hasPermission(session, 'quicklinks', false)) return json(403, { error: 'You do not have permission to view this.' });
      const snap = await ref.get();
      const links = snap.exists && Array.isArray(snap.data().links) ? snap.data().links : DEFAULT_LINKS;
      return json(200, { links });
    }

    if (action === 'save') {
      if (!hasPermission(session, 'quicklinks', true)) return json(403, { error: 'You do not have permission to edit this.' });
      const links = Array.isArray(body.links) ? body.links : null;
      if (!links) return json(400, { error: 'links must be an array.' });
      if (links.length > 12) return json(400, { error: 'Keep it to 12 quick links or fewer — it needs to fit on a phone screen.' });

      // Validate & normalize each entry rather than trusting the payload
      // shape blindly — this doc is read by every signed-in user's
      // dashboard, so a malformed entry here would break the tile grid
      // for the whole app at once.
      const cleaned = links.map((l, i) => {
        const label = String(l.label || '').trim().slice(0, 24);
        const url = String(l.url || '').trim();
        if (!label || !url) throw new Error(`Quick link #${i + 1} is missing a label or link.`);
        return {
          id: String(l.id || label.toLowerCase().replace(/[^a-z0-9]+/g, '-')).slice(0, 40),
          label,
          icon: String(l.icon || 'fa-star').trim(),
          iconBg: /^#[0-9a-fA-F]{3,8}$/.test(l.iconBg) ? l.iconBg : '#eef2ff',
          iconColor: /^#[0-9a-fA-F]{3,8}$/.test(l.iconColor) ? l.iconColor : '#4f46e5',
          url
        };
      });

      await ref.set({ links: cleaned, updatedAt: new Date().toISOString(), updatedBy: session.username }, { merge: true });
      return json(200, { ok: true, links: cleaned });
    }

    if (action === 'reset') {
      if (!hasPermission(session, 'quicklinks', true)) return json(403, { error: 'You do not have permission to edit this.' });
      await ref.set({ links: DEFAULT_LINKS, updatedAt: new Date().toISOString(), updatedBy: session.username }, { merge: true });
      return json(200, { ok: true, links: DEFAULT_LINKS });
    }

    return json(400, { error: 'Unknown action.' });
  } catch (err) {
    console.error('admin-quicklinks error:', err);
    return json(500, { error: err.message || 'Could not update quick links.' });
  }
};
