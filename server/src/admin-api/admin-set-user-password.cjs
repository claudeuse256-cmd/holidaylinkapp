// server/functions/admin-set-user-password.js
//
// This is the real fix for "admin changes a user's password and it should
// really change." Client-side Firebase Auth can only ever change the
// password of the CURRENTLY SIGNED-IN account — there is no client SDK call
// for "change someone else's password." The Firebase Admin SDK (server-side
// only, using the service account) can do this: admin.auth().updateUser().
//
// Requires the caller to hold a valid admin session (owner or a sub-admin
// with `edit` permission on the "users" page) — verified server-side on
// every call, same as admin-manage.js.

const { getAdmin, sessionFromEvent, hasPermission, json } = require('./_lib/admin-core.cjs');

exports.handler = async (event) => {
  if (event.httpMethod !== 'POST') return json(405, { error: 'Method not allowed' });

  const session = sessionFromEvent(event);
  if (!session) return json(401, { error: 'Please log in again.' });
  if (!hasPermission(session, 'users', true)) return json(403, { error: 'You do not have permission to do this.' });

  let body;
  try { body = JSON.parse(event.body || '{}'); } catch (e) { return json(400, { error: 'Invalid request body' }); }
  const uid = body.uid;
  const newPassword = (body.newPassword || '').trim();
  if (!uid) return json(400, { error: 'Missing user id.' });
  if (!newPassword || newPassword.length < 6) return json(400, { error: 'Password must be at least 6 characters.' });

  try {
    const admin = getAdmin();
    await admin.auth().updateUser(uid, { password: newPassword });
    // Also record that this happened (not the password itself) for an audit trail.
    await admin.firestore().collection('users').doc(uid).set(
      { passwordLastChangedAt: new Date().toISOString(), passwordLastChangedBy: session.username },
      { merge: true }
    );
    return json(200, { ok: true });
  } catch (err) {
    console.error('admin-set-user-password error:', err);
    if (err.code === 'auth/user-not-found') return json(404, { error: 'That user account no longer exists in Firebase Auth.' });
    return json(500, { error: 'Could not change the password. ' + (err.message || '') });
  }
};
