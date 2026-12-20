// App releases selected/published by admin. /app/latest serves ONLY the active admin-selected release.
const GITHUB_REPO = String(process.env.GITHUB_REPO || 'claudeuse256-cmd/holidaylinkapp').trim();
const GITHUB_TOKEN = String(process.env.GITHUB_TOKEN || '').trim();

function codeFromTag(tag) {
  const m = String(tag || '').match(/(\d+)/);
  return m ? Number(m[1]) : 0;
}

async function githubGet(path) {
  if (!GITHUB_TOKEN) throw new Error('GITHUB_TOKEN is not configured on the server (Render env var GITHUB_TOKEN).');
  const response = await fetch(`https://api.github.com/repos/${GITHUB_REPO}${path}`, {
    headers: {
      Authorization: `Bearer ${GITHUB_TOKEN}`,
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
      'User-Agent': 'HolidayLink-Server'
    }
  });
  if (!response.ok) {
    const detail = response.status === 401
      ? 'GitHub returned 401: token is invalid/expired or lacks access to this repo. Set a valid Render env GITHUB_TOKEN (PAT with repo read access to ' + GITHUB_REPO + ').'
      : response.status === 404
        ? `GitHub repo/release not found (${GITHUB_REPO}). Check GITHUB_REPO and token access.`
        : `GitHub request failed (${response.status}).`;
    throw new Error(detail);
  }
  return response.json();
}

function pickApk(release) {
  return (release.assets || []).find((a) => /\.apk$/i.test(String(a.name || ''))) || null;
}

function normalizeGithubRelease(r) {
  const code = codeFromTag(r.tag_name || r.name);
  const apk = pickApk(r);
  return {
    source: 'github',
    githubReleaseId: r.id,
    tagName: String(r.tag_name || ''),
    versionName: String(r.name || r.tag_name || (code ? `v${code}` : 'Release')),
    versionCode: code,
    notes: String(r.body || ''),
    publishedAt: String(r.published_at || r.created_at || ''),
    apkName: apk ? String(apk.name || '') : '',
    apkUrl: apk ? String(apk.browser_download_url || '') : '',
    githubAssetId: apk ? apk.id : null,
    htmlUrl: String(r.html_url || '')
  };
}

export async function listGithubReleases(limit = 20) {
  const rows = await githubGet(`/releases?per_page=${Math.min(50, Math.max(1, limit))}`);
  return (Array.isArray(rows) ? rows : []).map(normalizeGithubRelease).filter((r) => r.versionCode > 0 || r.apkUrl);
}

export async function approvedRelease(db) {
  // Admin-pointed release only: prefer the one explicitly marked active.
  const s = await db().collection('releases').where('status', '==', 'approved').limit(50).get();
  const docs = s.docs.map((d) => ({ id: d.id, d }));
  const active = docs.find((x) => x.d.get('active') === true) || null;
  let chosen = active;
  if (!chosen) {
    // Backward compat: if no active flag exists yet, use highest approved versionCode.
    let best = null;
    for (const row of docs) {
      const code = Number(row.d.get('versionCode') || 0);
      if (code > 0 && (!best || code > best.code)) best = { code, row };
    }
    chosen = best ? best.row : null;
  }
  if (!chosen) return null;
  const d = chosen.d;
  const code = Number(d.get('versionCode') || 0);
  const apkUrl = String(d.get('apkUrl') || '');
  if (!code || !/^https:\/\//.test(apkUrl)) return null;
  return {
    id: chosen.id,
    versionName: String(d.get('versionName') || `v${code}`),
    code,
    url: `/app/release-download/${code}`,
    notes: String(d.get('notes') || ''),
    publishedAt: String(d.get('publishedAt') || d.get('approvedAt') || ''),
    mandatory: d.get('mandatory') === true
  };
}

export function mountReleases(app, { db, guard }) {
  app.get('/app/release-download/:code', async (req, res) => {
    try {
      const code = Number(req.params.code);
      const selected = await approvedRelease(db);
      if (!selected || selected.code !== code) return res.status(404).json({ error: 'NO_APK' });
      const snap = await db().collection('releases').doc(selected.id).get();
      const apkUrl = String(snap.get('apkUrl') || '');
      if (!/^https:\/\//.test(apkUrl)) return res.status(404).json({ error: 'NO_APK' });
      res.redirect(302, apkUrl);
    } catch (e) { console.error('[release-download]', e.message); res.status(503).json({ error: 'UNAVAILABLE' }); }
  });

  if (!guard) return;

  app.get('/admin/releases/github', guard, async (_req, res) => {
    try {
      const items = await listGithubReleases(20);
      res.json({ items });
    } catch (e) {
      res.status(502).json({ error: 'GITHUB_FAILED', message: e.message });
    }
  });

  app.get('/admin/releases', guard, async (_req, res) => {
    try {
      const s = await db().collection('releases').limit(100).get();
      const items = s.docs.map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => Number(b.versionCode || 0) - Number(a.versionCode || 0));
      res.json({ items });
    } catch (e) {
      res.status(500).json({ error: 'FAILED', message: e.message });
    }
  });

  app.post('/admin/releases', guard, async (req, res) => {
    try {
      const body = req.body || {};
      const versionCode = Number(body.versionCode || 0);
      const apkUrl = String(body.apkUrl || '').trim();
      const versionName = String(body.versionName || (versionCode ? `v${versionCode}` : '')).trim();
      if (!versionCode || !/^https:\/\//.test(apkUrl) || !versionName) {
        return res.status(400).json({ error: 'INVALID', message: 'versionCode, versionName and https apkUrl are required.' });
      }
      const doc = {
        versionCode,
        versionName,
        apkUrl,
        notes: String(body.notes || '').trim(),
        mandatory: body.mandatory === true,
        status: body.status === 'approved' ? 'approved' : 'draft',
        active: body.active === true,
        source: String(body.source || 'manual').trim() || 'manual',
        githubReleaseId: body.githubReleaseId || null,
        githubAssetId: body.githubAssetId || null,
        tagName: String(body.tagName || '').trim() || null,
        publishedAt: String(body.publishedAt || '').trim() || new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        updatedBy: req.admin?.sub || null
      };
      const id = String(body.id || '').trim();
      let ref;
      if (id) { ref = db().collection('releases').doc(id); await ref.set(doc, { merge: true }); }
      else { ref = await db().collection('releases').add({ ...doc, createdAt: new Date().toISOString() }); }
      if (doc.active === true && doc.status === 'approved') {
        const s = await db().collection('releases').where('status', '==', 'approved').get();
        const batch = db().batch();
        s.docs.forEach((d) => { if (d.id !== ref.id && d.get('active') === true) batch.update(d.ref, { active: false }); });
        await batch.commit();
      }
      res.json({ ok: true, id: ref.id });
    } catch (e) {
      res.status(500).json({ error: 'FAILED', message: e.message });
    }
  });

  app.post('/admin/releases/:id/activate', guard, async (req, res) => {
    try {
      const id = String(req.params.id || '');
      const ref = db().collection('releases').doc(id);
      const snap = await ref.get();
      if (!snap.exists) return res.status(404).json({ error: 'NOT_FOUND' });
      const s = await db().collection('releases').where('status', '==', 'approved').get();
      const batch = db().batch();
      s.docs.forEach((d) => batch.update(d.ref, { active: d.id === id }));
      batch.update(ref, { status: 'approved', active: true, approvedAt: new Date().toISOString(), approvedBy: req.admin?.sub || null });
      await batch.commit();
      res.json({ ok: true });
    } catch (e) {
      res.status(500).json({ error: 'FAILED', message: e.message });
    }
  });
}
