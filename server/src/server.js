import 'dotenv/config';
import crypto from 'crypto';
import express from 'express';
import cors from 'cors';
import admin from 'firebase-admin';
import nodemailer from 'nodemailer';
import { Readable, Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { mountAdmin } from './admin.js';
import { mountBots } from './bots.js';
import { mountAdminApi } from './adminApi.js';
import { approvedRelease, mountReleases } from './releases.js';
import { mountLinks } from './links.js';
import { mountPreview } from './preview.js';
import { mountDiscover } from './discover.js';
import { mountPapers } from './papers.js';
import { mountMonetise } from './monetise.js';
import { mountPesajetWebhook } from './pesajetWebhookRoute.js';

/**
 * HolidayLink OTP service (v3).
 *
 * The app database is Firebase/Firestore (same as holidaylink.org). This tiny
 * service exists only because the website has no SMS sender: it generates a
 * 6-digit code, sends it through Yoola SMS, stores only its SHA-256 hash in
 * Firestore (`otpCodes/{phone}`, 5-minute expiry), and on verify returns a
 * Firebase custom token so the app signs in with Firebase Auth.
 *
 * It also relays "tell the other side" pushes (POST /push/send) between devices:
 * no chat content is stored there, the preview is handed straight to FCM.
 *
 * No chat, message, or user content lives here. No Postgres.
 */

const app = express();
app.disable('x-powered-by');
app.set('trust proxy', 1);
app.use(cors());
app.use(express.json({
  limit: '3mb',
  // Keep the exact webhook bytes: PesaJet signs the raw request body, not a re-serialised copy.
  verify: (req, _res, buf) => { req.rawBody = buf && buf.length ? buf.toString('utf8') : ''; },
}));

const PORT = Number(process.env.PORT || 8080);
const DEFAULT_COUNTRY_CODE = String(process.env.DEFAULT_COUNTRY_CODE || '256').replace(/\D/g, '') || '256';
const OTP_TTL_MINUTES = 5;
const OTP_COOLDOWN_SECONDS = Math.max(0, Number(process.env.OTP_COOLDOWN_SECONDS || 45));
const OTP_MAX_ATTEMPTS = 5;

// ---------------------------------------------------------------- Firebase Admin

const svcRaw = String(process.env.FIREBASE_SERVICE_ACCOUNT_JSON || '').trim();
if (!svcRaw) {
  console.error('[config] FIREBASE_SERVICE_ACCOUNT_JSON is not set - OTP verification cannot run.');
}
const serviceAccount = svcRaw ? JSON.parse(svcRaw) : null;
if (serviceAccount) {
  admin.initializeApp({ credential: admin.credential.cert(serviceAccount) });
}
const auth = () => admin.auth();
const db = () => admin.firestore();

// ---------------------------------------------------------------- helpers

function normalizePhone(value) {
  let raw = String(value == null ? '' : value).trim().replace(/[\s\-().]/g, '');
  if (!raw) return '';
  if (raw.startsWith('00')) raw = '+' + raw.slice(2);
  if (raw.startsWith('+')) return '+' + raw.slice(1).replace(/\D/g, '');
  let digits = raw.replace(/\D/g, '');
  if (!digits) return '';
  if (digits.startsWith(DEFAULT_COUNTRY_CODE) && digits.length > DEFAULT_COUNTRY_CODE.length + 6) {
    return '+' + digits;
  }
  digits = digits.replace(/^0+/, '');
  if (!digits) return '';
  return '+' + DEFAULT_COUNTRY_CODE + digits;
}

function isValidPhone(phone) {
  return /^\+[1-9]\d{6,14}$/.test(phone);
}

function codeHash(phone, code) {
  return crypto.createHash('sha256').update(`${phone}:${code}`).digest('hex');
}

// In-memory abuse protection (cooldown only; attempts live on the Firestore doc).
const resendCooldown = new Map();
setInterval(() => {
  const now = Date.now();
  for (const [phone, at] of resendCooldown) {
    if (now - at > OTP_COOLDOWN_SECONDS * 1000) resendCooldown.delete(phone);
  }
}, 60_000).unref();

// ---------------------------------------------------------------- SMS (Yoola)

// Yoola SMS (yoolasms.com) REST API v1. The key lives only on this server,
// never in the app. Sender IDs are alphanumeric (letters and numbers only).
const YOOLA_BASE_URL = String(process.env.YOOLA_BASE_URL || 'https://yoolasms.com/api/v1').replace(/\/+$/, '');
const YOOLA_API_KEY = String(
  process.env.YOOLA_API_KEY || process.env.YOOLA_SMS_API_KEY || process.env.YOOLASMS_API_KEY || ''
).trim();
const YOOLA_SENDER = String(
  process.env.YOOLA_SENDER || process.env.YOOLA_SENDER_ID || process.env.YOOLA_FROM || 'YoolaSMS'
).trim();

function smsConfigured() {
  return Boolean(YOOLA_API_KEY);
}

async function yoolaSms(path, payload) {
  if (!YOOLA_API_KEY) throw new Error('Yoola SMS is not configured on the server');
  const response = await fetch(`${YOOLA_BASE_URL}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ ...payload, api_key: YOOLA_API_KEY })
  });
  const text = await response.text();
  let body = {};
  try { body = JSON.parse(text); } catch { body = { raw: text }; }
  const status = String(body?.status || '').toLowerCase();
  if (!response.ok || body?.success === false || status === 'error' || status === 'failed') {
    const e = new Error(body?.message || body?.error || `Yoola request failed (${response.status})`);
    e.status = response.ok ? 502 : response.status;
    e.body = body;
    throw e;
  }
  return body;
}

// ---------------------------------------------------------------- routes

app.get('/health', (_req, res) => {
  res.json({
    ok: true,
    service: 'holidaylink-otp',
    smsProvider: 'yoola',
    smsProviderConfigured: smsConfigured(),
    firebaseConfigured: Boolean(serviceAccount),
    pushConfigured: Boolean(serviceAccount),
    cloudinaryConfigured: cloudinaryConfigured(),
    defaultCountryCode: DEFAULT_COUNTRY_CODE,
    otpTtlMinutes: OTP_TTL_MINUTES
  });
});

/**
 * Generate a code, SMS it through Yoola SMS, store only its hash in Firebase.
 * The number may then log in for the next 5 minutes after verifying.
 */
app.post('/otp/request', async (req, res) => {
  const phone = normalizePhone(req.body.phone);
  if (!isValidPhone(phone)) {
    return res.status(400).json({ error: 'INVALID_PHONE', message: 'Enter a valid phone number including your country code.' });
  }
  if (!serviceAccount) {
    return res.status(503).json({ error: 'OTP_UNAVAILABLE', message: 'Verification is not configured yet. Try again shortly.' });
  }
  const at = resendCooldown.get(phone);
  if (at && Date.now() - at < OTP_COOLDOWN_SECONDS * 1000) {
    return res.status(429).json({
      error: 'OTP_COOLDOWN',
      message: 'A code was just sent to this number. Please wait before requesting another one.',
      retryAfterSeconds: Math.ceil((at + OTP_COOLDOWN_SECONDS * 1000 - Date.now()) / 1000)
    });
  }

  const code = String(crypto.randomInt(100000, 1000000));
  let sent = null;
  try {
    sent = await yoolaSms('/send', {
      phone: phone.replace('+', ''),
      sender: YOOLA_SENDER,
      message: `Your HolidayLink verification code is ${code}. It expires in ${OTP_TTL_MINUTES} minutes.`
    });
  } catch (err) {
    console.error('[otp/request] sms provider error:', err.status || '', err.message);
    return res.status(502).json({ error: 'OTP_SEND_FAILED', message: 'We could not send the verification code right now. Please try again.' });
  }

  const expiresAt = admin.firestore.Timestamp.fromMillis(Date.now() + OTP_TTL_MINUTES * 60 * 1000);
  await db().collection('otpCodes').doc(phone).set({
    codeHash: codeHash(phone, code),
    expiresAt,
    attempts: 0,
    createdAt: admin.firestore.FieldValue.serverTimestamp()
  });

  resendCooldown.set(phone, Date.now());
  res.json({
    ok: true,
    phone,
    expiresInSeconds: OTP_TTL_MINUTES * 60,
    resendAfterSeconds: OTP_COOLDOWN_SECONDS,
    messageId: sent?.message_id || sent?.messageId || sent?.id || null
  });
});

/**
 * Verify the code. On success the number is logged in: existing Firebase user
 * (matched by phone, like the website login) or a newly created one, and the
 * response carries a Firebase custom token the app signs in with.
 */
app.post('/otp/verify', async (req, res) => {
  const phone = normalizePhone(req.body.phone);
  const code = String(req.body.pin ?? req.body.code ?? req.body.otp ?? '').replace(/\D/g, '');
  if (!isValidPhone(phone)) {
    return res.status(400).json({ error: 'INVALID_PHONE', message: 'Enter a valid phone number including your country code.' });
  }
  if (!/^\d{6}$/.test(code)) {
    return res.status(400).json({ error: 'INVALID_OTP', message: 'That code is incorrect or has expired. Check the SMS and try again.' });
  }
  if (!serviceAccount) {
    return res.status(503).json({ error: 'OTP_UNAVAILABLE', message: 'Verification is not configured yet. Try again shortly.' });
  }

  const ref = db().collection('otpCodes').doc(phone);
  const snap = await ref.get();
  if (!snap.exists) {
    return res.status(400).json({ error: 'OTP_SESSION_EXPIRED', message: 'That code has expired. Request a new code.' });
  }
  const doc = snap.data();
  const expired = !doc.expiresAt || doc.expiresAt.toMillis() <= Date.now();
  if (expired) {
    await ref.delete().catch(() => {});
    return res.status(400).json({ error: 'OTP_SESSION_EXPIRED', message: 'That code has expired. Request a new code.' });
  }
  if ((doc.attempts || 0) >= OTP_MAX_ATTEMPTS) {
    return res.status(429).json({ error: 'TOO_MANY_ATTEMPTS', message: 'Too many incorrect attempts. Request a new code and wait for the SMS.' });
  }
  const valid = crypto.timingSafeEqual(
    Buffer.from(codeHash(phone, code)),
    Buffer.from(String(doc.codeHash || ''))
  );
  if (!valid) {
    const attempts = (doc.attempts || 0) + 1;
    await ref.update({ attempts }).catch(() => {});
    return res.status(400).json({
      error: 'INVALID_OTP',
      message: 'That code is incorrect or has expired. Check the SMS and try again.',
      attemptsRemaining: Math.max(0, OTP_MAX_ATTEMPTS - attempts)
    });
  }

  // One-time use: the code dies the moment it works.
  await ref.delete().catch(() => {});

  // Same lookup the website login uses: existing users doc by phone.
  const found = await db().collection('users').where('phone', '==', phone).limit(1).get();
  let uid;
  let isNew = false;
  if (!found.empty) {
    uid = found.docs[0].id;
  } else {
    const created = await auth().createUser({ phoneNumber: phone });
    uid = created.uid;
    await db().collection('users').doc(uid).set({
      phone,
      phoneLogin: phone,
      name: '',
      username: '',
      email: '',
      activated: false,
      premium: false,
      balance: 0,
      bio: '',
      profilePic: null,
      online: false,
      favorites: [],
      blocked: [],
      createdAt: admin.firestore.FieldValue.serverTimestamp()
    });
    isNew = true;
  }

  const token = await auth().createCustomToken(uid);
  res.json({ ok: true, token, uid, isNew, phone });
});

// ---------------------------------------------------------------- push notifications

const PUSH_WINDOW_MS = 60_000;
const PUSH_MAX_PER_WINDOW = 90;
// Pushes are always sent. A phone that only LOOKS active (account switched, data turned off) used to lose them for good;
// the app itself stays quiet when the person is looking at that chat. Set PUSH_ACTIVE_WINDOW_MS to bring the old skipping back.
const PUSH_ACTIVE_WINDOW_MS = Number(process.env.PUSH_ACTIVE_WINDOW_MS ?? 0);
const pushHits = new Map();
setInterval(() => {
  const now = Date.now();
  for (const [uid, hits] of pushHits) {
    const fresh = hits.filter((t) => now - t < PUSH_WINDOW_MS);
    if (fresh.length) pushHits.set(uid, fresh);
    else pushHits.delete(uid);
  }
}, 60_000).unref();

/** Cheap in-memory guard so a stuck client cannot spin this endpoint. */
function pushAllowed(uid) {
  const now = Date.now();
  const hits = (pushHits.get(uid) || []).filter((t) => now - t < PUSH_WINDOW_MS);
  if (hits.length >= PUSH_MAX_PER_WINDOW) {
    pushHits.set(uid, hits);
    return false;
  }
  hits.push(now);
  pushHits.set(uid, hits);
  return true;
}

function bearer(req) {
  const raw = String((req.headers && req.headers.authorization) || '').trim();
  const match = /^Bearer\s+(.+)$/i.exec(raw);
  return match ? match[1].trim() : '';
}

/** Display name exactly like the app resolves it: `name`, then `displayName`. */
async function displayName(uid) {
  try {
    const snap = await db().collection('users').doc(uid).get();
    const doc = snap.data() || {};
    return String(doc.name || doc.displayName || '').trim() || 'HolidayLink user';
  } catch {
    return 'HolidayLink user';
  }
}

/** Profile picture address for the notification's large icon ('' when there is none). */
async function profilePhoto(uid) {
  try {
    const snap = await db().collection('users').doc(uid).get();
    const doc = snap.data() || {};
    // Honour "profile photo: nobody" so a hidden picture never leaks through a notification.
    const privacy = doc.privacy || {};
    // The app stores the choice as users/{uid}.privacy_profilePhoto (everyone / contacts / nobody).
    // Only 'everyone' may put the picture into a notification the recipient may not be allowed to see.
    const audience = String(doc.privacy_profilePhoto || 'everyone');
    if (audience !== 'everyone') return '';
    const url = String(doc.profilePic || doc.photoURL || doc.avatarUrl || '').trim();
    return /^https:\/\//i.test(url) && url.length < 900 ? url : '';
  } catch {
    return '';
  }
}

/** `lastSeen` may be a Firestore Timestamp, millis, or an ISO string. */
function lastSeenMillis(value) {
  if (!value) return 0;
  if (typeof value.toMillis === 'function') return value.toMillis();
  if (typeof value === 'number') return value;
  const parsed = Date.parse(String(value));
  return Number.isFinite(parsed) ? parsed : 0;
}

/**
 * Sends one high-priority FCM data message to every device on a user's row and
 * prunes tokens FCM reports as dead, so the list stays clean.
 *
 * `skipIfActive` drops the push when the recipient is demonstrably in the app
 * already (recent heartbeat), which stops tray duplicates while they are chatting.
 */
async function pushToUser(uid, data, ttlSeconds, skipIfActive) {
  const snap = await db().collection('users').doc(uid).get();
  if (!snap.exists) {
    console.log(`[push] skip ${uid}: no user document`);
    return { sent: 0, failed: 0, skipped: true };
  }
  const doc = snap.data() || {};

  if (skipIfActive && doc.online === true) {
    const fresh = Date.now() - lastSeenMillis(doc.lastSeen) < PUSH_ACTIVE_WINDOW_MS;
    if (fresh) {
      console.log(`[push] skip ${uid}: recipient already has the app open`);
      return { sent: 0, failed: 0, skipped: true };
    }
  }

  const tokens = Array.from(new Set(
    (doc.fcmTokens || []).filter((t) => typeof t === 'string' && t.length > 0)
  ));
  if (!tokens.length) {
    console.log(`[push] skip ${uid}: no registered device tokens (app never opened here, or tokens were revoked)`);
    return { sent: 0, failed: 0, skipped: true };
  }

  // The push carries BOTH a `notification` block and the raw `data`. Android draws the
  // notification itself while the app is closed or in the background (so the alert really
  // arrives without the app running), and the data payload travels with the tap intent so
  // the right conversation opens. When the app is alive the messaging service takes over
  // and draws it, which keeps the per-account label ("Account: ...") that the system block
  // cannot know about.
  // FCM data must be string -> string and may not use the reserved names `from`,
  // `notification`, `message_type` or anything starting with `google` / `gcm`. A single such
  // key makes Firebase reject the whole message, so they are dropped here for every caller.
  const cleanData = {};
  Object.keys(data).forEach((key) => {
    const lower = key.toLowerCase();
    if (lower === 'from' || lower === 'notification' || lower === 'message_type'
      || lower.startsWith('google') || lower.startsWith('gcm')) {
      console.warn(`[push] dropped reserved data key "${key}"`);
      return;
    }
    if (data[key] === undefined || data[key] === null) return;
    cleanData[key] = String(data[key]);
  });
  data = cleanData;

  const chatId = String(data.chatId || '');
  const tag = chatId ? `chat-${chatId}` : `call-${String(data.callId || '')}`;
  const channelId = data.type === 'call' ? 'hl_calls' : 'hl_messages';
  // The cross-platform notification block only knows title and body — every Android
  // specific setting (channel, icon, tag, sound) belongs to android.notification, and
  // Firebase rejects unknown fields.
  const notification = {
    title: String(data.title || 'HolidayLink'),
    body: String(data.body || '')
  };

  // DATA-ONLY (default): the app draws the notification itself, so it can show the sender's
  // profile picture and the Reply / Mark as read buttons, and can mark the message as
  // delivered (double tick) the moment it arrives — all of which an Android-drawn
  // `notification` block cannot do. Set PUSH_DATA_ONLY=false on the server to go back to
  // the old system-drawn notification if some phone model refuses background data pushes.
  const dataOnly = String(process.env.PUSH_DATA_ONLY || 'true').toLowerCase() !== 'false';
  const message = {
    tokens,
    data,
    android: { priority: 'high', ttl: ttlSeconds * 1000 },
    apns: { headers: { 'apns-priority': '10' } }
  };
  if (!dataOnly) {
    message.notification = notification;
    message.android.notification = {
      channel_id: channelId,
      icon: 'ic_stat_holidaylink',
      color: '#0B5CFF',
      tag,
      sound: 'default',
      default_vibrate_timings: true,
      default_sound: true,
      notification_priority: 'PRIORITY_HIGH'
    };
  }
  const result = await admin.messaging().sendEachForMulticast(message).catch((err) => {
    // Without this line a rejected FCM call looked exactly like a successful push.
    console.error(`[push] FCM send failed for ${uid}:`, err && err.message);
    return { successCount: 0, failureCount: tokens.length, responses: [] };
  });

  const dead = [];
  result.responses.forEach((r, i) => {
    if (r.success) return;
    const code = r.error && r.error.code;
    // Only these two mean "this token is gone". invalid-argument means the MESSAGE was
    // malformed, so deleting the token for it wiped every user's tokens (and every later
    // push then said "no registered device tokens").
    if (
      code === 'messaging/registration-token-not-registered'
      || code === 'messaging/invalid-registration-token'
    ) {
      dead.push(tokens[i]);
    }
  });
  if (dead.length) {
    await db().collection('users').doc(uid)
      .update({ fcmTokens: admin.firestore.FieldValue.arrayRemove(...dead) })
      .catch(() => {});
  }
  if (result.failureCount > 0) {
    const first = (result.responses || []).find((r) => !r.success);
    console.warn(
      `[push] ${uid}: sent ${result.successCount}/${tokens.length}, ` +
      `failed ${result.failureCount}` +
      (first && first.error
        ? ` (first: ${first.error.code} - ${String(first.error.message || '').slice(0, 300)})`
        : '') +
      (dead.length ? `; removed ${dead.length} dead token(s)` : '')
    );
  } else {
    console.log(`[push] ${uid}: delivered to ${result.successCount}/${tokens.length} device(s)`);
  }
  return { sent: result.successCount, failed: result.failureCount };
}

/**
 * POST /push/register — store this device's FCM token with the Admin SDK.
 *
 * The app also writes `users/{uid}.fcmTokens` directly, but that only works when the
 * deployed Firestore rules let an owner update their own row. This route bypasses the
 * rules, so background notifications keep working even with the website's older rules.
 *
 * Body: { token }. Auth: Firebase ID token (`Authorization: Bearer`).
 */
app.post('/push/register', async (req, res) => {
  if (!serviceAccount) {
    return res.status(503).json({ error: 'PUSH_UNAVAILABLE', message: 'Push is not configured on the server.' });
  }
  const idToken = bearer(req);
  if (!idToken) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  let user;
  try {
    user = await auth().verifyIdToken(idToken);
  } catch {
    return res.status(401).json({ error: 'UNAUTHENTICATED' });
  }
  const token = String(req.body.token || '').trim().slice(0, 4096);
  if (!token) return res.status(400).json({ error: 'NO_TOKEN' });
  try {
    await db().collection('users').doc(user.uid).set(
      {
        fcmTokens: admin.firestore.FieldValue.arrayUnion(token),
        fcmTokenAt: admin.firestore.FieldValue.serverTimestamp()
      },
      { merge: true }
    );
  } catch (err) {
    console.error('[push/register] store failed:', err.message);
    return res.status(500).json({ error: 'STORE_FAILED' });
  }
  console.log(`[push/register] stored a device token for ${user.uid}`);
  res.json({ ok: true });
});

/**
 * POST /push/send — "buzz the other side" for a message or an incoming call.
 *
 * The caller proves identity with a Firebase ID token (`Authorization: Bearer`).
 * Recipients are read from the chat/call document, never from the request body,
 * so a signed-in user can only alert people they are already talking to.
 *
 * Body: { chatId? , callId?, type? "message"|"call", title?, body?, id? }
 */
app.post('/push/send', async (req, res) => {
  if (!serviceAccount) {
    return res.status(503).json({ error: 'PUSH_UNAVAILABLE', message: 'Push is not configured on the server.' });
  }
  const idToken = bearer(req);
  if (!idToken) return res.status(401).json({ error: 'UNAUTHENTICATED' });

  let sender;
  try {
    sender = await auth().verifyIdToken(idToken);
  } catch {
    return res.status(401).json({ error: 'UNAUTHENTICATED' });
  }
  if (!pushAllowed(sender.uid)) {
    return res.status(429).json({ error: 'PUSH_RATE_LIMITED', message: 'Too many notifications in a short time.' });
  }

  const chatId = String(req.body.chatId || '').trim().slice(0, 200);
  const callId = String(req.body.callId || '').trim().slice(0, 200);
  if (!chatId && !callId) {
    return res.status(400).json({ error: 'NO_TARGET', message: 'Provide chatId or callId.' });
  }

  const preview = String(req.body.body || '').slice(0, 240);
  const idOverride = String(req.body.id || '').slice(0, 200);

  let recipients = [];
  let type = String(req.body.type || '') === 'call' ? 'call' : 'message';
  let title = String(req.body.title || '').slice(0, 120);
  let body = preview;
  let callKind = '';

  try {
    if (callId) {
      const call = await db().collection('calls').doc(callId).get();
      if (!call.exists) return res.status(404).json({ error: 'CALL_NOT_FOUND' });
      if (call.get('callerId') !== sender.uid) return res.status(403).json({ error: 'NOT_CALLER' });
      const callee = call.get('calleeId');
      if (callee) recipients = [callee];
      type = 'call';
      callKind = String(call.get('kind') || '') === 'video' ? 'video' : 'audio';
      if (!title) title = await displayName(sender.uid);
      if (!body) body = callKind === 'video' ? 'Incoming video call' : 'Incoming audio call';
    } else {
      const chat = await db().collection('chats').doc(chatId).get();
      if (!chat.exists) return res.status(404).json({ error: 'CHAT_NOT_FOUND' });
      const users = (chat.get('users') || []).filter((u) => typeof u === 'string');
      if (!users.includes(sender.uid)) return res.status(403).json({ error: 'NOT_A_MEMBER' });
      recipients = users.filter((u) => u !== sender.uid);
      if (recipients.length) {
        const groupName = String(chat.get('groupName') || '').trim();
        const senderName = await displayName(sender.uid);
        if (!title) title = groupName || senderName;
        // In a group the sender matters: "Alice: see you at 6".
        if (groupName && preview) body = `${senderName}: ${preview}`;
      }
    }
  } catch (err) {
    console.error('[push/send] lookup failed:', err.message);
    return res.status(500).json({ error: 'LOOKUP_FAILED' });
  }

  if (!title) title = 'HolidayLink';
  if (!body) body = type === 'call' ? 'Incoming call' : 'New message';
  if (!recipients.length) return res.json({ ok: true, recipients: 0, sent: 0, failed: 0, skipped: true });

  const senderPhoto = await profilePhoto(sender.uid);
  const data = {
    type,
    title,
    body,
    chatId: chatId || '',
    callId: callId || '',
    kind: callKind,
    senderName: await displayName(sender.uid),
    senderPhoto,
    // NOT `from`: that is a reserved word in FCM data messages and makes Firebase reject
    // every push with messaging/invalid-argument.
    senderId: sender.uid
  };
  if (idOverride) data.id = idOverride;

  // Calls are urgent and short-lived; messages can wait a day.
  const ttlSeconds = type === 'call' ? 60 : 7 * 24 * 3600;
  const results = await Promise.all(recipients.map((uid) =>
    // Never skip a message push just because presence looks "online". That flag is only
    // cleared by a clean onStop, so an app that was swiped away or killed can stay "online"
    // for minutes and the recipient hears nothing. The phone already suppresses a duplicate
    // alert while it is actually on screen (HolidayMessagingService checks AppPresence), so
    // always asking FCM is the reliable choice.
    // `forUid` lets a phone that holds several accounts label the notification with the
    // account it arrived for, the way WhatsApp marks its linked accounts.
    pushToUser(uid, { ...data, forUid: uid }, ttlSeconds, false)
      .catch((err) => {
        console.error(`[push/send] push failed for ${uid}:`, err && err.message);
        return { sent: 0, failed: 0, skipped: false };
      })
  ));

  let sent = 0;
  let failed = 0;
  let skipped = 0;
  results.forEach((r) => {
    sent += r.sent;
    failed += r.failed;
    if (r.skipped) skipped += 1;
  });

  res.json({ ok: true, recipients: recipients.length, sent, failed, skipped });
});


// ---------------------------------------------------------------- unread message reminder push sweep

const unreadReminderSent = new Map(); // key: chatId:uid -> ms
const REMIND_EVERY_MS = 60 * 60 * 1000; // sweep interval and per-chat re-remind cooldown
const REMIND_MAX_AGE_MS = 24 * 60 * 60 * 1000;
function remindKey(chatId, uid) { return `${chatId}:${uid}`; }
function canSendUnreadReminder(chatId, uid) {
  const k = remindKey(chatId, uid);
  const last = unreadReminderSent.get(k) || 0;
  if (Date.now() - last < REMIND_EVERY_MS) return false;
  unreadReminderSent.set(k, Date.now());
  return true;
}

async function sweepUnreadMessageReminders() {
  if (!serviceAccount) return { ok: false, reason: 'push_unavailable' };
  const cutoff = admin.firestore.Timestamp.fromMillis(Date.now() - REMIND_MAX_AGE_MS);
  const chats = await db().collection('chats').where('updatedAt', '>=', cutoff).limit(120).get();
  let sent = 0;
  let checked = 0;
  for (const chat of chats.docs) {
    const row = chat.data() || {};
    const users = Array.isArray(row.users) ? row.users.filter((u) => typeof u === 'string') : [];
    const lastSender = String(row.lastSenderId || '');
    const lastText = String(row.lastText || '').trim();
    const updatedAtMs = row.updatedAt && typeof row.updatedAt.toMillis === 'function' ? row.updatedAt.toMillis() : 0;
    if (!users.length || Date.now() - updatedAtMs > REMIND_MAX_AGE_MS) continue;
    for (const uid of users) {
      const unread = Number(row[`unread_${uid}`] || 0);
      if (!Number.isFinite(unread) || unread <= 0) continue;
      if (uid === lastSender) continue; // sender shouldn't be reminded
      checked += 1;
      if (!canSendUnreadReminder(chat.id, uid)) continue;
      const senderName = lastSender ? await displayName(lastSender) : 'HolidayLink';
      const groupName = String(row.groupName || '').trim();
      const title = groupName || senderName;
      const body = groupName ? `${senderName}: ${lastText || 'New message'}` : (lastText || 'You have unread messages');
      const result = await pushToUser(uid, {
        type: 'message',
        title,
        body: body.slice(0, 240),
        chatId: chat.id,
        senderName,
        senderId: lastSender,
        forUid: uid,
        id: `unread_${chat.id}_${uid}`
      }, 24 * 3600, false).catch(() => ({ sent: 0, failed: 0, skipped: false }));
      sent += (result && result.sent) || 0;
    }
  }
  return { ok: true, checked, sent };
}

app.post('/push/remind-unread', async (req, res) => {
  const secret = String(process.env.CRON_SECRET || process.env.PUSH_CRON_SECRET || '').trim();
  const got = String(req.header('x-cron-secret') || req.query.secret || '').trim();
  if (!secret || got !== secret) return res.status(401).json({ error: 'UNAUTHORIZED' });
  try {
    const result = await sweepUnreadMessageReminders();
    return res.json(result);
  } catch (err) {
    console.error('[push/remind-unread] sweep failed:', err && err.message);
    return res.status(500).json({ error: 'SWEEP_FAILED' });
  }
});

if (serviceAccount) {
  setInterval(() => {
    sweepUnreadMessageReminders().catch((err) => console.error('[push/remind-unread] interval failed:', err && err.message));
  }, REMIND_EVERY_MS);
}

// ---------------------------------------------------------------- encrypted cloud settings backup + email recovery verification

const BACKUP_EMAIL_TTL_MS = 10 * 60 * 1000;
const backupEmailHits = new Map();
const SMTP_HOST = String(process.env.SMTP_HOST || '').trim();
const SMTP_PORT = Number(process.env.SMTP_PORT || 587);
const SMTP_USER = String(process.env.SMTP_USER || '').trim();
const SMTP_PASS = String(process.env.SMTP_PASS || '').trim();
const SMTP_FROM = String(process.env.SMTP_FROM || SMTP_USER).trim();
const SMTP_SECURE = String(process.env.SMTP_SECURE || '').toLowerCase() === 'true' || SMTP_PORT === 465;
function smtpConfigured() { return Boolean(SMTP_HOST && SMTP_USER && SMTP_PASS && SMTP_FROM); }
function smtpTransport() {
  if (!smtpConfigured()) throw new Error('SMTP is not configured');
  return nodemailer.createTransport({ host: SMTP_HOST, port: SMTP_PORT, secure: SMTP_SECURE,
    auth: { user: SMTP_USER, pass: SMTP_PASS }, connectionTimeout: 12000, socketTimeout: 15000 });
}
function validEmail(value) {
  const email = String(value || '').trim().toLowerCase();
  return email.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ? email : '';
}
function backupCodeHash(uid, email, code) {
  return crypto.createHash('sha256').update(`${uid}:${email}:${code}`).digest('hex');
}
function backupEmailRateAllowed(uid) {
  const now = Date.now();
  const prev = backupEmailHits.get(uid) || 0;
  if (now - prev < 60_000) return false;
  backupEmailHits.set(uid, now);
  return true;
}

app.get('/backup/email/status', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const user = await verifyBearer(req);
  if (!user) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  const snap = await db().collection('users').doc(user.uid).get();
  const row = snap.data() || {};
  return res.json({ verified: Boolean(row.backupEmailVerifiedAt && row.backupEmail), email: row.backupEmail || '' });
});

app.post('/backup/email/start', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const user = await verifyBearer(req);
  if (!user) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  const email = validEmail(req.body.email);
  if (!email) return res.status(400).json({ error: 'INVALID_EMAIL', message: 'Enter a valid email address.' });
  if (!smtpConfigured()) return res.status(503).json({ error: 'SMTP_NOT_CONFIGURED', message: 'Email recovery is not configured on the server yet.' });
  if (!backupEmailRateAllowed(user.uid)) return res.status(429).json({ error: 'RATE_LIMITED', message: 'Wait one minute before requesting another code.' });
  const code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
  const ref = db().collection('backupEmailCodes').doc(user.uid);
  await ref.set({ email, codeHash: backupCodeHash(user.uid, email, code), attempts: 0, createdAt: Date.now(), expiresAt: Date.now() + BACKUP_EMAIL_TTL_MS });
  try {
    await smtpTransport().sendMail({
      from: SMTP_FROM, to: email, subject: 'HolidayLink backup verification code',
      text: `Your HolidayLink backup email verification code is ${code}. It expires in 10 minutes. If you did not request this, you can ignore this email.`,
      html: `<p>Your HolidayLink backup email verification code is:</p><p style="font-size:28px;font-weight:bold;letter-spacing:6px">${code}</p><p>It expires in 10 minutes. If you did not request this, ignore this email.</p>`
    });
  } catch (err) {
    await ref.delete().catch(() => {});
    console.error('[backup/email/start] SMTP send failed:', err.message);
    return res.status(502).json({ error: 'EMAIL_SEND_FAILED', message: 'Could not send the email. Check the SMTP settings on Render.' });
  }
  return res.json({ ok: true, message: 'Verification code sent.' });
});

app.post('/backup/email/verify', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const user = await verifyBearer(req);
  if (!user) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  const code = String(req.body.code || '').replace(/\D/g, '').slice(0, 6);
  if (code.length !== 6) return res.status(400).json({ error: 'INVALID_CODE', message: 'Enter the six-digit code.' });
  const ref = db().collection('backupEmailCodes').doc(user.uid);
  const snap = await ref.get();
  if (!snap.exists) return res.status(400).json({ error: 'CODE_EXPIRED', message: 'Request a new email code.' });
  const row = snap.data() || {};
  if (Number(row.expiresAt || 0) < Date.now()) {
    await ref.delete().catch(() => {});
    return res.status(400).json({ error: 'CODE_EXPIRED', message: 'Request a new email code.' });
  }
  if (Number(row.attempts || 0) >= 5) {
    await ref.delete().catch(() => {});
    return res.status(429).json({ error: 'TOO_MANY_ATTEMPTS', message: 'Too many attempts. Request a new code.' });
  }
  const expected = String(row.codeHash || '');
  const supplied = backupCodeHash(user.uid, String(row.email || ''), code);
  const a = Buffer.from(expected, 'hex'); const b = Buffer.from(supplied, 'hex');
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    await ref.update({ attempts: admin.firestore.FieldValue.increment(1) });
    return res.status(400).json({ error: 'INVALID_CODE', message: 'That code is not correct.' });
  }
  const email = String(row.email || '');
  await db().collection('users').doc(user.uid).set({ backupEmail: email, backupEmailVerifiedAt: admin.firestore.FieldValue.serverTimestamp() }, { merge: true });
  await ref.delete().catch(() => {});
  return res.json({ ok: true, email });
});

// The app encrypts the settings JSON with a passphrase before upload. The server only stores
// ciphertext and cannot read the settings or recover the passphrase.
app.put('/backup/cloud', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const user = await verifyBearer(req);
  if (!user) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  const doc = await db().collection('users').doc(user.uid).get();
  if (!doc.exists || !doc.get('backupEmailVerifiedAt') || !doc.get('backupEmail')) {
    return res.status(403).json({ error: 'EMAIL_NOT_VERIFIED', message: 'Verify a backup email first.' });
  }
  const encrypted = String(req.body.encrypted || '');
  const salt = String(req.body.salt || '');
  const iv = String(req.body.iv || '');
  if (encrypted.length < 16 || encrypted.length > 900_000 || salt.length > 100 || iv.length > 100) {
    return res.status(400).json({ error: 'INVALID_BACKUP', message: 'Backup data is invalid or too large.' });
  }
  await db().collection('userBackups').doc(user.uid).set({ encrypted, salt, iv, version: 1, updatedAt: admin.firestore.FieldValue.serverTimestamp() });
  return res.json({ ok: true, updatedAt: new Date().toISOString() });
});

app.get('/backup/cloud', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const user = await verifyBearer(req);
  if (!user) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  const doc = await db().collection('users').doc(user.uid).get();
  if (!doc.exists || !doc.get('backupEmailVerifiedAt')) return res.status(403).json({ error: 'EMAIL_NOT_VERIFIED', message: 'Verify a backup email first.' });
  const backup = await db().collection('userBackups').doc(user.uid).get();
  if (!backup.exists) return res.status(404).json({ error: 'BACKUP_NOT_FOUND', message: 'No cloud backup exists for this account yet.' });
  const row = backup.data() || {};
  return res.json({ encrypted: row.encrypted, salt: row.salt, iv: row.iv, version: row.version || 1, updatedAt: row.updatedAt?.toDate?.()?.toISOString?.() || null });
});

// ---------------------------------------------------------------- media uploads (Cloudinary)

/**
 * Video and document storage.
 *
 * The APK never holds a Cloudinary secret. It sends the raw bytes here with its Firebase
 * ID token; this service signs the Cloudinary request and returns the public HTTPS URL
 * that is written to Firestore. Images keep using imgbb, exactly like the website.
 *
 * Configure either:
 *   CLOUDINARY_CLOUD_NAME + CLOUDINARY_API_KEY + CLOUDINARY_API_SECRET  (signed upload)
 * or
 *   CLOUDINARY_CLOUD_NAME + CLOUDINARY_UPLOAD_PRESET                    (unsigned preset)
 */
const CLOUDINARY_CLOUD_NAME = String(process.env.CLOUDINARY_CLOUD_NAME || '').trim();
const CLOUDINARY_API_KEY = String(process.env.CLOUDINARY_API_KEY || '').trim();
const CLOUDINARY_API_SECRET = String(process.env.CLOUDINARY_API_SECRET || '').trim();
const CLOUDINARY_UPLOAD_PRESET = String(process.env.CLOUDINARY_UPLOAD_PRESET || '').trim();
const CLOUDINARY_FOLDER = String(process.env.CLOUDINARY_FOLDER || 'holidaylink').trim();

function cloudinaryConfigured() {
  if (!CLOUDINARY_CLOUD_NAME) return false;
  return Boolean(CLOUDINARY_UPLOAD_PRESET) || Boolean(CLOUDINARY_API_KEY && CLOUDINARY_API_SECRET);
}

// Largest single attachment (video, audio, document). It is streamed to a temporary file and
// sent to Cloudinary in chunks, so it never has to fit in this server's memory.
// Premium accounts get a higher ceiling.
const MEDIA_MAX_BYTES = 200 * 1024 * 1024;
const MEDIA_PREMIUM_MAX_BYTES = 500 * 1024 * 1024;
const CLOUDINARY_CHUNK_BYTES = 20 * 1024 * 1024;

/** Upload ceiling for an account: premium (or developer) accounts get the higher limit. */
async function mediaLimitFor(uid) {
  try {
    const snap = await db().collection('users').doc(String(uid || '')).get();
    const u = snap.data() || {};
    const now = Date.now();
    const premium = u.premiumLifetime === true || u.premiumDeveloper === true || Number(u.premiumUntil || 0) > now;
    if (premium) return MEDIA_PREMIUM_MAX_BYTES;
    const dev = await db().collection('devAccounts').doc(String(uid || '')).get().catch(() => null);
    if (dev && dev.exists) return MEDIA_PREMIUM_MAX_BYTES;
  } catch { /* fall through to the normal limit */ }
  return MEDIA_MAX_BYTES;
}

/** Writes the request body to a temp file, refusing anything over [maxBytes]. */
async function saveBodyToTemp(req, maxBytes) {
  const file = path.join(os.tmpdir(), `hl-upload-${crypto.randomUUID()}`);
  let size = 0;
  const counter = new Transform({
    transform(chunk, _encoding, callback) {
      size += chunk.length;
      if (size > maxBytes) {
        return callback(Object.assign(new Error('TOO_LARGE'), { code: 'TOO_LARGE' }));
      }
      callback(null, chunk);
    }
  });
  try {
    await pipeline(req, counter, fs.createWriteStream(file));
  } catch (err) {
    fs.unlink(file, () => {});
    throw err;
  }
  return { file, size };
}

/** Sends a file to Cloudinary (in 20 MB chunks when it is large) and returns its https URL. */
async function uploadFileToCloudinary(file, total, name, mimeType) {
  const timestamp = Math.floor(Date.now() / 1000);
  const authFields = () => {
    if (CLOUDINARY_UPLOAD_PRESET) return [['upload_preset', CLOUDINARY_UPLOAD_PRESET]];
    const folder = CLOUDINARY_FOLDER;
    const toSign = `folder=${folder}&timestamp=${timestamp}`;
    const signature = crypto.createHash('sha1').update(toSign + CLOUDINARY_API_SECRET).digest('hex');
    return [
      ['api_key', CLOUDINARY_API_KEY],
      ['timestamp', String(timestamp)],
      ['folder', folder],
      ['signature', signature]
    ];
  };
  const endpoint = `https://api.cloudinary.com/v1_1/${encodeURIComponent(CLOUDINARY_CLOUD_NAME)}/auto/upload`;
  const chunked = total > CLOUDINARY_CHUNK_BYTES;
  const uploadId = crypto.randomUUID();
  const handle = await fs.promises.open(file, 'r');
  try {
    let start = 0;
    let payload = {};
    while (start < total) {
      const end = Math.min(start + CLOUDINARY_CHUNK_BYTES, total) - 1;
      const length = end - start + 1;
      const buffer = Buffer.alloc(length);
      let filled = 0;
      while (filled < length) {
        const { bytesRead } = await handle.read(buffer, filled, length - filled, start + filled);
        if (bytesRead === 0) break;
        filled += bytesRead;
      }
      const form = new FormData();
      form.append('file', new Blob([buffer.subarray(0, filled)], { type: mimeType }), name);
      authFields().forEach(([key, value]) => form.append(key, value));
      const headers = chunked
        ? { 'X-Unique-Upload-Id': uploadId, 'Content-Range': `bytes ${start}-${end}/${total}` }
        : {};
      const response = await fetch(endpoint, { method: 'POST', body: form, headers });
      payload = await response.json().catch(() => ({}));
      if (!response.ok) {
        const message = String(payload?.error?.message || '');
        console.error('[cloudinary] upload failed', response.status, message || payload);
        throw Object.assign(new Error(message || 'UPLOAD_FAILED'), {
          code: /size|large|limit/i.test(message) ? 'CLOUDINARY_LIMIT' : 'UPLOAD_FAILED'
        });
      }
      start = end + 1;
    }
    if (!payload.secure_url) throw Object.assign(new Error('NO_URL'), { code: 'UPLOAD_FAILED' });
    return payload;
  } finally {
    await handle.close();
  }
}

app.post('/media/upload', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const user = await verifyBearer(req);
  if (!user) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  if (!cloudinaryConfigured()) {
    return res.status(503).json({
      error: 'CLOUDINARY_NOT_CONFIGURED',
      message: 'Video and document uploads are not configured on the server yet.'
    });
  }

  const rawName = String(req.header('X-Filename') || 'upload').replace(/[^\w.\- ]+/g, '_').slice(0, 120) || 'upload';
  const mimeType = String(req.header('X-Content-Type') || 'application/octet-stream').slice(0, 120);
  const maxBytes = await mediaLimitFor(user.uid);
  const limitMb = Math.round(maxBytes / (1024 * 1024));
  let saved = null;
  try {
    saved = await saveBodyToTemp(req, maxBytes);
    if (saved.size === 0) {
      return res.status(400).json({ error: 'EMPTY_UPLOAD', message: 'The file was empty.' });
    }
    const payload = await uploadFileToCloudinary(saved.file, saved.size, rawName, mimeType);
    return res.json({
      ok: true,
      url: payload.secure_url,
      secureUrl: payload.secure_url,
      publicId: payload.public_id || null,
      resourceType: payload.resource_type || null,
      bytes: payload.bytes || saved.size
    });
  } catch (err) {
    if (err?.code === 'TOO_LARGE') {
      return res.status(413).json({ error: 'TOO_LARGE', message: `That file is too large to upload (${limitMb} MB maximum).` });
    }
    if (err?.code === 'CLOUDINARY_LIMIT') {
      return res.status(413).json({
        error: 'CLOUDINARY_LIMIT',
        message: 'Your Cloudinary plan does not accept a file this big. Try a smaller video.'
      });
    }
    console.error('[cloudinary] upload error', err?.message || err);
    return res.status(502).json({
      error: 'UPLOAD_FAILED',
      message: 'The file could not be uploaded. Please try again.'
    });
  } finally {
    if (saved) fs.unlink(saved.file, () => {});
  }
});

// ---------------------------------------------------------------- in-app account switching

/**
 * A phone can hold two HolidayLink accounts and switch between them without a new SMS.
 *
 * Firebase Auth only ever has one signed-in user, so the app keeps a long-lived
 * *account token* per saved account and trades it for a fresh Firebase custom token.
 * Only its SHA-256 hash is stored, exactly like the OTP codes; the raw value never
 * leaves the phone that earned it.
 */
const LOGIN_TOKEN_TTL_MS = 180 * 24 * 60 * 60 * 1000;
const ACCOUNT_TOKEN_WINDOW_MS = 60 * 60 * 1000;
const ACCOUNT_TOKEN_MAX_PER_WINDOW = 10;
const accountTokenHits = new Map();

function loginTokenHash(raw) {
  return crypto.createHash('sha256').update(String(raw)).digest('hex');
}

/** Cheap per-user guard so a looping client cannot fill Firestore with token rows. */
function accountTokenAllowed(uid) {
  const now = Date.now();
  const hits = (accountTokenHits.get(uid) || []).filter((t) => now - t < ACCOUNT_TOKEN_WINDOW_MS);
  if (hits.length >= ACCOUNT_TOKEN_MAX_PER_WINDOW) {
    accountTokenHits.set(uid, hits);
    return false;
  }
  hits.push(now);
  accountTokenHits.set(uid, hits);
  return true;
}

setInterval(() => {
  const now = Date.now();
  for (const [uid, hits] of accountTokenHits) {
    const fresh = hits.filter((t) => now - t < ACCOUNT_TOKEN_WINDOW_MS);
    if (fresh.length) accountTokenHits.set(uid, fresh);
    else accountTokenHits.delete(uid);
  }
}, ACCOUNT_TOKEN_WINDOW_MS).unref();

/** The decoded ID token behind an `Authorization: Bearer` header, or null. */
async function verifyBearer(req) {
  const idToken = bearer(req);
  if (!idToken) return null;
  try {
    return await auth().verifyIdToken(idToken);
  } catch {
    return null;
  }
}

/**
 * POST /account/token — mint a long-lived account token for whoever is signed in now.
 *
 * Identity comes from the Firebase ID token (same as /push/send), so this can only ever
 * mint a token for the account that already holds the session.
 */
app.post('/account/token', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const decoded = await verifyBearer(req);
  if (!decoded) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  if (!accountTokenAllowed(decoded.uid)) {
    return res.status(429).json({ error: 'RATE_LIMITED', message: 'Please try again in a little while.' });
  }
  const accountToken = crypto.randomBytes(32).toString('hex');
  await db().collection('loginTokens').doc(loginTokenHash(accountToken)).set({
    uid: decoded.uid,
    phone: String(decoded.phone_number || ''),
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
    expiresAt: Date.now() + LOGIN_TOKEN_TTL_MS
  });
  res.json({ ok: true, accountToken });
});

/**
 * POST /account/switch — trade a stored account token for a fresh Firebase custom token.
 * This is what makes switching instant: no code, no SMS.
 */
app.post('/account/switch', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const raw = String(req.body.accountToken || '').trim();
  const invalid = (message) => ({ error: 'ACCOUNT_TOKEN_INVALID', message });
  if (!raw || raw.length > 200) {
    return res.status(400).json(invalid('Sign in to this account again.'));
  }
  const ref = db().collection('loginTokens').doc(loginTokenHash(raw));
  const snap = await ref.get();
  const doc = snap.exists ? snap.data() || {} : null;
  const expired = !doc || (doc.expiresAt && Number(doc.expiresAt) <= Date.now());
  if (expired) {
    if (doc) await ref.delete().catch(() => {});
    return res.status(401).json(invalid('Sign in to this account again.'));
  }
  const uid = String(doc.uid || '');
  if (!uid) return res.status(401).json(invalid('Sign in to this account again.'));

  const token = await auth().createCustomToken(uid);
  await ref.update({ lastUsedAt: admin.firestore.FieldValue.serverTimestamp() }).catch(() => {});
  res.json({ ok: true, token, uid, phone: String(doc.phone || '') });
});

/**
 * POST /account/revoke — "remove this account from the phone". Deletes the account token
 * and takes this device's FCM token off that account, so a phone that no longer lists an
 * account stops being notified for it.
 */
app.post('/account/revoke', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'UNAVAILABLE' });
  const raw = String(req.body.accountToken || '').trim();
  if (!raw || raw.length > 200) return res.status(400).json({ error: 'ACCOUNT_TOKEN_INVALID' });
  const ref = db().collection('loginTokens').doc(loginTokenHash(raw));
  const snap = await ref.get();
  if (!snap.exists) return res.json({ ok: true });
  const doc = snap.data() || {};
  const uid = String(doc.uid || '');
  const fcmToken = String(req.body.fcmToken || '').trim();
  await ref.delete().catch(() => {});
  if (uid && fcmToken) {
    await db().collection('users').doc(uid)
      .update({ fcmTokens: admin.firestore.FieldValue.arrayRemove(fcmToken) })
      .catch(() => {});
  }
  res.json({ ok: true });
});

// ---------------------------------------------------------------- in-app updates (admin-selected release only)

/** GET /app/latest - the JSON feed consumed by AppUpdater. Only the admin-pointed release. */
app.get('/app/latest', async (_req, res) => {
  try {
    const selected = await approvedRelease(db);
    if (!selected) return res.status(404).json({ error: 'NO_RELEASE', message: 'No active release selected by admin.' });
    res.json({
      versionName: selected.versionName,
      code: selected.code,
      url: selected.url,
      notes: selected.notes || '',
      publishedAt: selected.publishedAt || '',
      mandatory: selected.mandatory === true
    });
  } catch (err) {
    console.error('[app/latest]', err.message);
    res.status(503).json({ error: 'UPDATE_UNAVAILABLE', message: err.message });
  }
});


// ---------------------------------------------------------------- server-backed scheduled messages
// The phone creates an authenticated queue record; this process sends it when due, even if
// every client has been closed. Text is stored in the same Firestore message schema used by
// the Android client. Do not use this route for client-side encrypted payloads unless the
// app's encryption envelope is also carried in the queue record.
app.post('/schedule/create', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'SCHEDULE_UNAVAILABLE' });
  const idToken = bearer(req);
  if (!idToken) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  let sender;
  try { sender = await auth().verifyIdToken(idToken); }
  catch { return res.status(401).json({ error: 'UNAUTHENTICATED' }); }
  const chatId = String(req.body.chatId || '').trim().slice(0, 200);
  const id = String(req.body.id || crypto.randomUUID()).trim().slice(0, 120);
  const text = String(req.body.text || '').trim().slice(0, 2000);
  const atMs = Number(req.body.atMs || 0);
  if (!chatId || !/^[A-Za-z0-9_-]{1,120}$/.test(id) || !text || !Number.isFinite(atMs) || atMs < Date.now() + 5000 || atMs > Date.now() + 90 * 86400000) {
    return res.status(400).json({ error: 'INVALID_SCHEDULE' });
  }
  try {
    const chat = await db().collection('chats').doc(chatId).get();
    const members = chat.exists && Array.isArray(chat.get('users')) ? chat.get('users') : [];
    if (!members.includes(sender.uid)) return res.status(403).json({ error: 'NOT_CHAT_MEMBER' });
    await db().collection('scheduledMessages').doc(id).create({
      id, chatId, senderUid: sender.uid, text, atMs, status: 'pending', attempts: 0,
      createdAt: admin.firestore.FieldValue.serverTimestamp()
    });
    return res.json({ ok: true, id, atMs });
  } catch (err) {
    if (err.code === 6 || err.code === 'already-exists') return res.status(409).json({ error: 'SCHEDULE_EXISTS' });
    console.error('[schedule/create]', err.message);
    return res.status(500).json({ error: 'SCHEDULE_CREATE_FAILED' });
  }
});

app.post('/schedule/cancel', async (req, res) => {
  if (!serviceAccount) return res.status(503).json({ error: 'SCHEDULE_UNAVAILABLE' });
  const idToken = bearer(req);
  if (!idToken) return res.status(401).json({ error: 'UNAUTHENTICATED' });
  let sender;
  try { sender = await auth().verifyIdToken(idToken); }
  catch { return res.status(401).json({ error: 'UNAUTHENTICATED' }); }
  const id = String(req.body.id || '').trim().slice(0, 120);
  if (!id) return res.status(400).json({ error: 'NO_ID' });
  const ref = db().collection('scheduledMessages').doc(id);
  const snap = await ref.get();
  if (!snap.exists) return res.json({ ok: true });
  if (snap.get('senderUid') !== sender.uid) return res.status(403).json({ error: 'NOT_OWNER' });
  if (snap.get('status') !== 'pending') return res.status(409).json({ error: 'ALREADY_SENT' });
  await ref.delete();
  return res.json({ ok: true });
});

let scheduleDispatchBusy = false;
async function dispatchDueScheduledMessages() {
  if (!serviceAccount || scheduleDispatchBusy) return 0;
  scheduleDispatchBusy = true;
  let dueCount = 0;
  try {
    const snap = await db().collection('scheduledMessages').where('atMs', '<=', Date.now()).limit(100).get();
    dueCount = snap.docs.length;
    for (const job of snap.docs) {
      const item = job.data() || {};
      if (item.status !== 'pending' || Number(item.atMs || 0) > Date.now()) continue;
      try {
        const chatRef = db().collection('chats').doc(String(item.chatId || ''));
        // Fixed id: the phone also sends a due message itself when this server was asleep, and
        // both sides must produce the SAME stored message, never two.
        const msgRef = chatRef.collection('messages').doc(`sched_${job.id}`);
        let recipients = [];
        await db().runTransaction(async (tx) => {
          const [freshJob, chat, existing] = await Promise.all([tx.get(job.ref), tx.get(chatRef), tx.get(msgRef)]);
          if (!freshJob.exists || freshJob.get('status') !== 'pending' || Number(freshJob.get('atMs') || 0) > Date.now()) return;
          if (existing.exists) {
            // The phone already delivered it: just close the job (no second message, no push).
            tx.update(job.ref, { status: 'sent', sentAt: admin.firestore.Timestamp.now(), messageId: msgRef.id });
            return;
          }
          if (!chat.exists) throw new Error('CHAT_NOT_FOUND');
          const members = Array.isArray(chat.get('users')) ? chat.get('users') : [];
          const senderUid = String(freshJob.get('senderUid') || '');
          if (!members.includes(senderUid)) throw new Error('SENDER_NOT_MEMBER');
          const now = admin.firestore.Timestamp.now();
          const body = String(freshJob.get('text') || '').slice(0, 2000);
          const message = { senderId: senderUid, text: body, type: 'text', timestamp: now, read: false, delivered: false };
          tx.create(msgRef, message);
          const updates = { lastText: body.slice(0, 80), lastAt: now, updatedAt: now };
          recipients = members.filter((uid) => uid !== senderUid);
          for (const uid of recipients) updates[`unread_${uid}`] = (Number(chat.get(`unread_${uid}`) || 0) + 1);
          tx.update(chatRef, updates);
          tx.update(job.ref, { status: 'sent', sentAt: now, messageId: msgRef.id });
        });
        if (recipients.length) {
          const senderName = await displayName(String(item.senderUid || ''));
          await Promise.allSettled(recipients.map((uid) => pushToUser(uid, {
            type: 'message', title: senderName, body: String(item.text || '').slice(0, 180),
            chatId: String(item.chatId || ''), id: msgRef.id, forUid: uid
          }, 86400, false)));
        }
        console.log(`[schedule] dispatched ${job.id}`);
      } catch (err) {
        console.error(`[schedule] ${job.id} failed:`, err.message);
        await job.ref.update({ attempts: admin.firestore.FieldValue.increment(1), lastError: String(err.message).slice(0, 200) }).catch(() => {});
      }
    }
  } catch (err) { console.error('[schedule] dispatcher failed:', err.message); }
  finally { scheduleDispatchBusy = false; }
  return dueCount;
}
const adminApi = mountAdmin(app, { admin, db, pushToUser, normalizePhone });
mountAdminApi(app);
mountReleases(app, { db, guard: adminApi.guard });
mountPapers(app, { db, guard: adminApi.guard });
mountMonetise(app, { db, guard: adminApi.guard, admin, normalizePhone });
mountPesajetWebhook(app);
mountLinks(app, { admin, db, verifyBearer });
mountPreview(app, { verifyBearer });
mountDiscover(app, { admin, db, verifyBearer });
mountBots(app, { admin, db, pushToUser, adminGuard: adminApi.guard, verifyBearer, normalizePhone });
// Poll fast (10 s) only while jobs were due on the last poll; an empty queue backs off to a
// minute so an idle server is not paying a Firestore query 6 times a minute.
const SCHEDULE_POLL_FAST_MS = 10000;
const SCHEDULE_POLL_IDLE_MS = 60000;
async function pollScheduledMessages() {
  const due = await dispatchDueScheduledMessages().catch(() => 0);
  setTimeout(pollScheduledMessages, due > 0 ? SCHEDULE_POLL_FAST_MS : SCHEDULE_POLL_IDLE_MS).unref();
}
setTimeout(pollScheduledMessages, SCHEDULE_POLL_FAST_MS).unref();

// ---------------------------------------------------------------- public feed (app fallback when Firestore client reads are blocked)
app.get('/feed/public', async (_req, res) => {
  try {
    const s = await db().collection('posters').limit(120).get();
    const items = s.docs.map((d) => {
      const x = d.data() || {};
      return {
        id: d.id,
        title: String(x.title || ''),
        message: String(x.message || x.content || ''),
        content: String(x.content || ''),
        image: String(x.image || x.imageUrl || ''),
        videoUrl: String(x.videoUrl || ''),
        moreDetails: String(x.moreDetails || ''),
        category: String(x.category || 'announcement'),
        likes: Array.isArray(x.likes) ? x.likes.filter((v) => typeof v === 'string') : [],
        comments: Array.isArray(x.comments) ? x.comments : [],
        order: typeof x.order === 'number' ? x.order : null,
        timestamp: x.timestamp && typeof x.timestamp.toDate === 'function' ? x.timestamp.toDate().toISOString() : (x.timestamp || x.createdAt || null),
      };
    }).sort((a, b) => {
      const ao = typeof a.order === 'number' ? a.order : 999999;
      const bo = typeof b.order === 'number' ? b.order : 999999;
      if (ao !== bo) return ao - bo;
      return String(b.timestamp || '').localeCompare(String(a.timestamp || ''));
    });
    res.json({ items });
  } catch (e) {
    console.error('[feed/public]', e.message);
    res.status(500).json({ error: 'FAILED' });
  }
});

// ---------------------------------------------------------------- public store list (app fallback when Firestore client reads are blocked)
app.get('/store/public', async (_req, res) => {
  try {
    const s = await db().collection('products').limit(200).get();
    const stamp = (v) => (v && typeof v.toDate === 'function') ? v.toDate().toISOString() : (v || '');
    const items = s.docs.map((d) => {
      const x = d.data() || {};
      const price = Math.max(0, Number(x.price ?? x.priceMinor ?? 0));
      const priceMinorRaw = Number(x.priceMinor);
      return {
        id: d.id,
        title: String(x.title || x.name || ''),
        name: String(x.name || x.title || ''),
        description: String(x.description || ''),
        category: String(x.category || ''),
        price,
        priceMinor: Number.isFinite(priceMinorRaw) ? priceMinorRaw : Math.round(price * 100),
        currency: String(x.currency || 'TZS').toUpperCase().slice(0, 8),
        image: String(x.image || x.imageUrl || ''),
        imageUrl: String(x.imageUrl || x.image || ''),
        status: String(x.status || 'active'),
        stock: x.stock == null ? null : Number(x.stock),
        createdAt: stamp(x.createdAt),
        timestamp: stamp(x.timestamp || x.createdAt),
      };
    }).filter((v) => v.status !== 'archived' && v.status !== 'hidden')
      .sort((a, b) => String(b.createdAt || b.timestamp || '').localeCompare(String(a.createdAt || a.timestamp || '')));
    res.json({ items });
  } catch (e) {
    console.error('[store/public]', e.message);
    res.status(500).json({ error: 'FAILED' });
  }
});

// Legacy alias used by older Android builds (raw array shape).
app.get('/store/items', async (_req, res) => {
  try {
    const s = await db().collection('products').limit(200).get();
    const items = s.docs.map((d) => {
      const x = d.data() || {};
      const price = Math.max(0, Number(x.price ?? x.priceMinor ?? 0));
      return {
        id: d.id,
        title: String(x.title || x.name || ''),
        description: String(x.description || ''),
        price_minor: Number.isFinite(Number(x.priceMinor)) ? Number(x.priceMinor) : Math.round(price * 100),
        currency: String(x.currency || 'TZS').toUpperCase().slice(0, 8),
        image_url: String(x.imageUrl || x.image || ''),
      };
    });
    res.json(items);
  } catch (e) {
    console.error('[store/items]', e.message);
    res.status(500).json({ error: 'FAILED' });
  }
});

// ---------------------------------------------------------------- public video lessons (app fallback when Firestore client reads are blocked)
app.get('/videos/public', async (_req, res) => {
  try {
    const s = await db().collection('videos').limit(200).get();
    const stamp = (v) => (v && typeof v.toDate === 'function') ? v.toDate().toISOString() : (v || '');
    const items = s.docs.map((d) => {
      const x = d.data() || {};
      return {
        id: d.id,
        title: String(x.title || ''),
        description: String(x.description || ''),
        url: String(x.url || x.videoUrl || x.downloadUrl || ''),
        videoUrl: String(x.videoUrl || x.url || ''),
        downloadUrl: String(x.downloadUrl || x.url || ''),
        thumbnailUrl: String(x.thumbnailUrl || x.image || x.imageUrl || ''),
        category: String(x.category || ''),
        order: typeof x.order === 'number' ? x.order : null,
        createdAt: stamp(x.createdAt || x.timestamp),
        timestamp: stamp(x.timestamp || x.createdAt),
      };
    }).filter((v) => v.title || v.url)
      .sort((a, b) => {
        const ao = typeof a.order === 'number' ? a.order : 999999;
        const bo = typeof b.order === 'number' ? b.order : 999999;
        if (ao !== bo) return ao - bo;
        return String(b.timestamp || '').localeCompare(String(a.timestamp || ''));
      });
    res.json({ items });
  } catch (e) {
    console.error('[videos/public]', e.message);
    res.status(500).json({ error: 'FAILED' });
  }
});

// ---------------------------------------------------------------- public link previews (for web share pages / deep links)
// How many group members the share page shows as a preview. Kept small so one preview
// never turns a large group into dozens of Firestore reads.
const LINK_PREVIEW_MEMBERS = 6;

app.get('/link-preview/user/:id', async (req, res) => {
  try {
    const id = String(req.params.id || '').trim();
    if (!id) return res.status(400).json({ error: 'INVALID' });
    let snap = await db().collection('users').doc(id).get();
    if (!snap.exists) {
      const q = await db().collection('users').where('username', '==', id.toLowerCase()).limit(1).get();
      snap = q.docs[0] || snap;
    }
    if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND' });
    const d = snap.data() || {};
    if (d.banned === true) return res.status(404).json({ error: 'NOT_FOUND' });
    const photo = String(d.profilePic || d.photoURL || d.avatarUrl || d.photo || '').trim();
    // Banner: a picture (ImgBB) or a short live video/GIF (Cloudinary), set in the app.
    const banner = String(d.bannerUrl || d.banner || '').trim();
    const premium = d.premiumLifetime === true || d.premiumDeveloper === true || Number(d.premiumUntil || 0) > Date.now();
    const fx = premium ? String(d.nameEffect || '').toLowerCase() : '';
    res.json({
      id: snap.id,
      name: String(d.name || d.displayName || 'HolidayLink user'),
      username: String(d.username || ''),
      about: String(d.about || d.bio || ''),
      photo: /^https:\/\//i.test(photo) ? photo : '',
      banner: /^https:\/\//i.test(banner) && banner.length < 900 ? banner : '',
      premium,
      nameEffect: ['gold', 'aurora', 'sunset', 'emerald', 'ice'].includes(fx) ? fx : ''
    });
  } catch (e) { res.status(500).json({ error: 'FAILED' }); }
});

app.get('/link-preview/group/:id', async (req, res) => {
  try {
    const id = String(req.params.id || '').trim();
    if (!id) return res.status(400).json({ error: 'INVALID' });
    let snap = await db().collection('chats').doc(id).get();
    if (!snap.exists) {
      const q = await db().collection('chats').where('inviteCode', '==', id).limit(1).get();
      snap = q.docs[0] || snap;
    }
    if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND' });
    const d = snap.data() || {};
    if (d.isGroup !== true) return res.status(404).json({ error: 'NOT_FOUND' });
    const users = (Array.isArray(d.users) ? d.users : []).filter((u) => typeof u === 'string');
    const previewIds = users.slice(0, LINK_PREVIEW_MEMBERS);
    let members = [];
    try {
      const refs = previewIds.map((uid) => db().collection('users').doc(uid));
      const docs = refs.length ? await db().getAll(...refs) : [];
      members = docs.filter((doc) => doc.exists).map((doc) => {
        const u = doc.data() || {};
        if (u.banned === true) return null;
        const pic = String(u.profilePic || u.photoURL || u.avatarUrl || '').trim();
        const visible = String(u.privacy_profilePhoto || 'everyone') === 'everyone';
        return {
          id: doc.id,
          name: String(u.name || u.displayName || 'HolidayLink user'),
          photo: visible && /^https:\/\//i.test(pic) ? pic : '',
          online: u.online === true
        };
      }).filter(Boolean);
    } catch { members = []; }
    const photo = String(d.groupPic || d.groupPhoto || d.photoURL || d.groupIcon || d.photo || '').trim();
    res.json({
      id: snap.id,
      name: String(d.groupName || d.name || 'HolidayLink group'),
      about: String(d.groupDescription || d.description || ''),
      photo: /^https:\/\//i.test(photo) ? photo : '',
      memberCount: users.length,
      members,
      // True only when every member was read, so the page can trust the online count.
      memberPreviewComplete: users.length > 0 && users.length <= members.length,
      inviteCode: String(d.inviteCode || '')
    });
  } catch (e) { res.status(500).json({ error: 'FAILED' }); }
});

app.listen(PORT, '0.0.0.0', () => {
  console.log(`HolidayLink OTP service listening on 0.0.0.0:${PORT}`);
});
