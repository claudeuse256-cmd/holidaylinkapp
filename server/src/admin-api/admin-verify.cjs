// server/functions/admin-verify.js
//
// Called by every admin-*.html page on load. Confirms the session token
// (from sessionStorage) is still validly signed and not expired, and — for
// sub-admins — re-reads their CURRENT permissions and ban status from
// Firestore, so a permission change or a ban by the owner takes effect on
// the sub-admin's very next page load/reload, not just their next login.

const { getAdmin, sessionFromEvent, isOwner, json } = require('./_lib/admin-core.cjs');

exports.handler = async (event) => {
  if (event.httpMethod !== 'GET' && event.httpMethod !== 'POST') return json(405, { error: 'Method not allowed' });

  const session = sessionFromEvent(event);
  if (!session) return json(401, { error: 'Session expired or invalid, please log in again.' });

  if (isOwner(session)) {
    return json(200, { valid: true, session: { username: session.username, role: 'owner', permissions: session.permissions } });
  }

  try {
    const admin = getAdmin();
    const db = admin.firestore();
    const docSnap = await db.collection('adminUsers').doc(session.sub).get();
    if (!docSnap.exists) return json(401, { error: 'This admin account no longer exists.' });
    const data = docSnap.data();
    if (data.banned) return json(403, { error: 'This admin account has been banned.' });
    return json(200, {
      valid: true,
      session: { id: docSnap.id, username: data.username, role: 'admin', permissions: data.permissions || {}, displayName: data.displayName || data.username },
    });
  } catch (err) {
    console.error('admin-verify error:', err);
    return json(500, { error: 'Could not verify session' });
  }
};
