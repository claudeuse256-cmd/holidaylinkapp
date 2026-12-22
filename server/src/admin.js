// Admin + developer routes for the HolidayLink website. Additive: touches no existing route.
import crypto from 'node:crypto';
import { core } from './adminApi.js';
import { ensureDevAccount, credsText } from './devauth.js';
const TTL = 12 * 3600e3, REPO = process.env.GITHUB_REPO || 'claudeuse256-cmd/holidaylinkapp';
const rev = (label) => ({ label, g: 'review', cols: ['status', 'uid'], t: { status: '' }, del: 0 });
export const RES = {
  posters: { label: 'Announcements', g: 'content', cols: ['title', 'message'], t: { title: '', message: '' }, del: 1, stamp: 1 },
  events: { label: 'Events', g: 'content', cols: ['title', 'category', 'date', 'price', 'active'], t: { title: '', description: '', category: '', date: '', time: '', location: '', meetLink: '', image: '', type: 'event', price: 0, active: true, participants: [], creatorId: 'admin', creatorName: 'Admin' }, del: 1 },
  quizzes: { label: 'Quizzes', g: 'content', cols: ['title', 'prize', 'entryFee', 'active'], t: { title: '', description: '', prize: 0, entryFee: 0, time: 10, startTime: '', active: true }, del: 1 },
  products: { label: 'Store products', g: 'content', cols: ['name', 'category', 'price', 'stock', 'status'], t: { name: '', description: '', category: '', price: 0, stock: 0, image: '', status: 'active' }, del: 1 },
  papers: { label: 'Papers & guides', g: 'content', cols: ['title', 'subject', 'category', 'year'], t: { title: '', subject: '', category: '', year: '', fileUrl: '' }, del: 1, stamp: 1 },
  releases: { label: 'App releases', g: 'content', cols: ['versionName', 'status', 'mandatory'], t: { versionName: '', versionCode: 0, apkUrl: '', notes: '', mandatory: false, status: 'pending' }, del: 1 },
  videos: { label: 'Videos', g: 'content', cols: ['title'], t: { title: '', description: '', url: '', downloadUrl: '' }, del: 1 },
  ads: { label: 'Ads', g: 'content', cols: ['title'], t: { title: '', image: '', link: '' }, del: 1 },
  skills: { label: 'Skills', g: 'content', cols: ['name'], t: { name: '' }, del: 1 },
  users: { label: 'Users', g: 'review', cols: ['name', 'phone'], t: {}, del: 0 },
  notifications: rev('Notifications'),
  storeOrders: rev('Store orders'), quizPayments: rev('Quiz payments'), bookings: rev('Event bookings'),
  withdrawals: rev('Withdrawals'), transactions: rev('Transactions'), reports: rev('Reports'), banAppeals: rev('Ban appeals'), passwordRequests: rev('Password requests'),
};

export function mountAdmin(app, { admin, db, pushToUser, normalizePhone }) {
  const env = process.env, secret = () => env.ADMIN_SESSION_SECRET || '';
  const mac = (b) => crypto.createHmac('sha256', secret()).update(b).digest('base64url');
  const sign = (p) => { const b = Buffer.from(JSON.stringify({ ...p, exp: Date.now() + TTL })).toString('base64url'); return `${b}.${mac(b)}`; };
  const verify = (t) => { if (!secret() || !t || !t.includes('.')) return null; const [b, s] = t.split('.'); const e = mac(b);
    if (s.length !== e.length || !crypto.timingSafeEqual(Buffer.from(s), Buffer.from(e))) return null;
    try { const p = JSON.parse(Buffer.from(b, 'base64url').toString()); return p.exp > Date.now() ? p : null; } catch { return null; } };
  const hits = new Map(); setInterval(() => hits.clear(), 3600e3).unref();
  const limited = (k, max, ms) => { const n = Date.now(), a = (hits.get(k) || []).filter((t) => n - t < ms); a.push(n); hits.set(k, a); return a.length > max; };
  const wrap = (fn) => async (req, res) => { try { await fn(req, res); } catch (e) { console.error('[admin]', e.message); res.status(500).json({ error: 'SERVER', message: 'Something went wrong.' }); } };
  const guard = (req, res, next) => { let s = null; try { s = core.verifySession((req.headers.authorization || '').replace(/^Bearer /, '')); } catch { /* secret missing */ } if (!s) return res.status(401).json({ error: 'UNAUTHENTICATED' }); if (s.role !== 'owner') return res.status(403).json({ error: 'OWNER_ONLY', message: 'Only the owner can use this page.' }); req.admin = { sub: s.username || s.sub, role: s.role }; next(); };
  const F = admin.firestore, now = () => F.Timestamp.now(), ts = (ms) => F.Timestamp.fromMillis(ms);
  const audit = (req, action, detail) => db().collection('adminAudit').add({ by: req.admin.sub, action, detail: String(detail || '').slice(0, 200), at: now() }).catch(() => {});
  const str = (v, n) => String(v ?? '').trim().slice(0, n), users = () => db().collection('users');
  const cnt = async (q) => (await q.count().get()).data().count;
  const plain = (d) => JSON.parse(JSON.stringify(d, (k, v) => (v && typeof v.toDate === 'function' ? v.toDate().toISOString() : v)));
  const safeId = (s) => /^[A-Za-z0-9_\-]{1,200}$/.test(s);
  const sha = (s) => crypto.createHash('sha256').update(String(s)).digest();

  // Credentials live in Render env: OWNER_ADMIN_USERNAME + OWNER_ADMIN_PASSWORD (or OWNER_ADMIN_PASSWORD_HASH = salt:hash from tools/make-admin-hash.js).
  const passOk = (pw) => {
    if (env.OWNER_ADMIN_PASSWORD) return crypto.timingSafeEqual(sha(pw), sha(env.OWNER_ADMIN_PASSWORD));
    const [salt, hash] = (env.OWNER_ADMIN_PASSWORD_HASH || '').split(':'); if (!salt || !hash) return null;
    const g = crypto.scryptSync(pw, salt, 64), w = Buffer.from(hash, 'hex'); return g.length === w.length && crypto.timingSafeEqual(g, w);
  };
  app.post('/admin/login', wrap(async (req, res) => {
    if (limited('login:' + req.ip, 8, 600e3)) return res.status(429).json({ error: 'RATE_LIMITED', message: 'Too many attempts. Try later.' });
    const user = str(req.body.username, 80), ok = passOk(String(req.body.password || '').slice(0, 200));
    if (!secret() || ok === null) return res.status(503).json({ error: 'NOT_CONFIGURED', message: 'Admin login is not configured on the server.' });
    if (!ok || !crypto.timingSafeEqual(sha(user), sha(env.OWNER_ADMIN_USERNAME || 'admin'))) return res.status(401).json({ error: 'BAD_LOGIN', message: 'Wrong username or password.' });
    res.json({ token: sign({ sub: user, username: user, role: 'owner', sid: core.startSession(user) }) });
  }));
  app.get('/admin/schema', guard, (_q, res) => res.json({ res: Object.fromEntries(Object.entries(RES).map(([k, v]) => [k, { label: v.label, g: v.g, cols: v.cols, t: v.t, del: v.del }])) }));

  // ---- stats
  let relCache = { at: 0, data: null };
  async function downloads() {
    if (relCache.data && Date.now() - relCache.at < 60e3) return relCache.data;
    const out = { total: 0, releases: [] };
    if (env.GITHUB_TOKEN) { const r = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=30`, { headers: { Authorization: `Bearer ${env.GITHUB_TOKEN}`, Accept: 'application/vnd.github+json', 'User-Agent': 'HolidayLink-Server' } });
      if (r.ok) for (const rel of await r.json()) { const count = (rel.assets || []).filter((a) => /\.apk$/i.test(a.name)).reduce((s, a) => s + (a.download_count || 0), 0); out.total += count; out.releases.push({ name: rel.name || rel.tag_name, count }); } }
    relCache = { at: Date.now(), data: out }; return out;
  }
  async function onlineUsers() {
    const snap = await users().where('online', '==', true).limit(500).get(), cut = Date.now() - 150e3;
    return snap.docs.map((d) => ({ uid: d.id, name: d.get('name') || '', username: d.get('username') || '', phone: String(d.get('phone') || '').replace(/.(?=.{3}$)/g, '*'), lastSeen: d.get('lastSeen')?.toMillis?.() || 0 })).filter((u) => u.lastSeen > cut).sort((a, b) => b.lastSeen - a.lastSeen);
  }
  let verCache = { at: 0, data: null };
  async function versions() {
    if (verCache.data && Date.now() - verCache.at < 12 * 3600e3) return verCache.data;
    const s = await users().where('lastSeen', '>=', ts(Date.now() - 30 * 864e5)).select('appVersion', 'deviceModel', 'androidSdk').limit(5000).get();
    const top = (k) => { const m = {}; s.docs.forEach((d) => { const v = d.get(k), key = v == null || v === '' ? 'unknown' : String(v); m[key] = (m[key] || 0) + 1; }); return Object.entries(m).sort((x, y) => y[1] - x[1]).slice(0, 8).map(([name, count]) => ({ name, count })); };
    verCache = { at: Date.now(), data: { app: top('appVersion'), device: top('deviceModel'), android: top('androidSdk') } }; return verCache.data;
  }
  app.get('/admin/stats', guard, wrap(async (_q, res) => { const n = Date.now();
    const [totalUsers, dau, wau, mau, online, dl, vers] = await Promise.all([cnt(users()), cnt(users().where('lastSeen', '>=', ts(n - 864e5))), cnt(users().where('lastSeen', '>=', ts(n - 7 * 864e5))), cnt(users().where('lastSeen', '>=', ts(n - 30 * 864e5))), onlineUsers().then((u) => u.length), downloads().catch(() => ({ total: 0, releases: [] })), versions().catch(() => ({ app: [], device: [], android: [] }))]);
    res.json({ totalUsers, dau, wau, mau, online, downloads: dl, versions: vers }); }));
  app.get('/admin/online', guard, wrap(async (_q, res) => res.json({ users: await onlineUsers() })));

  // ---- users
  app.get('/admin/users', guard, wrap(async (req, res) => {
    const q = str(req.query.q, 80); let docs;
    if (/^[+\d][\d\s\-()+]{5,}$/.test(q)) docs = (await users().where('phone', '==', normalizePhone(q)).limit(5).get()).docs;
    else if (q) docs = (await users().where('username', '==', q.replace(/^@/, '').toLowerCase()).limit(5).get()).docs;
    else docs = (await users().orderBy('lastSeen', 'desc').limit(50).get()).docs;
    res.json({ items: docs.map((d) => ({ uid: d.id, name: d.get('name') || '', username: d.get('username') || '', phone: d.get('phone') || '', banned: d.get('banned') === true, verified: d.get('verified') === true, official: d.get('official') === true, lastSeen: d.get('lastSeen')?.toMillis?.() || 0 })) });
  }));
  app.post('/admin/users/:uid', guard, wrap(async (req, res) => {
    if (!safeId(req.params.uid)) return res.status(400).json({ error: 'INVALID' });
    const a = req.body.action, m = { ban: { banned: true, banReason: str(req.body.reason, 200) || 'Violation of terms' }, unban: { banned: false, banReason: F.FieldValue.delete() }, verify: { verified: true, verifiedType: 'verified' }, unverify: { verified: false, verifiedType: F.FieldValue.delete() } }[a];
    if (!m) return res.status(400).json({ error: 'INVALID' });
    await users().doc(req.params.uid).update(m); audit(req, 'user.' + a, req.params.uid);
    const note = { verify: 'Your account is now verified. A verified badge shows next to your name, and people who chat with you will see that your account uses secure messaging from HolidayLink.', unban: 'Your account has been restored. Welcome back to HolidayLink.' }[a];
    if (note) upsertOfficial('holidaylink', 'HolidayLink', 'Official HolidayLink updates', null, 'holidaylink').then((id) => officialSend(id, req.params.uid, note)).catch(() => {});
    res.json({ ok: true });
  }));

  // ---- generic content / review resources
  const R = (req, res) => { const r = RES[req.params.r]; if (!r) res.status(404).json({ error: 'NOT_FOUND' }); return r; };
  const clean = (d) => { const o = {}; for (const [k, v] of Object.entries(d && typeof d === 'object' ? d : {})) if (!/^(id|__|by$)/.test(k) && !k.includes('/')) o[k] = v; if (JSON.stringify(o).length > 20000) throw new Error('too big'); return o; };
  app.get('/admin/r/:r', guard, wrap(async (req, res) => { if (!R(req, res)) return;
    const s = await db().collection(req.params.r).limit(200).get(); const items = s.docs.map((d) => ({ id: d.id, ...plain(d.data()) }));
    items.sort((a, b) => String(b.timestamp || b.createdAt || '').localeCompare(String(a.timestamp || a.createdAt || ''))); res.json({ items }); }));
  app.post('/admin/r/:r', guard, wrap(async (req, res) => { const r = R(req, res); if (!r) return;
    const d = { ...clean(req.body.data), createdAt: now(), by: req.admin.sub }; if (r.stamp) d.timestamp = now();
    const ref = await db().collection(req.params.r).add(d); audit(req, req.params.r + '.create', ref.id); res.json({ id: ref.id }); }));
  app.put('/admin/r/:r/:id', guard, wrap(async (req, res) => { if (!R(req, res) || !safeId(req.params.id)) return;
    await db().collection(req.params.r).doc(req.params.id).set({ ...clean(req.body.data), updatedAt: now() }, { merge: true }); audit(req, req.params.r + '.update', req.params.id); res.json({ ok: true }); }));
  app.delete('/admin/r/:r/:id', guard, wrap(async (req, res) => { const r = R(req, res); if (!r || !r.del || !safeId(req.params.id)) return res.status(r ? 403 : 404).json({ error: 'NOT_ALLOWED' });
    await db().collection(req.params.r).doc(req.params.id).delete(); audit(req, req.params.r + '.delete', req.params.id); res.json({ ok: true }); }));

  // ---- official accounts (verified senders such as "HolidayLink Developers") and their chat inbox
  app.get('/admin/official', guard, wrap(async (_q, res) => { const s = await users().where('official', '==', true).limit(50).get();
    res.json({ items: s.docs.map((d) => ({ id: d.id, name: d.get('name') || '', username: d.get('username') || '', about: d.get('about') || '', profilePic: d.get('profilePic') || '', replyMode: d.get('replyMode') || 'open', allowCalls: d.get('allowCalls') === true })) }); }));
  async function upsertOfficial(slug, name, about, pic, username, extra = {}) {
    const id = 'official_' + slug; const ref = users().doc(id), ex = await ref.get();
    await ref.set({ name, username: username || slug.replace(/-/g, '_'), bio: about, about, profilePic: pic || null, verified: true, verifiedType: 'official', official: true, online: false, ...extra, ...(ex.exists ? {} : { createdAt: now() }) }, { merge: true });
    // Only HolidayLink Bots may receive user messages. The other two are broadcast-only.
    if (slug === 'holidaylink' || slug === 'holidaylink-developers') await ref.set({ replyMode: 'none' }, { merge: true });
    return id;
  }
  app.post('/admin/official', guard, wrap(async (req, res) => {
    const slug = str(req.body.slug, 40).toLowerCase().replace(/[^a-z0-9-]/g, ''), name = str(req.body.name, 60);
    if (!slug || !name) return res.status(400).json({ error: 'INVALID', message: 'Slug and display name are required.' });
    const ALLOWED = ['holidaylink', 'holidaylink-developers', 'holidaylink-bots']; if (!ALLOWED.includes(slug)) return res.status(400).json({ error: 'INVALID', message: 'Only holidaylink, holidaylink-developers and holidaylink-bots are official accounts.' });
    const id = await upsertOfficial(slug, name, str(req.body.about, 300), str(req.body.profilePic, 500), str(req.body.username, 32).toLowerCase(), { replyMode: slug === 'holidaylink' || slug === 'holidaylink-developers' ? 'none' : 'open', allowCalls: slug === 'holidaylink-bots' && req.body.allowCalls === true }); audit(req, 'official.upsert', id); res.json({ id }); }));
  async function officialSend(off, to, text) {
    const o = await users().doc(off).get(); if (!o.exists || o.get('official') !== true) throw new Error('not official');
    const chatId = [off, to].sort().join('_'), ref = db().collection('chats').doc(chatId), t = now();
    await ref.set({ users: [off, to], isGroup: false }, { merge: true });
    const m = await ref.collection('messages').add({ senderId: off, text, type: 'text', timestamp: t, read: false, delivered: false });
    await ref.update({ lastText: text.slice(0, 80), lastAt: t, updatedAt: t, ['unread_' + to]: F.FieldValue.increment(1) });
    if (pushToUser) pushToUser(to, { type: 'message', title: o.get('name') || 'HolidayLink', body: text.slice(0, 180), chatId, id: m.id, forUid: to }, 86400, false).catch(() => {});
    return chatId;
  }
  app.post('/admin/inbox/send', guard, wrap(async (req, res) => {
    const off = str(req.body.official, 80), to = str(req.body.to, 128), text = str(req.body.text, 2000);
    if (!safeId(off) || !safeId(to) || !text) return res.status(400).json({ error: 'INVALID' });
    const chatId = await officialSend(off, to, text); audit(req, 'inbox.send', chatId); res.json({ chatId }); }));
  app.get('/admin/inbox', guard, wrap(async (req, res) => { const off = str(req.query.official, 80); if (!safeId(off)) return res.status(400).json({ error: 'INVALID' });
    const s = await db().collection('chats').where('users', 'array-contains', off).limit(100).get();
    const items = await Promise.all(s.docs.map(async (d) => { const other = (d.get('users') || []).find((u) => u !== off) || ''; const p = other ? await users().doc(other).get() : null;
      return { chatId: d.id, uid: other, name: p?.get('name') || other, lastText: d.get('lastText') || '', lastAt: d.get('lastAt')?.toMillis?.() || 0, unread: Number(d.get('unread_' + off) || 0) }; }));
    res.json({ items: items.sort((a, b) => b.lastAt - a.lastAt) }); }));
  app.get('/admin/inbox/:chatId', guard, wrap(async (req, res) => { if (!safeId(req.params.chatId)) return res.status(400).json({ error: 'INVALID' });
    const s = await db().collection('chats').doc(req.params.chatId).collection('messages').orderBy('timestamp', 'desc').limit(60).get();
    res.json({ items: s.docs.map((d) => ({ id: d.id, from: d.get('senderId'), text: d.get('text') || '', type: d.get('type') || 'text', at: d.get('timestamp')?.toMillis?.() || 0 })).reverse() }); }));
  app.post('/admin/inbox/read', guard, wrap(async (req, res) => { const c = str(req.body.chatId, 200), o = str(req.body.official, 80); if (!safeId(c) || !safeId(o)) return res.status(400).json({ error: 'INVALID' });
    await db().collection('chats').doc(c).update({ ['unread_' + o]: 0 }); res.json({ ok: true }); }));

  // ---- developer applications: the applicant must already have a HolidayLink account (matched by phone) so replies arrive in the app.
  app.post('/developer/apply', wrap(async (req, res) => {
    if (limited('apply:' + req.ip, 4, 3600e3)) return res.status(429).json({ error: 'RATE_LIMITED', message: 'Too many applications. Try later.' });
    const a = { name: str(req.body.name, 80), email: str(req.body.email, 120), org: str(req.body.org, 120), website: str(req.body.website, 200), useCase: str(req.body.useCase, 1500), phone: normalizePhone(str(req.body.phone, 30)), wantsBusiness: req.body.business === true };
    if (!a.name || !a.org || !a.useCase || !a.phone || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(a.email)) return res.status(400).json({ error: 'INVALID', message: 'Fill in name, email, organization, phone and use case.' });
    const u = await users().where('phone', '==', a.phone).limit(1).get();
    if (u.empty) return res.status(404).json({ error: 'NO_ACCOUNT', message: 'No HolidayLink account uses that phone number. Install the app and sign up first, then apply.' });
    await db().collection('devApplications').add({ ...a, uid: u.docs[0].id, status: 'pending', createdAt: now() });
    const id = await upsertOfficial('holidaylink-developers', 'HolidayLink Developers', 'Official HolidayLink developer program', null, 'holidaylink_developers');
    await officialSend(id, u.docs[0].id, `Hi ${a.name}, we received your developer application for "${a.org}". We will review it and reply here.`).catch(() => {});
    res.json({ ok: true }); }));
  app.get('/admin/dev-applications', guard, wrap(async (_q, res) => { const s = await db().collection('devApplications').orderBy('createdAt', 'desc').limit(100).get();
    res.json({ items: s.docs.map((d) => ({ id: d.id, ...plain(d.data()) })) }); }));
  app.post('/admin/dev-applications/:id', guard, wrap(async (req, res) => {
    const status = req.body.status; if (!['approved', 'rejected'].includes(status) || !safeId(req.params.id)) return res.status(400).json({ error: 'INVALID' });
    const ref = db().collection('devApplications').doc(req.params.id), d = await ref.get(); if (!d.exists) return res.status(404).json({ error: 'NOT_FOUND' });
    await ref.update({ status, reviewedBy: req.admin.sub, reviewedAt: now() });
    const id = await upsertOfficial('holidaylink-developers', 'HolidayLink Developers', 'Official HolidayLink developer program', null, 'holidaylink_developers');
    const temp = status === 'approved' && d.get('uid') ? await ensureDevAccount(db, F, d.get('uid')) : null;
    const msg = status === 'approved' ? `Good news: your developer application for "${d.get('org')}" is approved.\n\n${credsText(temp)}\n\nReply here if you need help.` : `Your developer application for "${d.get('org')}" was not approved this time. Reply here to ask why or to re-apply.`;
    if (d.get('uid')) await officialSend(id, d.get('uid'), msg).catch(() => {});
    audit(req, 'devapp.' + status, req.params.id); res.json({ ok: true }); }));
  // ---- public statuses: shown to every user in the Status screen as the official "HolidayLink" account
  const PUB = 'official_holidaylink';
  // Exactly three official accounts are allowed: HolidayLink, HolidayLink Developers, HolidayLink Bots.
  const OFFICIAL_IDS = ['official_holidaylink', 'official_holidaylink-developers', 'official_holidaylink-bots', 'bot_botfather'];
  db().collection('users').where('official', '==', true).limit(100).get().then((s) => {
    for (const d of s.docs) if (!OFFICIAL_IDS.includes(d.id)) d.ref.update({ official: false, verified: false, verifiedType: null }).catch(() => {});
  }).catch(() => {});
  app.get('/admin/statuses', guard, wrap(async (_q, res) => { const s = await db().collection('statuses').where('userId', '==', PUB).limit(50).get();
    res.json({ items: s.docs.map((d) => ({ id: d.id, kind: d.get('kind') || 'text', body: d.get('body') || '', mediaUrl: d.get('mediaUrl') || '', ctaLabel: d.get('ctaLabel') || '', ctaUrl: d.get('ctaUrl') || '', ctaKind: d.get('ctaKind') || 'link', createdAt: d.get('createdAt')?.toMillis?.() || 0, expiresAt: d.get('expiresAt')?.toMillis?.() || 0 })).sort((x, y) => y.createdAt - x.createdAt) }); }));
  app.post('/admin/statuses', guard, wrap(async (req, res) => {
    const kind = ['text', 'image', 'video'].includes(req.body.kind) ? req.body.kind : 'text', body = str(req.body.body, 700), mediaUrl = str(req.body.mediaUrl, 1000), hours = Math.min(72, Math.max(1, Number(req.body.hours) || 24));
    if ((kind === 'text' && !body) || (kind !== 'text' && !/^https:\/\//i.test(mediaUrl))) return res.status(400).json({ error: 'INVALID', message: kind === 'text' ? 'Write the status text.' : 'An https media link is required.' });
    const ctaLabel = str(req.body.ctaLabel, 40), ctaUrl = str(req.body.ctaUrl, 1000), ctaKind = ['link', 'open_chat', 'join_group', 'open_profile'].includes(req.body.ctaKind) ? req.body.ctaKind : 'link';
    if ((ctaLabel || ctaUrl) && (!ctaLabel || !/^https:\/\//i.test(ctaUrl))) return res.status(400).json({ error: 'INVALID', message: 'CTA needs a label and an https URL.' });
    await upsertOfficial('holidaylink', 'HolidayLink', 'Official HolidayLink updates', null, 'holidaylink');
    const r = await db().collection('statuses').add({ userId: PUB, kind, body, mediaUrl: kind === 'text' ? null : mediaUrl, ctaLabel: ctaLabel || null, ctaUrl: ctaUrl || null, ctaKind: ctaLabel ? ctaKind : null, createdAt: now(), expiresAt: ts(Date.now() + hours * 36e5), official: true, by: req.admin.sub });
    audit(req, 'status.create', r.id); res.json({ id: r.id }); }));
  app.delete('/admin/statuses/:id', guard, wrap(async (req, res) => { if (!safeId(req.params.id)) return res.status(400).json({ error: 'INVALID' }); await db().collection('statuses').doc(req.params.id).delete(); audit(req, 'status.delete', req.params.id); res.json({ ok: true }); }));

  // ---- ban review requests sent from the app
  app.get('/admin/appeals', guard, wrap(async (_q, res) => {
    const s = await db().collection('banReviews').where('status', '==', 'pending').limit(100).get();
    const items = await Promise.all(s.docs.map(async (d) => { const u = await users().doc(d.get('uid')).get(); return { id: d.id, uid: d.get('uid'), name: u.get('name') || '', phone: u.get('phone') || '', reason: u.get('banReason') || '', note: d.get('note') || '', at: d.get('createdAt')?.toMillis?.() || 0 }; }));
    res.json({ items: items.sort((x, y) => y.at - x.at) }); }));
  app.post('/admin/appeals/:id', guard, wrap(async (req, res) => {
    const act = req.body.action; if (!['approve', 'reject'].includes(act) || !safeId(req.params.id)) return res.status(400).json({ error: 'INVALID' });
    const ref = db().collection('banReviews').doc(req.params.id), d = await ref.get(); if (!d.exists) return res.status(404).json({ error: 'NOT_FOUND' });
    const uid = d.get('uid'), why = str(req.body.reason, 200);
    await ref.update({ status: act === 'approve' ? 'approved' : 'rejected', reviewedBy: req.admin.sub, reviewedAt: now() });
    if (act === 'approve') await users().doc(uid).update({ banned: false, banReason: F.FieldValue.delete() });
    const text = act === 'approve' ? 'Your review request was approved and your account has been restored. Welcome back to HolidayLink.' : `We reviewed your request and the ban stays in place.${why ? ' ' + why : ''}`;
    upsertOfficial('holidaylink', 'HolidayLink', 'Official HolidayLink updates', null, 'holidaylink').then((id) => officialSend(id, uid, text)).catch(() => {});
    audit(req, 'appeal.' + act, uid); res.json({ ok: true }); }));

  // ---- uploads: images -> ImgBB (server key); video/audio/files -> Cloudinary (browser uploads directly with a server-signed request)
  app.post('/admin/upload/image', guard, wrap(async (req, res) => {
    if (!env.IMGBB_API_KEY) return res.status(503).json({ error: 'NOT_CONFIGURED', message: 'Add IMGBB_API_KEY in Render environment.' });
    const b64 = String(req.body.data || '').replace(/^data:[^,]*,/, '');
    if (!b64 || b64.length > 2.6e6) return res.status(400).json({ error: 'INVALID', message: 'Image missing or too large.' });
    const r = await fetch('https://api.imgbb.com/1/upload?key=' + encodeURIComponent(env.IMGBB_API_KEY), { method: 'POST', body: new URLSearchParams({ image: b64 }) });
    const j = await r.json().catch(() => ({}));
    if (!r.ok || !j.data?.url) return res.status(502).json({ error: 'UPLOAD_FAILED', message: j.error?.message || 'ImgBB upload failed.' });
    res.json({ url: j.data.url });
  }));
  app.post('/admin/upload/sign', guard, wrap(async (_q, res) => {
    const { CLOUDINARY_CLOUD_NAME: cloudName, CLOUDINARY_API_KEY: apiKey, CLOUDINARY_API_SECRET: sec } = env;
    if (!cloudName || !apiKey || !sec) return res.status(503).json({ error: 'NOT_CONFIGURED', message: 'Cloudinary is not configured on the server.' });
    const folder = (env.CLOUDINARY_FOLDER || 'holidaylink') + '/admin', timestamp = Math.floor(Date.now() / 1e3);
    res.json({ cloudName, apiKey, timestamp, folder, signature: crypto.createHash('sha1').update(`folder=${folder}&timestamp=${timestamp}${sec}`).digest('hex') });
  }));
  // Broadcast-only official account used by public statuses. Never accepts replies.
  upsertOfficial('holidaylink', 'HolidayLink', 'Official HolidayLink updates', null, 'holidaylink', { replyMode: 'none' }).catch((e) => console.error('[admin] official seed failed', e.message));
  return { guard };
}
