// Shareable links (holidaylink.org/g/<group>, /u/<username>), public previews for the website, and ban review requests.
export function mountLinks(app, { admin, db, verifyBearer }) {
  const F = admin.firestore, now = () => F.Timestamp.now();
  const safe = (s) => /^[A-Za-z0-9_\-]{6,200}$/.test(String(s));
  const first = (...v) => v.find((x) => typeof x === 'string' && x) || '';
  const hits = new Map(); setInterval(() => hits.clear(), 600e3).unref();
  const limited = (k, max) => { const n = (hits.get(k) || 0) + 1; hits.set(k, n); return n > max; };

  app.get('/public/group/:code', async (req, res) => {
    try {
      if (!safe(req.params.code)) return res.status(404).json({});
      const d = await db().collection('chats').doc(req.params.code).get();
      if (!d.exists || d.get('isGroup') !== true || d.get('inviteLinksDisabled') === true) return res.status(404).json({});
      res.set('Cache-Control', 'public, max-age=60');
      res.json({ name: first(d.get('groupName'), d.get('name'), d.get('title')) || 'HolidayLink group', photo: first(d.get('groupPhoto'), d.get('photoUrl'), d.get('avatarUrl'), d.get('photo')), description: first(d.get('description'), d.get('about')), members: (d.get('users') || []).length });
    } catch (e) { res.status(404).json({}); }
  });
  app.get('/public/user/:username', async (req, res) => {
    try {
      const name = String(req.params.username).toLowerCase().replace(/^@/, '').slice(0, 40);
      const s = await db().collection('users').where('username', '==', name).limit(1).get();
      if (s.empty || s.docs[0].get('banned') === true) return res.status(404).json({});
      const d = s.docs[0]; res.set('Cache-Control', 'public, max-age=60');
      res.json({ name: d.get('name') || name, username: name, bio: first(d.get('bio'), d.get('about')), photo: first(d.get('profilePic'), d.get('avatarUrl'), d.get('photoUrl')), verified: d.get('verified') === true });
    } catch (e) { res.status(404).json({}); }
  });

  // The app calls this when a link is tapped: joins the group or opens a chat, and returns the chat id.
  app.post('/links/open', async (req, res) => {
    try {
      const u = await verifyBearer(req); if (!u) return res.status(401).json({ error: 'UNAUTHENTICATED' });
      if (limited('lo:' + u.uid, 40)) return res.status(429).json({ message: 'Too many attempts. Try again later.' });
      const kind = req.body.kind, value = String(req.body.value || '').slice(0, 200);
      if (kind === 'g') {
        if (!safe(value)) return res.json({ message: 'This group link is not valid.' });
        const ref = db().collection('chats').doc(value), d = await ref.get();
        if (!d.exists || d.get('isGroup') !== true) return res.json({ message: 'This group link is not valid.' });
        if (d.get('inviteLinksDisabled') === true) return res.json({ message: 'This group link was turned off by an admin.' });
        const members = d.get('users') || [];
        if (!members.includes(u.uid)) {
          if (members.length >= 1024) return res.json({ message: 'This group is full.' });
          await ref.update({ users: F.FieldValue.arrayUnion(u.uid), members: F.FieldValue.arrayUnion(u.uid), updatedAt: now() });
        }
        return res.json({ chatId: value });
      }
      if (kind === 'u') {
        const name = value.toLowerCase().replace(/^@/, ''), s = await db().collection('users').where('username', '==', name).limit(1).get();
        if (s.empty) return res.json({ message: 'That person was not found.' });
        const other = s.docs[0].id; if (other === u.uid) return res.json({ message: 'That is your own link.' });
        const chatId = [u.uid, other].sort().join('_');
        await db().collection('chats').doc(chatId).set({ users: [u.uid, other], isGroup: false }, { merge: true });
        return res.json({ chatId });
      }
      res.json({ message: 'This link is not valid.' });
    } catch (e) { console.error('[links/open]', e.message); res.status(500).json({ message: 'Something went wrong.' }); }
  });

  // A banned user taps "Request a review" in the app.
  app.post('/ban-appeal', async (req, res) => {
    try {
      const u = await verifyBearer(req); if (!u) return res.status(401).json({ error: 'UNAUTHENTICATED' });
      if (limited('ba:' + u.uid, 6)) return res.status(429).json({ error: 'RATE_LIMITED' });
      const p = await db().collection('users').doc(u.uid).get(); if (p.get('banned') !== true) return res.json({ ok: true });
      const ex = await db().collection('banReviews').where('uid', '==', u.uid).where('status', '==', 'pending').limit(1).get();
      if (ex.empty) await db().collection('banReviews').add({ uid: u.uid, note: String(req.body.note || '').slice(0, 500), status: 'pending', createdAt: now() });
      res.json({ ok: true });
    } catch (e) { console.error('[ban-appeal]', e.message); res.status(500).json({ error: 'SERVER' }); }
  });
}
