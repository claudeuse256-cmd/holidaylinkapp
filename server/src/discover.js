// People discovery: saves a user's device location (server-only) and returns people nearby with rounded distances.
export function mountDiscover(app, { admin, db, verifyBearer }) {
  const F = admin.firestore, now = () => F.Timestamp.now();
  const hits = new Map(); setInterval(() => hits.clear(), 60e3).unref();
  const limited = (k, max) => { const n = (hits.get(k) || 0) + 1; hits.set(k, n); return n > max; };
  const km = (a, b, c, d) => { const r = Math.PI / 180, x = (c - a) * r, y = (d - b) * r, h = Math.sin(x / 2) ** 2 + Math.cos(a * r) * Math.cos(c * r) * Math.sin(y / 2) ** 2; return 12742 * Math.asin(Math.sqrt(h)); };

  app.post('/me/location', async (req, res) => {
    try {
      const u = await verifyBearer(req); if (!u) return res.status(401).json({ error: 'UNAUTHENTICATED' });
      if (limited('loc:' + u.uid, 6)) return res.status(429).json({ error: 'RATE_LIMITED' });
      const ref = db().collection('locations').doc(u.uid);
      if (req.body.enabled === false) { await ref.set({ enabled: false, updatedAt: now() }, { merge: true }); return res.json({ ok: true }); }
      const lat = Number(req.body.lat), lng = Number(req.body.lng);
      if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) return res.status(400).json({ error: 'INVALID' });
      await ref.set({ lat, lng, enabled: true, updatedAt: now() }, { merge: true });
      res.json({ ok: true });
    } catch (e) { console.error('[location]', e.message); res.status(500).json({ error: 'SERVER' }); }
  });

  app.get('/discover/nearby', async (req, res) => {
    try {
      const u = await verifyBearer(req); if (!u) return res.status(401).json({ error: 'UNAUTHENTICATED' });
      if (limited('near:' + u.uid, 20)) return res.status(429).json({ items: [] });
      const me = await db().collection('locations').doc(u.uid).get();
      if (!me.exists || me.get('enabled') !== true) return res.json({ items: [], hasLocation: false });
      const lat = me.get('lat'), lng = me.get('lng'), box = 0.45, lngBox = box / Math.max(0.2, Math.cos(lat * Math.PI / 180));
      const s = await db().collection('locations').where('lat', '>=', lat - box).where('lat', '<=', lat + box).limit(500).get();
      const near = s.docs.filter((d) => d.id !== u.uid && d.get('enabled') === true && Math.abs(d.get('lng') - lng) <= lngBox)
        .map((d) => ({ id: d.id, d: km(lat, lng, d.get('lat'), d.get('lng')) })).filter((x) => x.d <= 50).sort((a, b) => a.d - b.d).slice(0, 60);
      if (!near.length) return res.json({ items: [], hasLocation: true });
      const docs = await db().getAll(...near.map((x) => db().collection('users').doc(x.id)));
      const items = [];
      docs.forEach((d, i) => {
        if (!d.exists || d.get('banned') === true || d.get('isBot') === true || d.get('official') === true || !d.get('name')) return;
        const seen = d.get('lastSeen')?.toMillis?.() || null;
        items.push({ id: d.id, name: d.get('name'), username: d.get('username') || '', avatarUrl: d.get('profilePic') || null, km: Math.max(1, Math.round(near[i].d)), online: d.get('online') === true && !!seen && Date.now() - seen < 150e3, lastSeenMs: seen });
      });
      res.json({ items, hasLocation: true });
    } catch (e) { console.error('[nearby]', e.message); res.status(500).json({ items: [] }); }
  });
}
