// server/functions/_lib/admin-core.js
//
// Shared helpers for every admin-facing the server Function:
//   - one Firebase Admin SDK instance (initialized from a service account
//     stored in the FIREBASE_SERVICE_ACCOUNT env var — see README-ADMIN-SETUP.md)
//   - signing/verifying the admin session token issued at login
//   - a permissions model for sub-admins
//
// SESSION TOKEN
// A session token is NOT a Firebase Auth token — sub-admins don't need a
// Firebase Auth account at all, they log in with a username/password stored
// in the `adminUsers` Firestore collection (password hashed with bcrypt).
// The token is a small signed payload:
//
//   base64url(JSON payload) + "." + base64url(HMAC-SHA256 signature)
//
// signed with ADMIN_SESSION_SECRET (a long random string you set once in
// the server env vars — never shipped to the browser). Any admin the server
// Function can verify a token without hitting Firestore, and the browser
// can never forge one because it doesn't know the secret. Tokens expire
// after 12 hours; the client re-logs-in after that (same as the old
// sessionStorage-only login expiring when the tab closed).

const crypto = require('crypto');
const admin = require('firebase-admin');

const SESSION_TTL_MS = 12 * 60 * 60 * 1000; // 12 hours

function getAdmin() {
  if (!admin.apps.length) {
    const raw = process.env.FIREBASE_SERVICE_ACCOUNT || process.env.FIREBASE_SERVICE_ACCOUNT_JSON;
    if (!raw) {
      throw new Error(
        'FIREBASE_SERVICE_ACCOUNT env var is not set. See README-ADMIN-SETUP.md for how to create and add it.'
      );
    }
    let serviceAccount;
    try {
      serviceAccount = JSON.parse(raw);
    } catch (e) {
      throw new Error('FIREBASE_SERVICE_ACCOUNT is not valid JSON. Re-copy it from the Firebase console.');
    }
    admin.initializeApp({ credential: admin.credential.cert(serviceAccount) });
  }
  return admin;
}

function b64urlEncode(buf) {
  return Buffer.from(buf).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function b64urlDecode(str) {
  str = str.replace(/-/g, '+').replace(/_/g, '/');
  while (str.length % 4) str += '=';
  return Buffer.from(str, 'base64');
}

function getSecret() {
  const secret = process.env.ADMIN_SESSION_SECRET;
  if (!secret) {
    throw new Error('ADMIN_SESSION_SECRET env var is not set. See README-ADMIN-SETUP.md.');
  }
  return secret;
}

// Single-dashboard rule: only the newest sign-in for an admin stays valid (any other
// dashboard gets 401 on its next request and closes), and a session that sends nothing
// for ADMIN_IDLE_MS ends, matching the website closing itself after 3 minutes idle.
const ADMIN_IDLE_MS = 3 * 60 * 1000;
const activeSessions = new Map(); // admin key -> { sid, lastSeen }

function startSession(key) {
  const sid = crypto.randomBytes(16).toString('hex');
  activeSessions.set(String(key), { sid, lastSeen: Date.now() });
  return sid;
}

// payload: { sub: adminId, username, role: 'owner'|'admin', permissions: {...}, sid }
function signSession(payload) {
  const full = { ...payload, iat: Date.now(), exp: Date.now() + SESSION_TTL_MS };
  const body = b64urlEncode(JSON.stringify(full));
  const sig = b64urlEncode(crypto.createHmac('sha256', getSecret()).update(body).digest());
  return `${body}.${sig}`;
}

function verifySession(token) {
  if (!token || typeof token !== 'string' || !token.includes('.')) return null;
  const [body, sig] = token.split('.');
  const expectedSig = b64urlEncode(crypto.createHmac('sha256', getSecret()).update(body).digest());
  // Constant-time compare
  const a = Buffer.from(sig || '');
  const b = Buffer.from(expectedSig);
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;
  let payload;
  try {
    payload = JSON.parse(b64urlDecode(body).toString('utf8'));
  } catch (e) {
    return null;
  }
  if (!payload.exp || Date.now() > payload.exp) return null;
  const key = String(payload.username || payload.sub || '');
  const active = activeSessions.get(key);
  if (!active || !payload.sid || active.sid !== payload.sid) return null;
  if (Date.now() - active.lastSeen > ADMIN_IDLE_MS) { activeSessions.delete(key); return null; }
  active.lastSeen = Date.now();
  return payload;
}

// Every permission an owner can grant/withhold from a sub-admin. Each page
// gets its own on/off "can view this section at all" plus a separate
// "can edit" (create/update/delete) toggle, so an owner can make someone
// view-only anywhere in the panel.
const PERMISSION_PAGES = [
  'overview', 'users', 'payments', 'withdrawals', 'quizzes', 'events',
  'leaderboard', 'ads', 'announcements', 'settings', 'aiassistant',
  'reports', 'pwdrequests', 'notifications', 'papers', 'videos',
  'store', 'feed', 'subjects', 'plans', 'quicklinks', 'app',
];

function defaultPermissions(canEdit) {
  const perms = {};
  PERMISSION_PAGES.forEach((p) => { perms[p] = { view: true, edit: !!canEdit }; });
  return perms;
}

// Owner (srezra) always has full access regardless of what's stored — the
// owner account isn't a row in adminUsers and can't be edited/banned/deleted
// via the admin-management endpoints.
function isOwner(session) {
  return !!session && session.role === 'owner';
}

function hasPermission(session, page, needsEdit) {
  if (!session) return false;
  if (isOwner(session)) return true;
  const perms = session.permissions || {};
  const p = perms[page];
  if (!p) return false;
  return needsEdit ? !!p.edit : !!p.view;
}

function json(statusCode, obj) {
  return {
    statusCode,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(obj),
  };
}

// Pulls the session token out of the request (client sends it as a bearer
// token) and verifies it. Returns the decoded session, or null.
function sessionFromEvent(event) {
  const auth = event.headers.authorization || event.headers.Authorization || '';
  const token = auth.startsWith('Bearer ') ? auth.slice(7) : (event.headers['x-admin-session'] || '');
  return verifySession(token);
}

module.exports = {
  getAdmin,
  signSession,
  startSession,
  verifySession,
  sessionFromEvent,
  defaultPermissions,
  isOwner,
  hasPermission,
  PERMISSION_PAGES,
  json,
};
