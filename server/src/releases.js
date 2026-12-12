// App releases the admin has approved in the website. /app/latest serves these first.
export async function approvedRelease(db) {
  const s = await db().collection('releases').where('status', '==', 'approved').limit(30).get();
  let best = null;
  for (const d of s.docs) { const code = Number(d.get('versionCode') || 0); if (code > 0 && /^https:\/\//.test(d.get('apkUrl') || '') && (!best || code > best.code)) best = { code, d }; }
  return best ? { versionName: String(best.d.get('versionName') || `v${best.code}`), code: best.code, url: `/app/release-download/${best.code}`, notes: String(best.d.get('notes') || ''), publishedAt: String(best.d.get('approvedAt') || ''), mandatory: best.d.get('mandatory') === true } : null;
}
export function mountReleases(app, { db }) {
  app.get('/app/release-download/:code', async (req, res) => {
    try {
      const code = Number(req.params.code), s = await db().collection('releases').where('status', '==', 'approved').limit(30).get();
      const d = s.docs.find((x) => Number(x.get('versionCode')) === code);
      if (!d) return res.status(404).json({ error: 'NO_APK' });
      res.redirect(302, d.get('apkUrl'));
    } catch (e) { console.error('[release-download]', e.message); res.status(503).json({ error: 'UNAVAILABLE' }); }
  });
}
