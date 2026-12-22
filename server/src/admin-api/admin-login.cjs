// server/functions/admin-login.js
//
// One login endpoint for BOTH the owner (srezra) and any sub-admin the
// owner has created. POST { username, password } -> { token, session }.
//
// The owner's credentials live in env vars (OWNER_ADMIN_USERNAME /
// OWNER_ADMIN_PASSWORD_HASH), not in Firestore — so the very first admin
// account can never be locked out or deleted by a bug elsewhere in this
// system. Sub-admins live in the `adminUsers` Firestore collection with a
// bcrypt-hashed password.

const bcrypt = require('bcryptjs');
const { getAdmin, signSession, startSession, defaultPermissions, json } = require('./_lib/admin-core.cjs');

exports.handler = async (event) => {
  if (event.httpMethod !== 'POST') return json(405, { error: 'Method not allowed' });

  let body;
  try { body = JSON.parse(event.body || '{}'); } catch (e) { return json(400, { error: 'Invalid request body' }); }

  const username = (body.username || '').trim();
  const password = (body.password || '').trim();
  if (!username || !password) return json(400, { error: 'Username and password required' });

  try {
    // ── Owner account (srezra) ──
    // OWNER_ADMIN_PASSWORD_HASH is a bcrypt hash, never the plain password.
    // See README-ADMIN-SETUP.md for how to generate it.
    const ownerUsername = process.env.OWNER_ADMIN_USERNAME || 'srezra';
    const ownerHash = process.env.OWNER_ADMIN_PASSWORD_HASH || '';
    const ownerPlain = process.env.OWNER_ADMIN_PASSWORD || '';
    if (username === ownerUsername && (ownerHash || ownerPlain)) {
      const ok = ownerPlain ? password === ownerPlain : await bcrypt.compare(password, ownerHash);
      if (ok) {
        const token = signSession({ sub: 'owner', username: ownerUsername, role: 'owner', permissions: defaultPermissions(true), sid: startSession(ownerUsername) });
        return json(200, { token, session: { username: ownerUsername, role: 'owner', permissions: defaultPermissions(true) } });
      }
      // Wrong password for the owner username — fall through to generic
      // "Invalid credentials" below rather than leaking which part failed.
    }

    // ── Sub-admin account ──
    const admin = getAdmin();
    const db = admin.firestore();
    const snap = await db.collection('adminUsers').where('username', '==', username).limit(1).get();
    if (snap.empty) return json(401, { error: 'Invalid credentials' });

    const docSnap = snap.docs[0];
    const data = docSnap.data();

    if (data.banned) return json(403, { error: 'This admin account has been banned.' });

    const ok = await bcrypt.compare(password, data.passwordHash || '');
    if (!ok) return json(401, { error: 'Invalid credentials' });

    const permissions = data.permissions || defaultPermissions(false);
    const token = signSession({ sub: docSnap.id, username: data.username, role: 'admin', permissions, sid: startSession(String(data.username)) });

    // Best-effort last-login stamp; never block login on this.
    docSnap.ref.set({ lastLoginAt: new Date().toISOString() }, { merge: true }).catch(() => {});

    return json(200, { token, session: { id: docSnap.id, username: data.username, role: 'admin', permissions, displayName: data.displayName || data.username } });
  } catch (err) {
    console.error('admin-login error:', err);
    return json(401, { error: 'Invalid credentials' });
  }
};
