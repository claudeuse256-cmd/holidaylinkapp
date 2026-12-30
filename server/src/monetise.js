// Access fee + Premium (monetisation). Additive module mounted from server.js.
//
// Everything is priced and settled in UGX. Payments reuse the same provider
// integration as papers.js (PesaJet env vars); the provider name is never
// shown in any UI. No secrets are hardcoded.
//
// Firestore layout:
//   settings/accessFee     { enabled, mode: 'one_time'|'subscription', amount, periodDays }
//   settings/premiumPlans  { plans: [{ id, label, days, price, lifetime, enabled }] }
//   settings/stickerLocks  { packs: { <packId>: { premium, stickers: { <file>: true } } } }
//   payments/{reference}   { uid, name, username, type, planId, label, days, lifetime, mode, amount,
//                            currency:'UGX', status, phone, reference, createdAt, paidAt, grantedBy }
//   users/{uid}            accessGranted/accessGrantedAt/accessGrantedBy, accessPaid/accessPaidAt,
//                          accessUntil, premium, premiumUntil, premiumLifetime, premiumDeveloper,
//                          premiumSince, premiumGiftFrom, premiumGiftAt, nameEffect, statusRing,
//                          favouriteStickers[]
//   stickerPacks/{id}      { title, premium, stickers: [{ file, title, premium, fileId }], createdAt }
//   stickerFiles/{fileId}  { data: '<lottie json text>', packId, file, createdAt }
//   supportTickets/{id}    { uid, name, username, message, priority: 'priority'|'normal', status, createdAt, createdAtMs }

import crypto from 'node:crypto';
import { BUNDLED_PACKS } from './stickerManifest.js';

const PAID_STATUSES = ['success', 'successful', 'paid', 'completed', 'complete'];
const FAILED_STATUSES = ['failed', 'cancelled', 'canceled', 'expired', 'declined'];
const DAY = 864e5;
const DEFAULT_BASE = 'https://payments.pesajet.com/api/v1';
const DEFAULT_CHECKOUT = 'https://pay.pesajet.com';
const DEFAULT_ACCESS = { enabled: false, mode: 'one_time', amount: 5000, periodDays: 30 };
const DEFAULT_PLANS = [
  { id: 'week', label: '1 Week', days: 7, price: 2000, lifetime: false, enabled: true },
  { id: 'month', label: '1 Month', days: 30, price: 5000, lifetime: false, enabled: true },
  { id: 'year', label: '1 Year', days: 365, price: 40000, lifetime: false, enabled: true },
  { id: 'lifetime', label: 'Lifetime', days: 0, price: 250000, lifetime: true, enabled: true },
];

const intIn = (v, min, max, dflt) => {
  const n = Math.round(Number(v));
  if (!Number.isFinite(n)) return dflt;
  return Math.min(max, Math.max(min, n));
};
const iso = (ms = Date.now()) => new Date(ms).toISOString();

// Premium look perks. The app carries the matching art; the server only stores/validates ids.
const NAME_EFFECTS = ['gold', 'aurora', 'sunset', 'emerald', 'ice'];
const STATUS_RINGS = ['gold', 'aurora', 'sunset', 'emerald', 'neon'];
const cleanLook = (v, list) => {
  const s = String(v || '').trim().toLowerCase();
  return list.includes(s) ? s : '';
};

export function mountMonetise(app, { db, guard, admin, normalizePhone }) {
  const FV = admin.firestore.FieldValue;
  const users = () => db().collection('users');
  const payments = () => db().collection('payments');
  const packs = () => db().collection('stickerPacks');
  const files = () => db().collection('stickerFiles');
  const supportTickets = () => db().collection('supportTickets');
  const accessFeeRef = () => db().collection('settings').doc('accessFee');
  const plansRef = () => db().collection('settings').doc('premiumPlans');
  const locksRef = () => db().collection('settings').doc('stickerLocks');
  const normPhone = typeof normalizePhone === 'function'
    ? normalizePhone
    : (p) => String(p || '').replace(/[^\d+]/g, '');
  const audit = (req, action, detail) => db().collection('adminAudit').add({
    by: req.admin?.sub || 'admin', action, detail: String(detail || '').slice(0, 200), at: iso(),
  }).catch(() => {});
  const wrap = (fn) => async (req, res) => {
    try { await fn(req, res); } catch (e) { console.error('[monetise/admin]', e.message); res.status(500).json({ error: 'SERVER', message: 'Something went wrong.' }); }
  };

  // ---------------------------------------------------------------- provider (same integration as papers.js)
  const baseUrl = () => String(process.env.PESAJET_BASE_URL || DEFAULT_BASE).replace(/\/+$/, '');
  const checkoutUrl = () => String(process.env.PESAJET_PUBLIC_URL || process.env.PESAJET_CHECKOUT_URL || DEFAULT_CHECKOUT).replace(/\/+$/, '');
  const key = () => String(process.env.PESAJET_API_KEY || process.env.PESAJET_SECRET_KEY || '').trim();
  const merchant = () => String(process.env.PESAJET_MERCHANT_ID || process.env.PESAJET_ACCOUNT_ID || '').trim();

  function headers(json = true) {
    const h = { Accept: 'application/json', 'User-Agent': 'HolidayLink-Server' };
    if (json) h['Content-Type'] = 'application/json';
    if (key()) {
      h.Authorization = /^(bearer |basic )/i.test(key()) ? key() : `Bearer ${key()}`;
      h['X-API-Key'] = key();
    }
    if (merchant()) h['X-Merchant-ID'] = merchant();
    return h;
  }

  function extractCheckout(data) {
    const candidates = [
      data?.checkout_url, data?.checkoutUrl, data?.payment_url, data?.paymentUrl,
      data?.url, data?.link, data?.data?.checkout_url, data?.data?.payment_url,
      data?.data?.url, data?.data?.link, data?.redirect_url, data?.redirectUrl,
      data?.response?.url, data?.response?.checkout_url,
    ];
    const found = candidates.find((v) => typeof v === 'string' && /^https?:\/\//i.test(v));
    return found || `${checkoutUrl()}/pay/${encodeURIComponent(String(data?.id || data?.reference || data?.txn_id || data?.data?.id || ''))}`;
  }

  function extractReference(data) {
    return String(data?.reference || data?.id || data?.txn_id || data?.transaction_id || data?.data?.id || data?.data?.reference || '').trim();
  }

  function signatureCandidates(req, body) {
    const values = [];
    for (const h of ['x-webhook-signature', 'x-pesajet-signature', 'x-signature']) {
      const v = req.headers[h];
      if (Array.isArray(v)) values.push(...v);
      else if (v) values.push(String(v));
    }
    if (body && typeof body.signature === 'string') values.push(body.signature);
    const out = [];
    for (const raw of values) {
      for (const part of String(raw).split(',')) {
        const trimmed = part.trim();
        if (!trimmed) continue;
        out.push(trimmed);
        const eq = trimmed.indexOf('=');
        if (eq > 0) out.push(trimmed.slice(eq + 1).trim());
      }
    }
    return [...new Set(out.filter(Boolean))];
  }

  function signatureOk(req) {
    const secret = String(process.env.PESAJET_WEBHOOK_SECRET || '').trim();
    if (!secret) return true; // no secret configured; rely on provider-only use and polling
    const b = req.body && typeof req.body === 'object' ? req.body : {};
    const candidates = signatureCandidates(req, b);
    if (!candidates.length) return false;
    const raw = typeof req.rawBody === 'string' ? req.rawBody : '';
    const { signature: _sig, ...clean } = b;
    const payloads = [];
    if (raw) payloads.push(raw);
    const reserialised = JSON.stringify(clean);
    if (!payloads.includes(reserialised)) payloads.push(reserialised);
    for (const payload of payloads) {
      const mac = crypto.createHmac('sha256', secret).update(payload);
      const expected = [mac.digest('hex')];
      const mac2 = crypto.createHmac('sha256', secret).update(payload);
      expected.push(mac2.digest('base64'));
      for (const expect of expected) {
        for (const got of candidates) {
          const a = Buffer.from(expect);
          const c = Buffer.from(got);
          if (a.length === c.length && crypto.timingSafeEqual(a, c)) return true;
        }
      }
    }
    return false;
  }

  // ---------------------------------------------------------------- config
  async function readAccessFee() {
    const s = await accessFeeRef().get();
    const d = s.data() || {};
    return {
      enabled: d.enabled === true,
      mode: d.mode === 'subscription' ? 'subscription' : 'one_time',
      amount: intIn(d.amount, 0, 100000000, DEFAULT_ACCESS.amount),
      periodDays: intIn(d.periodDays, 1, 3650, DEFAULT_ACCESS.periodDays),
    };
  }

  function sanitizePlans(list) {
    const out = [];
    const seen = new Set();
    (Array.isArray(list) ? list : []).slice(0, 12).forEach((raw, i) => {
      const p = raw && typeof raw === 'object' ? raw : {};
      const label = String(p.label || '').trim().slice(0, 40) || `Plan ${i + 1}`;
      let id = String(p.id || '').toLowerCase().replace(/[^a-z0-9_\-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 32)
        || label.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 32) || `plan-${i + 1}`;
      while (seen.has(id)) id = `${id.slice(0, 28)}-${i + 1}`;
      seen.add(id);
      const lifetime = p.lifetime === true;
      const days = lifetime ? 0 : intIn(p.days, 1, 3650, 30);
      out.push({
        id, label, days, lifetime,
        price: intIn(p.price, 0, 100000000, 0),
        enabled: p.enabled !== false,
      });
    });
    return out;
  }

  async function readPlans() {
    const s = await plansRef().get();
    const d = s.data();
    if (!d || !Array.isArray(d.plans) || !d.plans.length) return DEFAULT_PLANS.map((p) => ({ ...p }));
    return sanitizePlans(d.plans);
  }

  function publicPlans(plans) {
    const active = plans.filter((p) => p.enabled);
    const timed = active.filter((p) => !p.lifetime && p.days > 0 && p.price > 0);
    const rates = timed.map((p) => p.price / p.days);
    // Discount is measured against the shortest plan's price-per-day, so longer
    // plans automatically show how much cheaper they are per day.
    const base = rates.length ? Math.max(...rates) : 0;
    return active
      .map((p) => ({
        id: p.id, label: p.label, days: p.days, price: p.price, lifetime: p.lifetime,
        discount: (!p.lifetime && base > 0 && p.days > 0) ? Math.min(95, Math.max(0, Math.round((1 - (p.price / p.days) / base) * 100))) : 0,
      }))
      .sort((a, b) => (Number(a.lifetime) - Number(b.lifetime)) || (a.days - b.days));
  }

  // ---------------------------------------------------------------- entitlements
  function accessState(u, now) {
    const granted = u.accessGranted === true;
    const oneTime = u.accessPaid === true;
    const until = Number(u.accessUntil || 0);
    return { hasAccess: granted || oneTime || until > now, granted, oneTime, until, paidAt: u.accessPaidAt || '' };
  }

  function premiumState(u, now) {
    const lifetime = u.premiumLifetime === true;
    const developer = u.premiumDeveloper === true;
    const until = Number(u.premiumUntil || 0);
    const active = lifetime || developer || until > now;
    return {
      active, until, lifetime, developer,
      nameEffect: active ? cleanLook(u.nameEffect, NAME_EFFECTS) : '',
      statusRing: active ? cleanLook(u.statusRing, STATUS_RINGS) : '',
      giftFrom: active ? String(u.premiumGiftFrom || '') : '',
    };
  }

  async function grantAccess(uid, rec, now) {
    const ref = users().doc(uid);
    const u = (await ref.get()).data() || {};
    const stamp = iso(now);
    if (Number(rec.days) > 0) {
      // Subscription: access lasts a period and extends from any remaining time.
      const base = Math.max(now, Number(u.accessUntil || 0));
      await ref.set({ accessUntil: base + Math.max(1, Number(rec.days)) * DAY, accessPaidAt: stamp }, { merge: true });
    } else {
      // One-time: paid once, access stays forever.
      await ref.set({ accessPaid: true, accessPaidAt: stamp }, { merge: true });
    }
  }

  async function grantPremium(uid, rec, now) {
    const ref = users().doc(uid);
    const u = (await ref.get()).data() || {};
    const since = u.premiumSince || iso(now);
    const gift = rec.type === 'gift'
      ? { premiumGiftFrom: String(rec.name || 'A friend').slice(0, 60), premiumGiftAt: iso(now) }
      : {};
    if (rec.lifetime === true) {
      await ref.set({ premium: true, premiumLifetime: true, premiumSince: since, ...gift }, { merge: true });
    } else {
      const base = Math.max(now, Number(u.premiumUntil || 0));
      const until = base + Math.max(1, Number(rec.days || 0)) * DAY;
      await ref.set({ premium: true, premiumUntil: until, premiumSince: since, ...gift }, { merge: true });
    }
  }

  async function removeAccess(uid, by) {
    await users().doc(uid).set({
      accessGranted: FV.delete(), accessGrantedAt: FV.delete(), accessGrantedBy: FV.delete(),
      accessPaid: FV.delete(), accessPaidAt: FV.delete(), accessUntil: FV.delete(),
      accessRevokedAt: iso(), accessRevokedBy: by || 'admin',
    }, { merge: true });
  }

  /** Rebuilds premium entitlement from the user's paid, non-revoked premium payments and gifts received. */
  async function recomputePremium(uid) {
    const [boughtSnap, giftSnap] = await Promise.all([
      payments().where('uid', '==', uid).limit(300).get(),
      payments().where('toUid', '==', uid).limit(300).get().catch(() => null),
    ]);
    const bought = boughtSnap.docs.map((d) => ({ ...d.data(), reference: d.id }))
      .filter((p) => p.type === 'premium' && p.status === 'paid');
    const gifts = (giftSnap ? giftSnap.docs : []).map((d) => ({ ...d.data(), reference: d.id }))
      .filter((p) => p.type === 'gift' && p.status === 'paid');
    const list = [...bought, ...gifts]
      .sort((a, b) => (Date.parse(a.paidAt || a.createdAt || '') || 0) - (Date.parse(b.paidAt || b.createdAt || '') || 0));
    let until = 0, lifetime = false, since = '', giftFrom = '';
    for (const p of list) {
      const at = Date.parse(p.paidAt || p.createdAt || '') || Date.now();
      if (!since) since = iso(at);
      if (p.type === 'gift') giftFrom = String(p.name || 'A friend').slice(0, 60);
      if (p.lifetime === true) { lifetime = true; continue; }
      until = Math.max(at, until) + Math.max(1, Number(p.days || 0)) * DAY;
    }
    const u = (await users().doc(uid).get()).data() || {};
    const developer = u.premiumDeveloper === true;
    const patch = {
      premium: lifetime || developer || until > Date.now(),
      premiumUntil: until || FV.delete(),
      premiumLifetime: lifetime ? true : FV.delete(),
      premiumGiftFrom: giftFrom || FV.delete(),
      premiumGiftAt: giftFrom ? (u.premiumGiftAt || FV.delete()) : FV.delete(),
    };
    if (since) patch.premiumSince = since;
    await users().doc(uid).set(patch, { merge: true });
  }

  async function markPaid(reference, extra = {}) {
    const ref = payments().doc(reference);
    const snap = await ref.get();
    if (!snap.exists) return false;
    const d = snap.data() || {};
    if (d.status === 'paid' || d.status === 'revoked') return true;
    const now = Date.now();
    await ref.set({ status: 'paid', paidAt: iso(now), ...extra }, { merge: true });
    if (d.type === 'premium' && d.uid) await grantPremium(d.uid, d, now);
    else if (d.type === 'gift' && d.toUid) await grantPremium(d.toUid, d, now);
    else if (d.type === 'access' && d.uid) await grantAccess(d.uid, d, now);
    return true;
  }

  // ---------------------------------------------------------------- public: status
  app.get('/monetise/status/:uid', async (req, res) => {
    try {
      const uid = String(req.params.uid || '').trim();
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID' });
      const [uSnap, devSnap, fee, plans] = await Promise.all([
        users().doc(uid).get(), db().collection('devAccounts').doc(uid).get(), readAccessFee(), readPlans(),
      ]);
      const u = uSnap.data() || {};
      const now = Date.now();
      // Developers are premium automatically (also covers developers approved before this shipped).
      let premiumDeveloper = u.premiumDeveloper === true;
      if (devSnap.exists && !premiumDeveloper) {
        premiumDeveloper = true;
        await users().doc(uid).set({ premium: true, premiumDeveloper: true }, { merge: true }).catch(() => {});
      }
      const premium = premiumState({ ...u, premiumDeveloper }, now);
      // Lazy expiry: drop the public badge flag once time runs out.
      if (u.premium === true && !premium.active) {
        await users().doc(uid).set({ premium: false }, { merge: true }).catch(() => {});
      }
      res.json({
        currency: 'UGX',
        accessFee: fee,
        access: accessState(u, now),
        premium,
        plans: publicPlans(plans),
      });
    } catch (e) { console.error('[monetise/status]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  // ---------------------------------------------------------------- public: payments
  app.post('/monetise/pay/start', async (req, res) => {
    try {
      const uid = String(req.body?.uid || '').trim();
      const type = String(req.body?.type || '').trim();
      const planId = String(req.body?.planId || '').trim();
      const toUid = String(req.body?.toUid || '').trim();
      const phone = String(req.body?.phone || '').trim().replace(/[^\d+]/g, '');
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID', message: 'uid is required.' });
      if (!['access', 'premium', 'gift'].includes(type)) return res.status(400).json({ error: 'INVALID', message: 'Choose what to pay for.' });
      if (!phone) return res.status(400).json({ error: 'PHONE_REQUIRED', message: 'Enter the mobile money phone number.' });
      if (!/^\+?\d{9,15}$/.test(phone)) return res.status(400).json({ error: 'INVALID_PHONE', message: 'Enter a valid mobile money phone number.' });

      let amount = 0, label = '', days = 0, lifetime = false, mode = '';
      let toName = '', toUsername = '';
      if (type === 'gift') {
        if (!toUid || !/^[\w-]+$/.test(toUid) || toUid === uid) {
          return res.status(400).json({ error: 'INVALID', message: 'Choose a friend to gift Premium to.' });
        }
        const toSnap = await users().doc(toUid).get();
        if (!toSnap.exists) return res.status(404).json({ error: 'NOT_FOUND', message: 'That account no longer exists.' });
        const toUser = toSnap.data() || {};
        toName = String(toUser.name || 'A friend').slice(0, 60);
        toUsername = String(toUser.username || '').slice(0, 60);
        const plans = await readPlans();
        const plan = plans.find((p) => p.id === planId && p.enabled);
        if (!plan) return res.status(404).json({ error: 'PLAN_NOT_FOUND', message: 'That plan is not available.' });
        amount = Math.round(plan.price);
        label = `HolidayLink Premium gift - ${plan.label} for ${toName}`;
        lifetime = plan.lifetime === true;
        days = lifetime ? 0 : Math.max(1, Math.round(plan.days));
      } else if (type === 'access') {
        const fee = await readAccessFee();
        if (!fee.enabled) return res.status(400).json({ error: 'FEE_DISABLED', message: 'The access fee is not enabled.' });
        amount = Math.round(fee.amount);
        mode = fee.mode;
        days = mode === 'subscription' ? Math.max(1, Math.round(fee.periodDays)) : 0;
        label = mode === 'subscription'
          ? `HolidayLink access fee - ${days} day${days === 1 ? '' : 's'}`
          : 'HolidayLink access fee - one-time';
      } else {
        const plans = await readPlans();
        const plan = plans.find((p) => p.id === planId && p.enabled);
        if (!plan) return res.status(404).json({ error: 'PLAN_NOT_FOUND', message: 'That plan is not available.' });
        amount = Math.round(plan.price);
        label = `HolidayLink Premium - ${plan.label}`;
        lifetime = plan.lifetime === true;
        days = lifetime ? 0 : Math.max(1, Math.round(plan.days));
      }

      // A zero-priced access fee unlocks straight away without touching the payment provider.
      if (amount <= 0 && type === 'access') {
        await grantAccess(uid, { type, mode, days }, Date.now());
        return res.json({ free: true, reference: '', amount: 0, currency: 'UGX', type, label });
      }
      if (amount <= 0) return res.status(400).json({ error: 'FREE', message: 'This item is free.' });
      if (!key()) return res.status(503).json({ error: 'PAYMENTS_NOT_CONFIGURED', message: 'Payments are not configured on the server yet.' });

      const reference = `HL-${Date.now()}-${crypto.randomUUID().slice(0, 8)}`;
      const payload = {
        amount, currency: 'UGX', reference, phoneNumber: phone, description: label,
        metadata: { uid, type, planId: planId || null, toUid: toUid || null, app: 'holidaylink' },
      };
      if (merchant()) payload.merchant_id = merchant();

      const path = String(process.env.PESAJET_CREATE_PAYMENT_PATH || '/payments');
      const r = await fetch(`${baseUrl()}${path}`, { method: 'POST', headers: headers(), body: JSON.stringify(payload) });
      const text = await r.text();
      let data = {};
      try { data = JSON.parse(text); } catch { data = { raw: text }; }
      if (!r.ok) {
        console.error('[monetise/pay/start] provider failed', r.status, text.slice(0, 300));
        return res.status(502).json({ error: 'PAYMENT_PROVIDER_ERROR', message: 'Could not start the payment. Please try again.' });
      }
      const tx = data?.data && typeof data.data === 'object' && !Array.isArray(data.data) ? data.data : data;
      const txId = tx?.transactionId || tx?.transaction_id || data?.transactionId || data?.transaction_id || '';
      const fallbackTxnId = (tx?.id && String(tx.id) !== reference ? tx.id : '') || (data?.id && String(data.id) !== reference ? data.id : '');
      const providerTxnId = String(txId || fallbackTxnId || '').trim();
      const providerRef = String(tx?.reference || data?.reference || '').trim();
      const finalRef = reference;
      const u = (await users().doc(uid).get()).data() || {};
      await payments().doc(finalRef).set({
        uid, name: String(u.name || ''), username: String(u.username || ''),
        type, planId: planId || null, label, days, lifetime, mode: mode || null,
        toUid: type === 'gift' ? toUid : null, toName: type === 'gift' ? toName : null, toUsername: type === 'gift' ? toUsername : null,
        amount, currency: 'UGX', status: 'pending', phone, reference: finalRef,
        providerTxnId, providerReference: providerRef,
        createdAt: iso(),
      });
      // PesaJet has no callback URL on create, so nudge a server-side recheck in case the app closes.
      if (providerTxnId) setTimeout(() => reconcilePayment(finalRef).catch(() => {}), 45e3).unref?.();
      res.json({ checkoutUrl: extractCheckout(data), reference: finalRef, amount, currency: 'UGX', type, label });
    } catch (e) {
      console.error('[monetise/pay/start]', e.message);
      res.status(503).json({ error: 'PAYMENT_UNAVAILABLE', message: 'Could not start payment. Try again.' });
    }
  });

  async function fetchProviderStatus(providerTxnId) {
    if (!providerTxnId || !key()) return '';
    const path = process.env.PESAJET_VERIFY_PAYMENT_PATH
      ? String(process.env.PESAJET_VERIFY_PAYMENT_PATH).replace('{id}', encodeURIComponent(providerTxnId))
      : `${String(process.env.PESAJET_VERIFY_PAYMENT_PATH_PREFIX || '/payments/')}${encodeURIComponent(providerTxnId)}`;
    const r = await fetch(`${baseUrl()}${path}`, { headers: headers(false) });
    const text = await r.text();
    if (!r.ok) {
      console.error('[monetise/verify] provider', r.status, text.slice(0, 200));
      return '';
    }
    let data = {};
    try { data = JSON.parse(text); } catch { return ''; }
    const tx = data?.data && typeof data.data === 'object' && !Array.isArray(data.data) ? data.data : data;
    return String(tx.status || data.status || tx.payment_status || data.payment_status || tx.state || data.state || '').toLowerCase();
  }

  /** Asks PesaJet for the real transaction state and settles the payment record. */
  async function reconcilePayment(reference) {
    const ref = payments().doc(reference);
    const snap = await ref.get();
    if (!snap.exists) return { status: 'missing', type: '' };
    const cur = String(snap.get('status') || 'pending');
    const type = String(snap.get('type') || '');
    if (cur === 'paid' || cur === 'revoked' || cur === 'failed') return { status: cur, type };
    const txnId = String(snap.get('providerTxnId') || '').trim();
    const status = await fetchProviderStatus(txnId);
    if (PAID_STATUSES.includes(status)) {
      await markPaid(reference, { providerStatus: status });
      return { status: 'paid', type };
    }
    if (FAILED_STATUSES.includes(status)) {
      await ref.set({ status: 'failed', providerStatus: status }, { merge: true });
      return { status: 'failed', type };
    }
    return { status: cur, type };
  }

  app.post('/monetise/pay/verify', async (req, res) => {
    try {
      const reference = String(req.body?.reference || '').trim();
      if (!reference) return res.status(400).json({ error: 'INVALID' });
      const out = await reconcilePayment(reference);
      if (out.status === 'missing') return res.status(404).json({ error: 'NOT_FOUND' });
      res.json({ paid: out.status === 'paid', status: out.status, type: out.type });
    } catch (e) { console.error('[monetise/verify]', e.message); res.status(503).json({ error: 'FAILED' }); }
  });

  /** Finds a payment record from any reference a provider callback may send (ours, theirs or the transaction id). */
  async function findPaymentDoc(refs) {
    const uniq = [...new Set(refs.map((x) => String(x || '').trim()).filter(Boolean))].slice(0, 10);
    for (const r of uniq) {
      const snap = await payments().doc(r).get().catch(() => null);
      if (snap && snap.exists) return { id: snap.id, snap };
    }
    for (const field of ['providerTxnId', 'providerReference']) {
      for (const r of uniq) {
        const q = await payments().where(field, '==', r).limit(1).get().catch(() => null);
        if (q && !q.empty) return { id: q.docs[0].id, snap: q.docs[0] };
      }
    }
    return null;
  }

  app.post('/monetise/pay/webhook', async (req, res) => {
    try {
      if (!signatureOk(req)) {
        const sigHeaders = Object.keys(req.headers).filter((h) => h.includes('signature') || h.includes('webhook'));
        console.error('[monetise/webhook] invalid signature', {
          sigHeaders,
          hasRawBody: typeof req.rawBody === 'string' && req.rawBody.length > 0,
          rawLen: typeof req.rawBody === 'string' ? req.rawBody.length : 0,
          event: String(req.body?.event || ''),
        });
        return res.status(401).json({ error: 'INVALID_SIGNATURE' });
      }
      const b = req.body || {};
      const tx = b.data && typeof b.data === 'object' ? b.data : b;
      const event = String(b.event || b.type || '').toLowerCase();
      const status = String(b.status || tx.status || b.payment_status || tx.payment_status || b.state || tx.state || '').toLowerCase();
      const paid = event === 'payment.completed' || event === 'payment.success' || PAID_STATUSES.includes(status);
      const failed = event === 'payment.failed' || event === 'payment.expired' || FAILED_STATUSES.includes(status);
      const refs = [
        b.reference, tx.reference, b.external_reference, tx.external_reference,
        b.txn_id, tx.txn_id, b.transactionId, tx.transactionId, b.transaction_id, tx.transaction_id,
        tx.id, b.id,
      ];
      const found = await findPaymentDoc(refs);
      if (found) {
        if (paid) await markPaid(found.id, { raw: JSON.stringify(tx).slice(0, 2000) });
        else if (failed && found.snap.get('status') === 'pending') {
          await found.snap.ref.set({ status: 'failed' }, { merge: true });
        }
      }
      res.json({ ok: true });
    } catch (e) { console.error('[monetise/webhook]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  // Safety net: every 2 minutes settle any pending payment whose app polling stopped.
  let sweeping = false;
  async function sweepPendingPayments() {
    if (sweeping || !key()) return;
    sweeping = true;
    try {
      const snap = await payments().where('status', '==', 'pending').limit(100).get().catch(() => null);
      if (!snap) return;
      for (const d of snap.docs) {
        if (!String(d.get('providerTxnId') || '').trim()) continue;
        const t = Date.parse(d.get('createdAt') || '') || 0;
        if (t && Date.now() - t > 2 * DAY) continue;
        await reconcilePayment(d.id).catch(() => {});
      }
    } catch (e) { console.error('[monetise/sweep]', e.message); }
    finally { sweeping = false; }
  }
  setInterval(sweepPendingPayments, 120e3).unref?.();

  // ---------------------------------------------------------------- public: sticker favourites
  app.get('/monetise/favourites/:uid', async (req, res) => {
    try {
      const uid = String(req.params.uid || '').trim();
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID' });
      const s = await users().doc(uid).get();
      const list = s.get('favouriteStickers');
      res.json({ items: Array.isArray(list) ? list.filter((x) => typeof x === 'string').slice(0, 300) : [] });
    } catch (e) { res.status(500).json({ error: 'FAILED' }); }
  });

  app.post('/monetise/favourites/:uid', async (req, res) => {
    try {
      const uid = String(req.params.uid || '').trim();
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID' });
      const action = String(req.body?.action || '');
      const ref = users().doc(uid);
      if (action === 'set') {
        const refs = (Array.isArray(req.body?.refs) ? req.body.refs : []).filter((x) => typeof x === 'string').slice(0, 300);
        await ref.set({ favouriteStickers: refs }, { merge: true });
        return res.json({ ok: true, items: refs });
      }
      const item = String(req.body?.ref || '').trim().slice(0, 200);
      if (!item) return res.status(400).json({ error: 'INVALID' });
      if (action !== 'add' && action !== 'remove') return res.status(400).json({ error: 'INVALID' });
      const s = await ref.get();
      const cur = Array.isArray(s.get('favouriteStickers')) ? s.get('favouriteStickers').filter((x) => typeof x === 'string') : [];
      const next = action === 'add'
        ? (cur.includes(item) ? cur : [...cur, item]).slice(0, 300)
        : cur.filter((x) => x !== item);
      await ref.set({ favouriteStickers: next }, { merge: true });
      res.json({ ok: true, items: next });
    } catch (e) { console.error('[monetise/favourites]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  // ---------------------------------------------------------------- public: sticker packs (uploaded) + locks
  app.get('/monetise/stickers/packs', async (req, res) => {
    try {
      const [lockSnap, packSnap] = await Promise.all([
        locksRef().get(), packs().orderBy('createdAt', 'asc').limit(200).get(),
      ]);
      const locks = lockSnap.get('packs') || {};
      const host = `${req.protocol}://${req.get('host')}`;
      const out = packSnap.docs.map((d) => {
        const x = d.data() || {};
        return {
          id: d.id,
          title: String(x.title || ''),
          premium: x.premium === true,
          createdAt: String(x.createdAt || ''),
          stickers: (Array.isArray(x.stickers) ? x.stickers : []).map((s) => ({
            file: String(s.file || ''),
            title: String(s.title || ''),
            premium: s.premium === true,
            url: `${host}/monetise/stickers/file/${encodeURIComponent(String(s.fileId || ''))}`,
          })),
        };
      });
      res.json({ locks, packs: out });
    } catch (e) { console.error('[monetise/stickers/packs]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  app.get('/monetise/stickers/file/:id', async (req, res) => {
    try {
      const id = String(req.params.id || '');
      if (!/^[\w.\-]{1,120}$/.test(id)) return res.status(400).end();
      const s = await files().doc(id).get();
      if (!s.exists) return res.status(404).json({ error: 'NOT_FOUND' });
      res.set('Cache-Control', 'public, max-age=86400');
      res.type('application/json').send(String(s.get('data') || '{}'));
    } catch (e) { res.status(500).json({ error: 'FAILED' }); }
  });

  // ---------------------------------------------------------------- public: premium looks (name effects, status rings)
  app.post('/monetise/profile/perks', async (req, res) => {
    try {
      const uid = String(req.body?.uid || '').trim();
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID' });
      const ref = users().doc(uid);
      const snap = await ref.get();
      if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND' });
      const u = snap.data() || {};
      const now = Date.now();
      let premiumDeveloper = u.premiumDeveloper === true;
      if (!premiumDeveloper) {
        const dev = await db().collection('devAccounts').doc(uid).get().catch(() => null);
        premiumDeveloper = !!(dev && dev.exists);
      }
      const p = premiumState({ ...u, premiumDeveloper }, now);
      if (!p.active) {
        return res.status(403).json({ error: 'PREMIUM_REQUIRED', message: 'Name effects and status rings are part of HolidayLink Premium.' });
      }
      const nameEffect = cleanLook(req.body?.nameEffect, NAME_EFFECTS);
      const statusRing = cleanLook(req.body?.statusRing, STATUS_RINGS);
      await ref.set({
        nameEffect: nameEffect || FV.delete(),
        statusRing: statusRing || FV.delete(),
        looksUpdatedAt: iso(now),
      }, { merge: true });
      res.json({ ok: true, nameEffect, statusRing });
    } catch (e) { console.error('[monetise/profile/perks]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  app.get('/monetise/effects', async (_req, res) => {
    try {
      const [byName, byRing] = await Promise.all([
        users().where('nameEffect', 'in', NAME_EFFECTS).limit(400).get().catch(() => null),
        users().where('statusRing', 'in', STATUS_RINGS).limit(400).get().catch(() => null),
      ]);
      const found = new Map();
      for (const s of [byName, byRing]) {
        if (!s) continue;
        s.docs.forEach((d) => found.set(d.id, d));
      }
      const now = Date.now();
      const items = [];
      for (const [uid, d] of found) {
        const u = d.data() || {};
        const p = premiumState(u, now);
        if (!p.active) continue;
        if (!p.nameEffect && !p.statusRing) continue;
        items.push({ uid, nameEffect: p.nameEffect, statusRing: p.statusRing });
      }
      res.json({ items });
    } catch (e) { console.error('[monetise/effects]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  // ---------------------------------------------------------------- public: priority support
  app.post('/monetise/support', async (req, res) => {
    try {
      const uid = String(req.body?.uid || '').trim();
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID', message: 'Sign in first.' });
      const message = String(req.body?.message || '').trim();
      if (message.length < 3) return res.status(400).json({ error: 'INVALID', message: 'Write a short message so we can help.' });
      if (message.length > 2000) return res.status(400).json({ error: 'TOO_LONG', message: 'Please keep it under 2000 characters.' });
      const u = (await users().doc(uid).get()).data() || {};
      let premiumDeveloper = u.premiumDeveloper === true;
      if (!premiumDeveloper) {
        const dev = await db().collection('devAccounts').doc(uid).get().catch(() => null);
        premiumDeveloper = !!(dev && dev.exists);
      }
      const now = Date.now();
      const priority = premiumState({ ...u, premiumDeveloper }, now).active;
      const ref = await supportTickets().add({
        uid, name: String(u.name || ''), username: String(u.username || ''),
        message, priority: priority ? 'priority' : 'normal',
        status: 'open', createdAt: iso(now), createdAtMs: now,
      });
      res.json({
        ok: true, id: ref.id, priority: priority ? 'priority' : 'normal',
        message: priority
          ? 'Priority support: your message goes to the front of the queue and we reply as soon as possible.'
          : 'Message received. We reply as soon as possible.',
      });
    } catch (e) { console.error('[monetise/support]', e.message); res.status(500).json({ error: 'FAILED', message: 'Could not send your message. Try again.' }); }
  });

  // ---------------------------------------------------------------- admin: access fee
  app.get('/admin/monetise/access', guard, wrap(async (_req, res) => {
    res.json({ accessFee: await readAccessFee(), currency: 'UGX' });
  }));

  app.post('/admin/monetise/access', guard, wrap(async (req, res) => {
    const b = req.body || {};
    const fee = {
      enabled: b.enabled === true,
      mode: b.mode === 'subscription' ? 'subscription' : 'one_time',
      amount: intIn(b.amount, 0, 100000000, DEFAULT_ACCESS.amount),
      periodDays: intIn(b.periodDays, 1, 3650, DEFAULT_ACCESS.periodDays),
    };
    await accessFeeRef().set({ ...fee, updatedAt: iso() }, { merge: true });
    audit(req, 'monetise.access.save', `${fee.enabled ? 'on' : 'off'} ${fee.mode} ${fee.amount} UGX / ${fee.periodDays}d`);
    res.json({ ok: true, accessFee: fee, currency: 'UGX' });
  }));

  // ---------------------------------------------------------------- admin: premium plans
  app.get('/admin/monetise/plans', guard, wrap(async (_req, res) => {
    res.json({ plans: await readPlans(), currency: 'UGX' });
  }));

  app.post('/admin/monetise/plans', guard, wrap(async (req, res) => {
    const raw = Array.isArray(req.body?.plans) ? req.body.plans : null;
    if (!raw || !raw.length) return res.status(400).json({ error: 'INVALID', message: 'Add at least one plan.' });
    const plans = sanitizePlans(raw);
    await plansRef().set({ plans, updatedAt: iso() }, { merge: true });
    audit(req, 'monetise.plans.save', `${plans.length} plans`);
    res.json({ ok: true, plans, currency: 'UGX' });
  }));

  // ---------------------------------------------------------------- admin: stickers
  app.get('/admin/monetise/stickers', guard, wrap(async (_req, res) => {
    const [lockSnap, packSnap] = await Promise.all([
      locksRef().get(), packs().orderBy('createdAt', 'asc').limit(200).get(),
    ]);
    const locks = lockSnap.get('packs') || {};
    const bundled = BUNDLED_PACKS.map((p) => {
      const l = locks[p.id] || {};
      return {
        id: p.id, title: p.title, premium: l.premium === true,
        stickers: p.files.map((f) => ({ file: f.file, title: f.title, premium: l.stickers?.[f.file] === true })),
      };
    });
    const uploads = packSnap.docs.map((d) => {
      const x = d.data() || {};
      return {
        id: d.id, title: String(x.title || ''), premium: x.premium === true, createdAt: String(x.createdAt || ''),
        stickers: (Array.isArray(x.stickers) ? x.stickers : []).map((s) => ({ file: s.file, title: s.title || '', premium: s.premium === true })),
      };
    });
    res.json({ bundled, uploads });
  }));

  app.post('/admin/monetise/stickers/locks', guard, wrap(async (req, res) => {
    const src = req.body?.packs && typeof req.body.packs === 'object' ? req.body.packs : {};
    const clean = {};
    for (const [pid, v] of Object.entries(src)) {
      if (!/^[a-z0-9_\-]{1,60}$/i.test(pid) || !v || typeof v !== 'object') continue;
      const stickers = {};
      if (v.stickers && typeof v.stickers === 'object') {
        Object.entries(v.stickers).slice(0, 400).forEach(([f, b]) => {
          if (b === true && /^[\w.\-]{1,80}$/.test(f)) stickers[f] = true;
        });
      }
      if (v.premium === true || Object.keys(stickers).length) clean[pid] = { premium: v.premium === true, stickers };
    }
    await locksRef().set({ packs: clean, updatedAt: iso() }, { merge: true });
    audit(req, 'monetise.stickers.locks', Object.keys(clean).join(','));
    res.json({ ok: true, packs: clean });
  }));

  // Create an uploaded pack, or add stickers / flip flags on an existing one.
  app.post('/admin/monetise/stickers/pack', guard, wrap(async (req, res) => {
    const b = req.body || {};
    const items = Array.isArray(b.stickers) ? b.stickers.slice(0, 120) : null;
    if (!items) return res.status(400).json({ error: 'INVALID', message: 'stickers[] is required.' });
    const titleIn = String(b.title || '').trim().slice(0, 40);
    let id = String(b.id || '').trim();
    let existing = null;
    if (id) {
      if (!/^[\w\-]{1,80}$/.test(id)) return res.status(400).json({ error: 'INVALID', message: 'Bad pack id.' });
      const s = await packs().doc(id).get();
      if (!s.exists) return res.status(404).json({ error: 'NOT_FOUND', message: 'Pack not found.' });
      existing = s.data() || {};
    } else {
      if (!titleIn) return res.status(400).json({ error: 'INVALID', message: 'Pack title is required.' });
      const slug = titleIn.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 24) || 'pack';
      id = `up-${slug}-${crypto.randomBytes(3).toString('hex')}`;
    }

    // Validate everything before writing anything so a bad file never leaves a half pack behind.
    const ops = [];
    for (const raw of items) {
      const it = raw && typeof raw === 'object' ? raw : {};
      const data = typeof it.data === 'string' ? it.data : '';
      const flag = it.premium === true || it.premium === 'true';
      if (data) {
        if (data.length > 700000) return res.status(413).json({ error: 'TOO_BIG', message: 'One sticker is larger than 700 KB. Use smaller Lottie files.' });
        try { JSON.parse(data); } catch { return res.status(400).json({ error: 'INVALID', message: 'A sticker file is not valid Lottie JSON.' }); }
        const name = (String(it.file || '').trim().slice(0, 80) || `sticker_${ops.length + 1}.json`);
        ops.push({
          kind: 'file', name,
          title: (String(it.title || '').trim().slice(0, 60) || name.replace(/\.json$/i, '')).slice(0, 60),
          premium: flag, data, fileId: `${id}__${name.replace(/[^\w.\-]/g, '_')}`,
        });
      } else if (it.file) {
        ops.push({ kind: 'flag', name: String(it.file).trim(), premium: flag, title: typeof it.title === 'string' ? it.title.trim().slice(0, 60) : '' });
      }
    }

    const packStickers = Array.isArray(existing?.stickers) ? [...existing.stickers] : [];
    let added = 0;
    for (const op of ops) {
      if (op.kind === 'file') {
        await files().doc(op.fileId).set({ data: op.data, packId: id, file: op.name, createdAt: iso() });
        const entry = { file: op.name, title: op.title, premium: op.premium, fileId: op.fileId };
        const idx = packStickers.findIndex((x) => x.file === op.name);
        if (idx >= 0) packStickers[idx] = entry; else packStickers.push(entry);
        added++;
      } else {
        const idx = packStickers.findIndex((x) => x.file === op.name);
        if (idx >= 0) {
          packStickers[idx] = { ...packStickers[idx], premium: op.premium };
          if (op.title) packStickers[idx].title = op.title;
        }
      }
    }
    if (!packStickers.length) return res.status(400).json({ error: 'INVALID', message: 'Add at least one sticker file (.json).' });

    let packPremium = existing ? existing.premium === true : false;
    if (b.premium !== undefined) packPremium = b.premium === true || b.premium === 'true';
    const pack = {
      title: titleIn || String(existing?.title || 'Stickers'),
      premium: packPremium,
      stickers: packStickers,
      createdAt: existing?.createdAt || iso(),
      updatedAt: iso(),
    };
    await packs().doc(id).set(pack, { merge: true });
    audit(req, 'monetise.stickers.pack', `${id} +${added}`);
    res.json({
      ok: true, id, added, count: packStickers.length,
      pack: { id, title: pack.title, premium: pack.premium, createdAt: pack.createdAt, stickers: packStickers.map((s) => ({ file: s.file, title: s.title, premium: s.premium === true })) },
    });
  }));

  app.post('/admin/monetise/stickers/pack/delete', guard, wrap(async (req, res) => {
    const id = String(req.body?.id || '').trim();
    if (!/^[\w\-]{1,80}$/.test(id)) return res.status(400).json({ error: 'INVALID' });
    const s = await packs().doc(id).get();
    if (!s.exists) return res.json({ ok: true });
    const ids = (Array.isArray(s.get('stickers')) ? s.get('stickers') : []).map((x) => x.fileId).filter(Boolean);
    for (let i = 0; i < ids.length; i += 400) {
      const batch = db().batch();
      ids.slice(i, i + 400).forEach((fid) => batch.delete(files().doc(String(fid))));
      await batch.commit();
    }
    await packs().doc(id).delete();
    audit(req, 'monetise.stickers.delete', id);
    res.json({ ok: true });
  }));

  // ---------------------------------------------------------------- admin: accounts (access overrides)
  const seenMs = (v) => {
    if (!v) return 0;
    if (typeof v.toMillis === 'function') return v.toMillis();
    if (typeof v === 'number') return v;
    const t = Date.parse(String(v));
    return Number.isFinite(t) ? t : 0;
  };
  app.get('/admin/monetise/users', guard, wrap(async (req, res) => {
    const q = String(req.query.q || '').trim().slice(0, 80);
    const found = new Map();
    const add = (d) => { if (d && d.exists && !found.has(d.id)) found.set(d.id, d); };
    if (!q) {
      // Firestore sorts strings above timestamps, so a bare orderBy('lastSeen', 'desc')
      // lets legacy docs with string/odd lastSeen values crowd out real accounts.
      const cut = admin.firestore.Timestamp.fromMillis(Date.now() - 90 * DAY);
      const recent = await users().where('lastSeen', '>=', cut).limit(150).get().catch(() => null);
      (recent ? recent.docs : []).forEach(add);
      if (found.size < 10) {
        const page = await users().limit(600).get().catch(() => null);
        (page ? page.docs : [])
          .map((d) => ({ d, t: seenMs(d.get('lastSeen')) }))
          .sort((a, b) => b.t - a.t)
          .slice(0, 100)
          .forEach((x) => add(x.d));
      }
    } else {
      const username = q.replace(/^@/, '').toLowerCase();
      const tasks = [];
      if (/^[+\d][\d\s\-()+]{5,}$/.test(q)) tasks.push(users().where('phone', '==', normPhone(q)).limit(5).get());
      if (username) {
        tasks.push(users().where('username', '==', username).limit(5).get());
        tasks.push(users().where('username', '>=', username).where('username', '<=', username + '\uf8ff').limit(10).get());
      }
      const pref = q.replace(/^@/, '');
      for (const p of new Set([pref, pref.charAt(0).toUpperCase() + pref.slice(1)])) {
        if (p) tasks.push(users().where('name', '>=', p).where('name', '<=', p + '\uf8ff').limit(10).get());
      }
      if (/^[A-Za-z0-9_-]{6,128}$/.test(q)) tasks.push(users().doc(q).get());
      const results = await Promise.all(tasks.map((t) => t.catch(() => null)));
      for (const s of results) {
        if (!s) continue;
        if (s.docs) s.docs.forEach((d) => { if (d.exists) found.set(d.id, d); });
        else if (s.exists) found.set(s.id, s);
      }
      if (found.size < 5 && q.length >= 3) {
        const needle = q.replace(/^@/, '').toLowerCase();
        const digits = needle.replace(/[^\d]/g, '');
        const page = await users().limit(600).get().catch(() => null);
        (page ? page.docs : []).forEach((d) => {
          const u = d.data() || {};
          const phone = String(u.phone || '').replace(/[^\d]/g, '');
          if (String(u.name || '').toLowerCase().includes(needle)
            || String(u.username || '').toLowerCase().includes(needle)
            || (digits.length >= 3 && phone.includes(digits))) add(d);
        });
      }
    }
    const now = Date.now();
    const docs = [...found.values()]
      .sort((a, b) => seenMs(b.data()?.lastSeen) - seenMs(a.data()?.lastSeen))
      .slice(0, 150);
    const items = docs.map((d) => {
      const u = d.data() || {};
      const a = accessState(u, now), p = premiumState(u, now);
      return {
        uid: d.id, name: String(u.name || ''), username: String(u.username || ''), phone: String(u.phone || ''),
        photo: String(u.profilePic || ''), lastSeen: seenMs(u.lastSeen),
        access: { hasAccess: a.hasAccess, granted: a.granted, oneTime: a.oneTime, until: a.until },
        premium: { active: p.active, until: p.until, lifetime: p.lifetime, developer: p.developer, nameEffect: p.nameEffect, statusRing: p.statusRing, giftFrom: p.giftFrom },
      };
    });
    res.json({ items, count: items.length });
  }));

  app.post('/admin/monetise/users/access', guard, wrap(async (req, res) => {
    const uid = String(req.body?.uid || '').trim();
    const action = String(req.body?.action || '');
    if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID' });
    const ref = users().doc(uid);
    if (action === 'grant') {
      await ref.set({ accessGranted: true, accessGrantedAt: iso(), accessGrantedBy: req.admin?.sub || 'admin' }, { merge: true });
    } else if (action === 'remove') {
      await removeAccess(uid, req.admin?.sub || 'admin');
    } else return res.status(400).json({ error: 'INVALID' });
    audit(req, 'monetise.user.access.' + action, uid);
    const snap = await ref.get();
    if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND' });
    const u = snap.data() || {};
    res.json({ ok: true, uid, access: accessState(u, Date.now()), premium: premiumState(u, Date.now()) });
  }));

  // ---------------------------------------------------------------- admin: fees / payments ledger
  app.get('/admin/monetise/payments', guard, wrap(async (req, res) => {
    const snap = await payments().orderBy('createdAt', 'desc').limit(200).get();
    const all = snap.docs.map((d) => {
      const p = d.data() || {};
      return {
        reference: d.id, uid: String(p.uid || ''), name: String(p.name || ''), username: String(p.username || ''),
        type: String(p.type || ''), planId: p.planId || null, label: String(p.label || ''),
        mode: p.mode || null, days: Number(p.days || 0), lifetime: p.lifetime === true,
        toUid: String(p.toUid || ''), toName: String(p.toName || ''), toUsername: String(p.toUsername || ''),
        amount: Number(p.amount || 0), currency: 'UGX', status: String(p.status || 'pending'),
        phone: String(p.phone || ''), createdAt: String(p.createdAt || ''), paidAt: String(p.paidAt || ''),
        grantedBy: String(p.grantedBy || ''), revokedAt: String(p.revokedAt || ''),
      };
    });

    const now = new Date();
    const nowMs = now.getTime();
    const startOfDay = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
    const weekAgo = nowMs - 7 * DAY;
    const startOfMonth = new Date(now.getFullYear(), now.getMonth(), 1).getTime();
    const totals = {
      today: 0, week: 0, month: 0, all: 0, paidCount: 0, pendingCount: 0, pendingAmount: 0,
      accessTotal: 0, premiumTotal: 0, giftTotal: 0, giftCount: 0,
    };
    for (const p of all) {
      if (p.status === 'paid') {
        const t = Date.parse(p.paidAt || p.createdAt || '') || 0;
        totals.all += p.amount; totals.paidCount++;
        if (t >= startOfDay) totals.today += p.amount;
        if (t >= weekAgo) totals.week += p.amount;
        if (t >= startOfMonth) totals.month += p.amount;
        if (p.type === 'access') totals.accessTotal += p.amount;
        else if (p.type === 'premium') totals.premiumTotal += p.amount;
        else if (p.type === 'gift') { totals.giftTotal += p.amount; totals.giftCount++; }
      } else if (p.status === 'pending') {
        totals.pendingCount++; totals.pendingAmount += p.amount;
      }
    }

    const filter = String(req.query.filter || 'all');
    const q = String(req.query.q || '').trim().toLowerCase();
    const fromMs = Number(req.query.fromMs || 0) || 0;
    const toMs = Number(req.query.toMs || 0) || 0;
    let items = all;
    if (filter === 'access' || filter === 'premium' || filter === 'gift') items = items.filter((p) => p.type === filter);
    else if (['paid', 'pending', 'failed', 'revoked'].includes(filter)) items = items.filter((p) => p.status === filter);
    if (q) {
      items = items.filter((p) => [p.reference, p.name, p.username, p.uid, p.phone, p.label, p.toName, p.toUsername, p.toUid].some((v) => String(v || '').toLowerCase().includes(q)));
    }
    if (fromMs) items = items.filter((p) => (Date.parse(p.createdAt || '') || 0) >= fromMs);
    if (toMs) items = items.filter((p) => (Date.parse(p.createdAt || '') || 0) <= toMs);

    res.json({ items: items.slice(0, 200), totals, currency: 'UGX', limited: snap.docs.size >= 200, scanned: snap.docs.size });
  }));

  app.post('/admin/monetise/payments/action', guard, wrap(async (req, res) => {
    const reference = String(req.body?.reference || '').trim();
    const action = String(req.body?.action || '');
    if (!reference) return res.status(400).json({ error: 'INVALID' });
    const ref = payments().doc(reference);
    const snap = await ref.get();
    if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND', message: 'Payment not found.' });
    const d = snap.data() || {};
    if (action === 'mark_paid') {
      if (d.status === 'paid') return res.json({ ok: true, status: 'paid' });
      if (d.status === 'revoked') return res.status(400).json({ error: 'REVOKED', message: 'This payment was revoked.' });
      await ref.set({ status: 'paid', paidAt: d.paidAt || iso(), grantedBy: `manual:${req.admin?.sub || 'admin'}` }, { merge: true });
      const now = Date.now();
      if (d.type === 'premium' && d.uid) await grantPremium(d.uid, d, now);
      else if (d.type === 'gift' && d.toUid) await grantPremium(d.toUid, d, now);
      else if (d.type === 'access' && d.uid) await grantAccess(d.uid, d, now);
    } else if (action === 'revoke') {
      await ref.set({ status: 'revoked', revokedAt: iso(), revokedBy: req.admin?.sub || 'admin' }, { merge: true });
      if (d.status === 'paid') {
        if (d.type === 'premium' && d.uid) await recomputePremium(d.uid);
        else if (d.type === 'gift' && d.toUid) await recomputePremium(d.toUid);
        else if (d.type === 'access' && d.uid) await removeAccess(d.uid, req.admin?.sub || 'admin');
      }
    } else if (action === 'mark_failed') {
      if (d.status === 'pending') await ref.set({ status: 'failed' }, { merge: true });
    } else return res.status(400).json({ error: 'INVALID' });
    audit(req, 'monetise.payment.' + action, reference);
    const after = await ref.get();
    res.json({ ok: true, status: after.get('status') || '' });
  }));

  // ---------------------------------------------------------------- admin: support tickets (premium = priority)
  app.get('/admin/monetise/support', guard, wrap(async (_req, res) => {
    const snap = await supportTickets().orderBy('createdAtMs', 'desc').limit(200).get().catch(() => null);
    let docs = snap ? snap.docs : [];
    if (!snap) docs = (await supportTickets().limit(200).get()).docs;
    const items = docs.map((d) => {
      const t = d.data() || {};
      return {
        id: d.id, uid: String(t.uid || ''), name: String(t.name || ''), username: String(t.username || ''),
        message: String(t.message || ''), priority: t.priority === 'priority' ? 'priority' : 'normal',
        status: String(t.status || 'open'), createdAt: String(t.createdAt || ''), closedAt: String(t.closedAt || ''),
      };
    });
    res.json({ items, totals: { open: items.filter((t) => t.status === 'open').length, priority: items.filter((t) => t.priority === 'priority' && t.status === 'open').length } });
  }));

  app.post('/admin/monetise/support/action', guard, wrap(async (req, res) => {
    const id = String(req.body?.id || '').trim();
    const action = String(req.body?.action || '');
    if (!id || !/^[\w-]{1,120}$/.test(id)) return res.status(400).json({ error: 'INVALID' });
    const ref = supportTickets().doc(id);
    const snap = await ref.get();
    if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND', message: 'Ticket not found.' });
    if (action === 'close') {
      await ref.set({ status: 'closed', closedAt: iso(), closedBy: req.admin?.sub || 'admin' }, { merge: true });
    } else if (action === 'reopen') {
      await ref.set({ status: 'open', closedAt: FV.delete(), closedBy: FV.delete() }, { merge: true });
    } else if (action === 'delete') {
      await ref.delete();
    } else return res.status(400).json({ error: 'INVALID' });
    audit(req, 'monetise.support.' + action, id);
    res.json({ ok: true });
  }));
}
