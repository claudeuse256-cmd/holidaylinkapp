// server/functions/admin-manage.js
//
// Owner-only (srezra) endpoint for managing sub-admins: list, create, edit
// permissions, change a sub-admin's password, ban/unban, delete.
// Every action re-verifies the caller's session token server-side and
// rejects anyone who isn't role:'owner' — a sub-admin (even one with every
// permission checked) can never reach these actions, because ownership
// isn't a permission you can grant, it's the one hardcoded account.

const bcrypt = require('bcryptjs');
const { getAdmin, sessionFromEvent, isOwner, defaultPermissions, json } = require('./_lib/admin-core.cjs');

exports.handler = async (event) => {
  if (event.httpMethod !== 'POST') return json(405, { error: 'Method not allowed' });

  const session = sessionFromEvent(event);
  if (!session) return json(401, { error: 'Please log in again.' });
  if (!isOwner(session)) return json(403, { error: 'Only the owner account can manage admins.' });

  let body;
  try { body = JSON.parse(event.body || '{}'); } catch (e) { return json(400, { error: 'Invalid request body' }); }
  const action = body.action;

  try {
    const admin = getAdmin();
    const db = admin.firestore();
    const col = db.collection('adminUsers');

    if (action === 'list') {
      const snap = await col.orderBy('createdAt', 'desc').get();
      const admins = snap.docs.map((d) => {
        const { passwordHash, ...rest } = d.data();
        return { id: d.id, ...rest };
      });
      return json(200, { admins });
    }

    if (action === 'create') {
      const username = (body.username || '').trim().toLowerCase();
      const password = (body.password || '').trim();
      const displayName = (body.displayName || username).trim();
      if (!username || username.length < 3) return json(400, { error: 'Username must be at least 3 characters.' });
      if (!password || password.length < 6) return json(400, { error: 'Password must be at least 6 characters.' });
      if (username === (process.env.OWNER_ADMIN_USERNAME || 'srezra')) return json(400, { error: 'That username is reserved.' });

      const existing = await col.where('username', '==', username).limit(1).get();
      if (!existing.empty) return json(409, { error: 'That username is already taken.' });

      const passwordHash = await bcrypt.hash(password, 10);
      // Safety fallback if a caller omits permissions entirely — default
      // to view-only everywhere rather than full edit access, so a
      // malformed request can never accidentally create a super-powered
      // admin. The client (createNewAdmin in admin.html) always sends an
      // explicit permissions object built from the checkbox grid, so this
      // fallback should never actually trigger in normal use.
      const permissions = body.permissions || defaultPermissions(false);
      const docRef = await col.add({
        username, displayName, passwordHash, permissions,
        banned: false, createdAt: new Date().toISOString(), createdBy: session.username,
      });
      return json(200, { id: docRef.id, username, displayName, permissions });
    }

    // All remaining actions target one existing sub-admin by id.
    const id = body.id;
    if (!id) return json(400, { error: 'Missing admin id.' });
    const docRef = col.doc(id);
    const docSnap = await docRef.get();
    if (!docSnap.exists) return json(404, { error: 'Admin not found.' });

    if (action === 'setPermissions') {
      const permissions = body.permissions;
      if (!permissions || typeof permissions !== 'object') return json(400, { error: 'Missing permissions.' });
      await docRef.set({ permissions }, { merge: true });
      return json(200, { ok: true });
    }

    if (action === 'setPassword') {
      const password = (body.password || '').trim();
      if (!password || password.length < 6) return json(400, { error: 'Password must be at least 6 characters.' });
      const passwordHash = await bcrypt.hash(password, 10);
      await docRef.set({ passwordHash }, { merge: true });
      return json(200, { ok: true });
    }

    if (action === 'ban' || action === 'unban') {
      await docRef.set({ banned: action === 'ban' }, { merge: true });
      return json(200, { ok: true });
    }

    if (action === 'delete') {
      await docRef.delete();
      return json(200, { ok: true });
    }

    if (action === 'rename') {
      const displayName = (body.displayName || '').trim();
      if (!displayName) return json(400, { error: 'Missing display name.' });
      await docRef.set({ displayName }, { merge: true });
      return json(200, { ok: true });
    }

    return json(400, { error: 'Unknown action.' });
  } catch (err) {
    console.error('admin-manage error:', err);
    return json(500, { error: 'Something went wrong. Please try again.' });
  }
};
