// HolidayLink Bots: BotFather (create/manage bots in chat) + Telegram-style Bot API. Additive module; uses the app's Firestore chat schema.
import crypto from 'node:crypto';
import dns from 'node:dns/promises';
import net from 'node:net';
import { EventEmitter } from 'node:events';
import { checkPw, hashPw, signDev, verifyDev, ensureDevAccount, credsText } from './devauth.js';

export function mountBots(app, { admin, db, pushToUser, adminGuard, verifyBearer, normalizePhone }) {
  const F = admin.firestore, now = () => F.Timestamp.now(), ts = (ms) => F.Timestamp.fromMillis(ms);
  const users = () => db().collection('users'), bots = () => db().collection('bots');
  const BF = 'bot_botfather', bus = new EventEmitter(); bus.setMaxListeners(0);
  const sha = (s) => crypto.createHash('sha256').update(String(s)).digest('hex');
  const hits = new Map(); setInterval(() => hits.clear(), 1000).unref();
  const over = (k, max) => { const n = (hits.get(k) || 0) + 1; hits.set(k, n); return n > max; };
  const pendingCb = new Map(), chain = new Map(), cur = new Map(), attached = new Map(), profCache = new Map();
  const run = (key, fn) => { const p = (chain.get(key) || Promise.resolve()).then(fn).catch((e) => console.error('[bots]', e.message)); chain.set(key, p); return p; };
  const profile = async (uid) => { const c = profCache.get(uid); if (c && Date.now() - c.at < 60e3) return c.v; const d = await users().doc(uid).get();
    const v = { id: uid, name: d.get('name') || '', username: d.get('username') || '' }; profCache.set(uid, { at: Date.now(), v }); return v; };

  // Writes a message into the 1:1 chat using the same schema as the app, and pushes a notification.
  async function sendFrom(from, to, p) {
    const chatId = [from, to].sort().join('_'), ref = db().collection('chats').doc(chatId), t = now();
    const m = { senderId: from, text: p.text || '', type: p.type || 'text', timestamp: t, read: false, delivered: false, ...(p.extra || {}) };
    if (p.markup) m.markup = JSON.stringify(p.markup);
    const r = await ref.collection('messages').add(m);
    await ref.set({ users: [from, to], isGroup: false, lastText: (p.preview || p.text || '').slice(0, 80), lastAt: t, updatedAt: t, ['unread_' + to]: F.FieldValue.increment(1) }, { merge: true });
    if (pushToUser) pushToUser(to, { type: 'message', title: p.name || 'Bot', body: (p.preview || p.text || '').slice(0, 180), chatId, id: r.id, forUid: to }, 86400, false).catch(() => {});
    return { chatId, id: r.id, date: t.seconds };
  }

  async function processChat(botUid, chatDoc, createdMs, handler) {
    const key = botUid + '|' + chatDoc.id; let c = cur.get(key);
    if (c === undefined) { const s = await db().collection('botState').doc(key).get(); c = s.exists ? s.get('ts') : createdMs; }
    const q = await chatDoc.ref.collection('messages').where('timestamp', '>', ts(c)).orderBy('timestamp').limit(30).get(); let max = c;
    for (const m of q.docs) { max = Math.max(max, m.get('timestamp').toMillis()); if (m.get('senderId') !== botUid) await handler(m); }
    if (max > c) { cur.set(key, max); db().collection('botState').doc(key).set({ ts: max }).catch(() => {}); } else cur.set(key, c);
  }
  function attach(botUid, createdMs, handler) {
    if (attached.has(botUid)) return;
    const un = db().collection('chats').where('users', 'array-contains', botUid).onSnapshot(
      (s) => s.docChanges().forEach((ch) => { if (ch.type !== 'removed') run(botUid + '|' + ch.doc.id, () => processChat(botUid, ch.doc, createdMs, handler)); }),
      (e) => { console.error('[bots] listener', botUid, e.message); attached.delete(botUid); setTimeout(() => attach(botUid, createdMs, handler), 10000).unref(); });
    attached.set(botUid, un);
  }
  const detach = (uid) => { attached.get(uid)?.(); attached.delete(uid); };

  // ---- updates queue + webhooks
  async function publicUrl(u) {
    try { const x = new URL(u); if (x.protocol !== 'https:') return false; const a = await dns.lookup(x.hostname, { all: true });
      return a.length > 0 && a.every(({ address }) => net.isIP(address) && !/^(10\.|127\.|0\.|169\.254\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|::1|f[cd]|fe80)/i.test(address)); } catch { return false; }
  }
  async function deliver(id, url, secret, upd, n = 0) {
    try {
      if (!(await publicUrl(url))) throw new Error('blocked');
      const body = JSON.stringify(upd), h = { 'Content-Type': 'application/json', 'X-HolidayLink-Bot-Api-Secret-Token': secret || '' };
      if (secret) h['X-HolidayLink-Signature'] = 'sha256=' + crypto.createHmac('sha256', secret).update(body).digest('hex');
      const r = await fetch(url, { method: 'POST', headers: h, body, redirect: 'manual', signal: AbortSignal.timeout(5000) });
      if (!r.ok) throw new Error('status ' + r.status);
      await bots().doc(id).collection('updates').doc(String(upd.update_id)).delete();
    } catch { if (n < 3) setTimeout(() => deliver(id, url, secret, upd, n + 1), [1000, 5000, 25000][n]).unref(); }
  }
  async function pushUpdate(botDoc, payload) {
    const ref = bots().doc(botDoc.id);
    const id = await db().runTransaction(async (tx) => { const s = await tx.get(ref); const n = (s.get('seq') || 0) + 1; tx.update(ref, { seq: n }); return n; });
    const upd = { update_id: id, ...payload }; await ref.collection('updates').doc(String(id)).set({ ...upd, at: now() }); bus.emit(botDoc.id);
    if (botDoc.get('webhookUrl')) deliver(botDoc.id, botDoc.get('webhookUrl'), botDoc.get('webhookSecret'), upd);
  }
  const toMsg = (m, from) => ({ message_id: m.id, from: { id: from.id, is_bot: false, first_name: from.name, username: from.username }, chat: { id: from.id, type: 'private' }, date: m.get('timestamp')?.seconds || 0, text: m.get('text') || '',
    ...(m.get('type') && m.get('type') !== 'text' ? { attachment: { type: m.get('type'), url: m.get('imageUrl') || m.get('fileUrl') || null, name: m.get('fileName') || null } } : {}) });
  const userBotHandler = (botUid) => async (m) => {
    const d = await bots().doc(botUid).get(); if (!d.exists || d.get('suspended')) return;
    const from = m.get('senderId'), text = String(m.get('text') || '').trim().toLowerCase();
    if (d.get('business') === true) { // opt-in / opt-out and the 24 hour customer window
      const oref = db().collection('bizOptins').doc(botUid + '_' + from), o = await oref.get(), stop = ['stop', 'unsubscribe'].includes(text), go = text === 'start';
      await oref.set({ botId: botUid, uid: from, lastUserMsgAt: m.get('timestamp').toMillis(), optOut: stop ? true : go ? false : o.get('optOut') === true, ...(o.exists ? {} : { at: now() }) }, { merge: true });
      if (stop) sendFrom(botUid, from, { text: 'You are unsubscribed and will not receive more messages. Send START to subscribe again.', name: d.get('name') }).catch(() => {});
      if (go) sendFrom(botUid, from, { text: 'You are subscribed again.', name: d.get('name') }).catch(() => {});
    }
    await pushUpdate(d, { message: toMsg(m, await profile(from)) });
  };
  const attachBot = (d) => attach(d.id, d.get('createdAt')?.toMillis?.() || Date.now(), userBotHandler(d.id));

  async function createBotAccount({ owner, name, username, business = false, tier = 'sandbox' }) {
    const num = String(crypto.randomInt(1e9, 9e9)), secret = crypto.randomBytes(24).toString('base64url'), id = 'bot_' + num, t = now();
    await bots().doc(id).set({ ownerId: owner, username, name, about: '', tokenHash: sha(secret), createdAt: t, suspended: false, seq: 0, commands: [], ...(business ? { business: true, tier } : {}) });
    await users().doc(id).set({ name, username, bio: '', about: '', profilePic: null, isBot: true, ownerId: owner, verified: false, online: false, createdAt: t, ...(business ? { isBusiness: true } : {}) });
    attachBot(await bots().doc(id).get()); return { id, token: `${num}:${secret}` };
  }
  // ---- BotFather
  const HELP = 'I can help you create and manage bots.\n\n/newbot - create a new bot\n/mybots - list your bots\n/token @bot - get a new token (the old one stops working)\n/setname @bot New name\n/setabout @bot About text\n/setuserpic @bot https://image-link\n/setcommands @bot start - Start; help - Help\n/deletebot @bot yes\n/cancel - cancel the current action';
  const cap = (s, n) => String(s || '').trim().slice(0, n);
  async function father(m) {
    const uid = m.get('senderId'), text = cap(m.get('text'), 600); if (!text || m.get('type') !== 'text') return;
    const say = (t) => sendFrom(BF, uid, { text: t, name: 'HolidayLink Bots' }), st = db().collection('botfatherState').doc(uid);
    const [cmdRaw, ...rest] = text.split(/\s+/), cmd = cmdRaw.toLowerCase().replace(/@botfather$/, ''), args = rest.join(' ');
    if (cmd === '/cancel') { await st.delete().catch(() => {}); return say('Cancelled.'); }
    if (cmd === '/start' || cmd === '/help') return say('Welcome to HolidayLink Bots. ' + HELP);
    if (cmd === '/newbot') { const n = (await bots().where('ownerId', '==', uid).limit(11).get()).size; if (n >= 10) return say('You already have 10 bots, the maximum.'); await st.set({ step: 'name' }); return say('Choose a display name for your bot.'); }
    const s = await st.get();
    if (!cmd.startsWith('/') && s.exists) {
      if (s.get('step') === 'name') { await st.set({ step: 'username', name: cap(text, 60) }); return say('Now choose a username. It must end in "bot", for example my_shop_bot.'); }
      const u = text.toLowerCase().replace(/^@/, '');
      if (!/^[a-z0-9_]{2,29}bot$/.test(u) || u.length < 5) return say('Usernames use a-z, 0-9 and _, are 5-32 characters, and end in "bot". Try another.');
      if (!(await users().where('username', '==', u).limit(1).get()).empty || !(await bots().where('username', '==', u).limit(1).get()).empty) return say('That username is taken. Try another.');
      const { token } = await createBotAccount({ owner: uid, name: s.get('name'), username: u }); await st.delete();
      return say(`Done. Your bot @${u} is ready.\n\nToken (keep it secret):\n${token}\n\nDocs: holidaylink.org/developer/bot-api.html`);
    }
    if (cmd === '/mybots') { const l = await bots().where('ownerId', '==', uid).limit(10).get(); return say(l.empty ? 'You have no bots yet. Send /newbot.' : l.docs.map((d) => `@${d.get('username')} - ${d.get('name')}${d.get('suspended') ? ' (suspended)' : ''}`).join('\n')); }
    const [who, ...more] = args.split(/\s+/), val = more.join(' '), uname = who.toLowerCase().replace(/^@/, '');
    if (!['/token', '/setname', '/setabout', '/setuserpic', '/setcommands', '/deletebot'].includes(cmd)) return say('I did not understand. ' + HELP);
    const q = await bots().where('username', '==', uname).limit(1).get(), b = q.docs[0];
    if (!b || b.get('ownerId') !== uid) return say('Bot not found. Use the form: ' + cmd + ' @yourbot');
    const sp = (o) => Promise.all([b.ref.update(o.bot || {}), users().doc(b.id).update(o.user || {})]);
    if (cmd === '/token') { const secret = crypto.randomBytes(24).toString('base64url'); await b.ref.update({ tokenHash: sha(secret) }); return say(`New token for @${uname} (the old one no longer works):\n${b.id.slice(4)}:${secret}`); }
    if (cmd === '/setname' && val) { await sp({ bot: { name: cap(val, 60) }, user: { name: cap(val, 60) } }); return say('Name updated.'); }
    if (cmd === '/setabout' && val) { await sp({ bot: { about: cap(val, 300) }, user: { bio: cap(val, 300), about: cap(val, 300) } }); return say('About updated.'); }
    if (cmd === '/setuserpic' && /^https:\/\//.test(val)) { await sp({ user: { profilePic: cap(val, 500) } }); return say('Picture updated.'); }
    if (cmd === '/setcommands' && val) { const c = val.split(';').map((x) => x.split(' - ')).filter((x) => x[1]).map(([a, d]) => ({ command: a.trim().replace(/^\//, '').slice(0, 32), description: d.trim().slice(0, 100) })).slice(0, 50); await Promise.all([b.ref.update({ commands: c }), users().doc(b.id).update({ commands: c })]); return say(`Saved ${c.length} commands.`); }
    if (cmd === '/deletebot' && val.toLowerCase() === 'yes') { detach(b.id); await Promise.all([b.ref.delete(), users().doc(b.id).delete()]); return say('Bot deleted.'); }
    return say('Missing details. ' + HELP);
  }

  const LIM = { sandbox: 100, approved: 2000, official: 20000 };
  function cleanMarkup(raw) {
    const k = (typeof raw === 'string' ? JSON.parse(raw) : raw)?.inline_keyboard; if (!Array.isArray(k) || k.length > 8) throw new Error('reply_markup.inline_keyboard must have up to 8 rows');
    return { inline_keyboard: k.map((row) => { if (!Array.isArray(row) || row.length > 8) throw new Error('up to 8 buttons per row');
      return row.map((x) => { const text = cap(x.text, 64); if (!text) throw new Error('button text required');
        if (x.url) { if (!/^https:\/\//.test(x.url)) throw new Error('button url must be https'); return { text, url: cap(x.url, 500) }; }
        return { text, callback_data: cap(x.callback_data, 64) }; }); }) };
  }
  async function bizGate(b, to, template) {
    const o = await db().collection('bizOptins').doc(b.id + '_' + to).get();
    if (!o.exists) return 'User has not opted in. They must message your account first.';
    if (o.get('optOut') === true) return 'User opted out.';
    if (!template && Date.now() - (o.get('lastUserMsgAt') || 0) > 864e5) return 'Outside the 24 hour window. Use sendTemplate.';
    const day = new Date().toISOString().slice(0, 10), ref = db().collection('bizUsage').doc(b.id + '_' + day), lim = LIM[b.get('tier')] || LIM.sandbox;
    const fits = await db().runTransaction(async (tx) => { const n = (await tx.get(ref)).get('n') || 0; if (n >= lim) return false; tx.set(ref, { n: n + 1, botId: b.id, day }, { merge: true }); return true; });
    return fits ? null : `Daily message limit reached (${lim}).`;
  }
  async function bizApi(m, b, p, ok, fail) {
    const tcol = db().collection('bizTemplates'), render = (body, v) => body.replace(/\{\{(\d+)\}\}/g, (_, i) => String((Array.isArray(v) ? v : [])[i - 1] ?? '')).slice(0, 4000);
    if (m === 'createtemplate') {
      const name = cap(p.name, 40).toLowerCase(), cat = cap(p.category, 20).toLowerCase(), body = cap(p.body, 1000);
      if (!/^[a-z0-9_]{1,40}$/.test(name) || !['utility', 'authentication', 'announcement', 'marketing'].includes(cat) || !body) return fail(400, 'Bad Request: name (a-z0-9_), category (utility|authentication|announcement|marketing) and body are required');
      await tcol.doc(b.id + '_' + name).set({ botId: b.id, name, category: cat, body, status: 'pending', createdAt: now() }); return ok({ name, status: 'pending' });
    }
    if (m === 'gettemplates') { const s = await tcol.where('botId', '==', b.id).limit(100).get(); return ok(s.docs.map((d) => ({ name: d.get('name'), category: d.get('category'), body: d.get('body'), status: d.get('status'), reason: d.get('reason') || null }))); }
    if (m === 'getquota') {
      const day = new Date().toISOString().slice(0, 10), u = await db().collection('bizUsage').doc(b.id + '_' + day).get(), oi = db().collection('bizOptins').where('botId', '==', b.id);
      const [inn, out] = await Promise.all([oi.where('optOut', '==', false).count().get(), oi.where('optOut', '==', true).count().get()]);
      return ok({ tier: b.get('tier') || 'sandbox', daily_limit: LIM[b.get('tier')] || LIM.sandbox, sent_today: u.get('n') || 0, opted_in: inn.data().count, opted_out: out.data().count });
    }
    if (m === 'getmessagestatus') {
      const d = await db().collection('chats').doc([b.id, cap(p.chat_id, 128)].sort().join('_')).collection('messages').doc(cap(p.message_id, 128)).get();
      if (!d.exists || d.get('senderId') !== b.id) return fail(400, 'Bad Request: message not found'); return ok({ delivered: d.get('delivered') === true, read: d.get('read') === true });
    }
    const one = async (to, name, vars) => {
      const t = await tcol.doc(b.id + '_' + name).get(); if (!t.exists || t.get('status') !== 'approved') return { to, ok: false, error: 'template_not_approved' };
      const g = await bizGate(b, to, true); if (g) return { to, ok: false, error: g };
      const r = await sendFrom(b.id, to, { text: render(t.get('body'), vars), name: b.get('name'), extra: { template: name } }); return { to, ok: true, message_id: r.id };
    };
    if (m === 'sendtemplate') { const r = await one(cap(p.chat_id || p.to, 128), cap(p.name, 40), p.vars); return r.ok ? ok(r) : fail(403, r.error); }
    const list = typeof p.recipients === 'string' ? JSON.parse(p.recipients) : p.recipients;
    if (!Array.isArray(list) || !list.length || list.length > 100) return fail(400, 'Bad Request: recipients must hold 1-100 items');
    const out = []; for (const x of list) out.push(await one(cap(x.to, 128), cap(p.name, 40), x.vars));
    return ok({ sent: out.filter((x) => x.ok).length, failed: out.filter((x) => !x.ok).length, results: out });
  }

  // ---- Bot API (Telegram-style): /bot<TOKEN>/<method>
  async function botByToken(tok) { const [num, sec] = String(tok).split(':'); if (!/^\d{6,12}$/.test(num) || !sec) return null; const d = await bots().doc('bot_' + num).get(); return d.exists && d.get('tokenHash') === sha(sec) ? d : null; }
  app.all('/bot:token/:method', async (req, res) => {
    const fail = (c, d, x) => res.status(c).json({ ok: false, error_code: c, description: d, ...x }), ok = (r) => res.json({ ok: true, result: r });
    try {
      const b = await botByToken(req.params.token); if (!b) return fail(401, 'Unauthorized'); if (b.get('suspended')) return fail(403, 'Forbidden: this bot is suspended');
      if (over('b:' + b.id, 30)) return fail(429, 'Too Many Requests', { parameters: { retry_after: 1 } });
      const p = { ...req.query, ...(req.body && typeof req.body === 'object' ? req.body : {}) }, me = { id: b.id, is_bot: true, first_name: b.get('name'), username: b.get('username') };
      const m = req.params.method.toLowerCase(), to = cap(p.chat_id, 128);
      const sendMsg = async (spec) => {
        if (!/^[A-Za-z0-9_\-]{1,128}$/.test(to)) return fail(400, 'Bad Request: chat_id is invalid');
        if (over('c:' + b.id + to, 3)) return fail(429, 'Too Many Requests', { parameters: { retry_after: 1 } });
        const chat = await db().collection('chats').doc([b.id, to].sort().join('_')).get();
        if (!chat.exists || !(chat.get('users') || []).includes(to)) return fail(403, "Forbidden: bot can't initiate conversation with a user");
        if (b.get('business') === true) { const g = await bizGate(b, to, false); if (g) return fail(403, g); }
        if (spec.text.length > 4000 || (!spec.text && !spec.extra)) return fail(400, 'Bad Request: message text is empty or too long');
        const markup = p.reply_markup ? cleanMarkup(p.reply_markup) : undefined;
        const r = await sendFrom(b.id, to, { ...spec, markup, name: b.get('name') });
        return ok({ message_id: r.id, from: me, chat: { id: to, type: 'private' }, date: r.date, text: spec.text });
      };
      const url = (k) => (/^https:\/\//.test(String(p[k] || '')) ? String(p[k]).slice(0, 1000) : null);
      switch (m) {
        case 'getme': return ok(me);
        case 'getchat': { const u = await profile(to); return ok({ id: u.id, type: 'private', first_name: u.name, username: u.username }); }
        case 'sendmessage': return sendMsg({ text: cap(p.text, 4001) });
        case 'sendphoto': { const u = url('photo'); return u ? sendMsg({ text: cap(p.caption, 1000), type: 'image', preview: 'Photo', extra: { imageUrl: u } }) : fail(400, 'Bad Request: photo must be an https URL'); }
        case 'senddocument': case 'sendvideo': case 'sendaudio': { const k = m.slice(4), u = url(k); return u ? sendMsg({ text: cap(p.caption, 1000), type: 'file', preview: k[0].toUpperCase() + k.slice(1), extra: { fileUrl: u, fileName: cap(p.file_name, 120) || k } }) : fail(400, `Bad Request: ${k} must be an https URL`); }
        case 'editmessagetext': { const r = db().collection('chats').doc([b.id, to].sort().join('_')).collection('messages').doc(cap(p.message_id, 128)), d = await r.get();
          if (!d.exists || d.get('senderId') !== b.id) return fail(400, 'Bad Request: message not found'); await r.update({ text: cap(p.text, 4000), edited: true, ...(p.reply_markup ? { markup: JSON.stringify(cleanMarkup(p.reply_markup)) } : {}) }); return ok(true); }
        case 'deletemessage': { const r = db().collection('chats').doc([b.id, to].sort().join('_')).collection('messages').doc(cap(p.message_id, 128)), d = await r.get();
          if (!d.exists || d.get('senderId') !== b.id) return fail(400, 'Bad Request: message not found'); await r.delete(); return ok(true); }
        case 'editmessagereplymarkup': { const r = db().collection('chats').doc([b.id, to].sort().join('_')).collection('messages').doc(cap(p.message_id, 128)), d = await r.get();
          if (!d.exists || d.get('senderId') !== b.id) return fail(400, 'Bad Request: message not found'); await r.update({ markup: JSON.stringify(cleanMarkup(p.reply_markup)) }); return ok(true); }
        case 'answercallbackquery': { const id = cap(p.callback_query_id, 64), f = pendingCb.get(id); if (f) { pendingCb.delete(id); f({ text: cap(p.text, 200), alert: p.show_alert === true || p.show_alert === 'true' }); } return ok(true); }
        case 'createtemplate': case 'gettemplates': case 'getquota': case 'getmessagestatus': case 'sendtemplate': case 'sendbulk':
          if (b.get('business') !== true) return fail(403, 'Forbidden: Business API access required'); return await bizApi(m, b, p, ok, fail);
        case 'sendchataction': return ok(true);
        case 'setmycommands': { let c = p.commands; if (typeof c === 'string') c = JSON.parse(c); c = (Array.isArray(c) ? c : []).slice(0, 50).map((x) => ({ command: cap(x.command, 32).replace(/^\//, ''), description: cap(x.description, 100) })); await Promise.all([b.ref.update({ commands: c }), users().doc(b.id).update({ commands: c })]); return ok(true); }
        case 'getmycommands': return ok(b.get('commands') || []);
        case 'setwebhook': { const u = cap(p.url, 500); if (!(await publicUrl(u))) return fail(400, 'Bad Request: url must be a public https address');
          await b.ref.update({ webhookUrl: u, webhookSecret: cap(p.secret_token, 256) }); return ok(true); }
        case 'deletewebhook': await b.ref.update({ webhookUrl: F.FieldValue.delete(), webhookSecret: F.FieldValue.delete() }); return ok(true);
        case 'getwebhookinfo': { const n = (await b.ref.collection('updates').count().get()).data().count; return ok({ url: b.get('webhookUrl') || '', pending_update_count: n }); }
        case 'getupdates': {
          if (b.get('webhookUrl')) return fail(409, 'Conflict: a webhook is active. Call deleteWebhook first.');
          const off = Math.max(0, Number(p.offset) || 0), lim = Math.min(100, Math.max(1, Number(p.limit) || 100)), wait = Math.min(50, Math.max(0, Number(p.timeout) || 0)), col = b.ref.collection('updates');
          if (off > 0) { const old = await col.where('update_id', '<', off).limit(200).get(); if (!old.empty) { const w = db().batch(); old.docs.forEach((d) => w.delete(d.ref)); await w.commit(); } }
          const get = async () => (await col.where('update_id', '>=', off).orderBy('update_id').limit(lim).get()).docs.map((d) => ({ update_id: d.get('update_id'), ...(d.get('message') ? { message: d.get('message') } : {}), ...(d.get('callback_query') ? { callback_query: d.get('callback_query') } : {}) }));
          let r = await get(); if (!r.length && wait) { await new Promise((done) => { const t = setTimeout(done, wait * 1000); bus.once(b.id, () => { clearTimeout(t); done(); }); }); r = await get(); }
          return ok(r); }
        default: return fail(404, 'Not Found: unknown method');
      }
    } catch (e) { console.error('[botapi]', e.message); if (!res.headersSent) fail(400, 'Bad Request: ' + String(e.message).slice(0, 120)); }
  });

  // ---- admin: manage bots
  app.get('/admin/bots', adminGuard, async (_q, res) => { const s = await bots().limit(300).get(); res.json({ items: s.docs.map((d) => ({ id: d.id, name: d.get('name'), username: d.get('username'), ownerId: d.get('ownerId'), suspended: d.get('suspended') === true, verified: d.get('verified') === true })) }); });
  app.post('/admin/bots/:id', adminGuard, async (req, res) => {
    if (!/^bot_\d{6,12}$/.test(req.params.id)) return res.status(400).json({ error: 'INVALID' });
    const a = req.body.action, ref = bots().doc(req.params.id);
    if (a === 'delete') { detach(req.params.id); await Promise.all([ref.delete(), users().doc(req.params.id).delete()]); return res.json({ ok: true }); }
    const o = { suspend: { suspended: true }, unsuspend: { suspended: false }, verify: { verified: true }, unverify: { verified: false } }[a]; if (!o) return res.status(400).json({ error: 'INVALID' });
    await ref.update(o); if (a.includes('verif')) await users().doc(req.params.id).update({ verified: o.verified, ...(o.verified ? { verifiedType: 'verified' } : { verifiedType: F.FieldValue.delete() }) });
    res.json({ ok: true });
  });

  // ---- app -> server: a user tapped an inline button (the app waits up to 4 s for answerCallbackQuery)
  app.post('/bot-callback', async (req, res) => {
    try {
      const u = await verifyBearer(req); if (!u) return res.status(401).json({ error: 'UNAUTHENTICATED' });
      if (over('cb:' + u.uid, 5)) return res.status(429).json({});
      const chatId = cap(req.body.chatId, 300), mid = cap(req.body.messageId, 128), data = cap(req.body.data, 64);
      const chat = await db().collection('chats').doc(chatId).get(); if (!chat.exists || !(chat.get('users') || []).includes(u.uid)) return res.status(403).json({});
      const md = await chat.ref.collection('messages').doc(mid).get(), botUid = md.get('senderId') || '';
      if (!md.exists || !/^bot_\d+$/.test(botUid)) return res.status(404).json({});
      let valid = false; try { valid = JSON.parse(md.get('markup') || '{}').inline_keyboard.flat().some((x) => x.callback_data === data); } catch { /* no keyboard */ }
      if (!valid) return res.status(400).json({});
      const bd = await bots().doc(botUid).get(); if (!bd.exists || bd.get('suspended')) return res.status(404).json({});
      const cid = crypto.randomBytes(8).toString('hex'), from = await profile(u.uid);
      const answer = new Promise((done) => { pendingCb.set(cid, done); setTimeout(() => { pendingCb.delete(cid); done({}); }, 4000).unref(); });
      await pushUpdate(bd, { callback_query: { id: cid, from: { id: from.id, is_bot: false, first_name: from.name, username: from.username }, message: { message_id: mid, chat: { id: u.uid, type: 'private' }, text: md.get('text') || '' }, data } });
      res.json(await answer);
    } catch (e) { console.error('[bots] callback', e.message); res.status(500).json({}); }
  });

  // ---- admin: business accounts and templates
  const DEV = 'official_holidaylink-developers';
  app.get('/admin/business', adminGuard, async (_q, res) => { const s = await bots().where('business', '==', true).limit(200).get();
    res.json({ items: s.docs.map((d) => ({ id: d.id, name: d.get('name'), username: d.get('username'), ownerId: d.get('ownerId'), tier: d.get('tier') || 'sandbox', suspended: d.get('suspended') === true })) }); });
  app.post('/admin/business/:id', adminGuard, async (req, res) => { if (!/^bot_\d{6,12}$/.test(req.params.id) || !LIM[req.body.tier]) return res.status(400).json({ error: 'INVALID' });
    await bots().doc(req.params.id).update({ tier: req.body.tier }); res.json({ ok: true }); });
  app.get('/admin/templates', adminGuard, async (_q, res) => { const s = await db().collection('bizTemplates').where('status', '==', 'pending').limit(100).get();
    res.json({ items: s.docs.map((d) => ({ id: d.id, botId: d.get('botId'), name: d.get('name'), category: d.get('category'), body: d.get('body') })) }); });
  app.post('/admin/templates/:id', adminGuard, async (req, res) => {
    const st = req.body.status, ref = db().collection('bizTemplates').doc(String(req.params.id).slice(0, 80)), d = await ref.get();
    if (!['approved', 'rejected'].includes(st) || !d.exists) return res.status(400).json({ error: 'INVALID' });
    const reason = cap(req.body.reason, 200); await ref.update({ status: st, reason: reason || null, reviewedAt: now() });
    const owner = (await bots().doc(d.get('botId')).get()).get('ownerId');
    if (owner) sendFrom(DEV, owner, { text: `Your template "${d.get('name')}" was ${st}.${reason ? ' Reason: ' + reason : ''}`, name: 'HolidayLink Developers' }).catch(() => {});
    res.json({ ok: true }); });
  app.post('/admin/dev-applications/:id/business', adminGuard, async (req, res) => {
    const ref = db().collection('devApplications').doc(String(req.params.id).slice(0, 80)), d = await ref.get(); if (!d.exists || !d.get('uid')) return res.status(404).json({ error: 'NOT_FOUND' });
    if (d.get('businessBotId')) return res.status(409).json({ error: 'EXISTS' });
    const slug = String(d.get('org')).toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 20) || 'business'; let username = slug;
    for (let i = 0; i < 5 && (!(await users().where('username', '==', username).limit(1).get()).empty || !(await bots().where('username', '==', username).limit(1).get()).empty); i++) username = slug + crypto.randomInt(100, 999);
    const { id, token } = await createBotAccount({ owner: d.get('uid'), name: d.get('org'), username, business: true, tier: LIM[req.body.tier] ? req.body.tier : 'sandbox' });
    await ref.update({ status: 'approved', businessBotId: id, reviewedAt: now() });
    const temp = await ensureDevAccount(db, F, d.get('uid'));
    sendFrom(DEV, d.get('uid'), { text: `Your Business API account "${d.get('org')}" (@${username}) is approved.\n\nAPI token (keep it secret):\n${token}\n\n${credsText(temp)}`, name: 'HolidayLink Developers' }).catch(() => {});
    res.json({ ok: true, id }); });

  // ---- developer portal API (phone + password login; owners manage only their own bots)
  const loginTries = new Map(); setInterval(() => loginTries.clear(), 3600e3).unref();
  const devGuard = (req, res, next) => { const s = verifyDev((req.headers.authorization || '').replace(/^Bearer /, '')); if (!s) return res.status(401).json({ error: 'UNAUTHENTICATED' }); req.dev = s; next(); };
  const dw = (fn) => async (req, res) => { try { await fn(req, res); } catch (e) { console.error('[dev]', e.message); if (!res.headersSent) res.status(500).json({ error: 'SERVER', message: 'Something went wrong.' }); } };
  const mine = async (req, res) => { const d = await bots().doc(String(req.params.id)).get(); if (!d.exists || d.get('ownerId') !== req.dev.uid) { res.status(404).json({ error: 'NOT_FOUND' }); return null; } return d; };
  const viaApi = async (m, b, p) => { let out; await bizApi(m, b, p, (r) => { out = { status: 200, body: { ok: true, result: r } }; }, (c, d) => { out = { status: c, body: { ok: false, description: d } }; }); return out; };
  app.post('/dev/login', dw(async (req, res) => {
    const now0 = Date.now(), tries = (loginTries.get(req.ip) || []).filter((t) => now0 - t < 600e3); tries.push(now0); loginTries.set(req.ip, tries);
    if (tries.length > 10) return res.status(429).json({ error: 'RATE_LIMITED', message: 'Too many attempts. Try again in a few minutes.' });
    const phone = normalizePhone(cap(req.body.phone, 30)), u = await users().where('phone', '==', phone).limit(1).get();
    const acc = u.empty ? null : await db().collection('devAccounts').doc(u.docs[0].id).get();
    if (!acc || !acc.exists || !checkPw(String(req.body.password || '').slice(0, 200), acc.get('passHash'))) return res.status(401).json({ error: 'BAD_LOGIN', message: 'Wrong phone number or password, or no developer account yet.' });
    res.json({ token: signDev(u.docs[0].id), mustChange: acc.get('mustChange') === true, name: u.docs[0].get('name') || '' }); }));
  app.post('/dev/password', devGuard, dw(async (req, res) => {
    const ref = db().collection('devAccounts').doc(req.dev.uid), a = await ref.get(), np = String(req.body.new || '');
    if (!a.exists || !checkPw(String(req.body.old || ''), a.get('passHash'))) return res.status(401).json({ error: 'BAD_LOGIN', message: 'Current password is wrong.' });
    if (np.length < 10) return res.status(400).json({ error: 'INVALID', message: 'Use at least 10 characters.' });
    await ref.update({ passHash: hashPw(np), mustChange: false }); res.json({ ok: true }); }));
  app.get('/dev/overview', devGuard, dw(async (req, res) => { const p = await users().doc(req.dev.uid).get(), s = await bots().where('ownerId', '==', req.dev.uid).limit(50).get();
    res.json({ name: p.get('name') || '', bots: s.docs.map((d) => ({ id: d.id, name: d.get('name'), username: d.get('username'), business: d.get('business') === true, tier: d.get('tier') || null, suspended: d.get('suspended') === true })) }); }));
  app.get('/dev/bots/:id', devGuard, dw(async (req, res) => { const b = await mine(req, res); if (!b) return;
    const tpl = await db().collection('bizTemplates').where('botId', '==', b.id).limit(100).get(); let quota = null;
    if (b.get('business') === true) quota = (await viaApi('getquota', b, {})).body.result;
    res.json({ id: b.id, name: b.get('name'), username: b.get('username'), business: b.get('business') === true, tier: b.get('tier') || null, webhookUrl: b.get('webhookUrl') || '', commands: b.get('commands') || [], quota,
      templates: tpl.docs.map((d) => ({ name: d.get('name'), category: d.get('category'), body: d.get('body'), status: d.get('status'), reason: d.get('reason') || null })) }); }));
  app.post('/dev/bots/:id/token', devGuard, dw(async (req, res) => { const b = await mine(req, res); if (!b) return; const secret = crypto.randomBytes(24).toString('base64url');
    await b.ref.update({ tokenHash: sha(secret) }); res.json({ token: `${b.id.slice(4)}:${secret}` }); }));
  app.post('/dev/bots/:id/webhook', devGuard, dw(async (req, res) => { const b = await mine(req, res); if (!b) return; const u = cap(req.body.url, 500);
    if (!u) { await b.ref.update({ webhookUrl: F.FieldValue.delete(), webhookSecret: F.FieldValue.delete() }); return res.json({ ok: true }); }
    if (!(await publicUrl(u))) return res.status(400).json({ error: 'INVALID', message: 'The URL must be a public https address.' });
    await b.ref.update({ webhookUrl: u, webhookSecret: cap(req.body.secret, 256) }); res.json({ ok: true }); }));
  app.get('/dev/bots/:id/contacts', devGuard, dw(async (req, res) => { const b = await mine(req, res); if (!b) return;
    const s = await db().collection('bizOptins').where('botId', '==', b.id).limit(500).get();
    res.json({ items: await Promise.all(s.docs.map(async (d) => ({ uid: d.get('uid'), name: (await profile(d.get('uid'))).name, optOut: d.get('optOut') === true }))) }); }));
  app.post('/dev/bots/:id/templates', devGuard, dw(async (req, res) => { const b = await mine(req, res); if (!b) return; if (b.get('business') !== true) return res.status(403).json({ error: 'NOT_BUSINESS' });
    const r = await viaApi('createtemplate', b, req.body); res.status(r.status).json(r.body); }));
  app.post('/dev/bots/:id/send', devGuard, dw(async (req, res) => { const b = await mine(req, res); if (!b) return; if (b.get('business') !== true) return res.status(403).json({ error: 'NOT_BUSINESS' });
    const r = await viaApi('sendbulk', b, { name: req.body.name, recipients: req.body.recipients }); res.status(r.status).json(r.body); }));

  // ---- start
  (async () => {
    if (!admin.apps.length) return;
    const bf = users().doc(BF), ex = await bf.get(); const t = ex.exists ? ex.get('createdAt') : now();
    await bf.set({ name: 'HolidayLink Bots', username: 'botfather', bio: 'Create and manage your bots.', about: 'Create and manage your bots.', isBot: true, official: true, verified: true, verifiedType: 'official', online: false, commands: [['newbot', 'Create a new bot'], ['mybots', 'List your bots'], ['help', 'Show all commands'], ['cancel', 'Cancel the current action']].map(([command, description]) => ({ command, description })), ...(ex.exists ? {} : { createdAt: t }) }, { merge: true });
    await users().doc(DEV).set({ name: 'HolidayLink Developers', username: 'holidaylink_developers', bio: 'Official HolidayLink developer program', about: 'Official HolidayLink developer program', official: true, verified: true, verifiedType: 'official', replyMode: 'none', online: false }, { merge: true });
    attach(BF, t.toMillis(), father);
    (await bots().limit(1000).get()).docs.filter((d) => !d.get('suspended')).forEach(attachBot);
    console.log('[bots] BotFather ready');
  })().catch((e) => console.error('[bots] init failed', e.message));
}
