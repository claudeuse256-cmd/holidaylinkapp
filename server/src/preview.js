// Link previews for chat messages (title, description, picture; TikTok and YouTube also get a player address).
import dns from 'node:dns/promises';
import net from 'node:net';

const PRIVATE = /^(10\.|127\.|0\.|169\.254\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|::1|f[cd]|fe80)/i;
const cache = new Map();

async function isPublic(u) {
  try { const x = new URL(u); if (!/^https?:$/.test(x.protocol)) return false; const a = await dns.lookup(x.hostname, { all: true });
    return a.length > 0 && a.every(({ address }) => net.isIP(address) && !PRIVATE.test(address)); } catch { return false; }
}
const decode = (s) => String(s).replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;|&#x27;/g, "'").replace(/&lt;/g, '<').replace(/&gt;/g, '>').trim();

async function getPage(u, hops = 0) {
  if (hops > 4 || !(await isPublic(u))) return null;
  const r = await fetch(u, { redirect: 'manual', headers: { 'User-Agent': 'facebookexternalhit/1.1 (+https://holidaylink.org)', Accept: 'text/html,application/xhtml+xml', 'Accept-Language': 'en' }, signal: AbortSignal.timeout(6000) });
  if ([301, 302, 303, 307, 308].includes(r.status)) { const loc = r.headers.get('location'); return loc ? getPage(new URL(loc, u).toString(), hops + 1) : null; }
  if (!r.ok || !/html/i.test(r.headers.get('content-type') || '')) return { url: u, html: '' };
  const reader = r.body.getReader(); let html = '', n = 0;
  while (n < 400000) { const { done, value } = await reader.read(); if (done) break; n += value.length; html += Buffer.from(value).toString('utf8'); if (html.includes('</head>')) break; }
  reader.cancel().catch(() => {}); return { url: u, html };
}
function metas(html) {
  const m = {};
  for (const t of html.match(/<meta\s[^>]*>/gi) || []) {
    const k = (/(?:property|name)\s*=\s*["']([^"']+)["']/i.exec(t) || [])[1], v = (/content\s*=\s*["']([^"']*)["']/i.exec(t) || [])[1];
    if (k && v != null && !(k.toLowerCase() in m)) m[k.toLowerCase()] = decode(v);
  }
  m._title = decode((/<title[^>]*>([^<]*)<\/title>/i.exec(html) || [])[1] || '');
  return m;
}
const youtubeId = (u) => { try { const x = new URL(u); if (x.hostname === 'youtu.be') return x.pathname.slice(1, 12); if (/youtube\.com$/.test(x.hostname)) return x.searchParams.get('v') || (/\/(shorts|embed|live)\/([\w-]{11})/.exec(x.pathname) || [])[2] || ''; } catch { /* not a url */ } return ''; };

async function build(url) {
  const page = await getPage(url); if (!page) return {};
  const finalUrl = page.url, host = new URL(finalUrl).hostname.replace(/^www\./, '');
  const out = { url: finalUrl, title: '', description: '', image: '', site: host, embed: null };
  const m = metas(page.html);
  out.title = m['og:title'] || m['twitter:title'] || m._title; out.description = m['og:description'] || m['twitter:description'] || m.description || '';
  out.site = m['og:site_name'] || out.site; const img = m['og:image'] || m['twitter:image'] || '';
  if (img) { try { out.image = new URL(img, finalUrl).toString(); } catch { /* bad image url */ } }
  if (/(^|\.)tiktok\.com$/.test(host)) {
    try {
      const o = await fetch('https://www.tiktok.com/oembed?url=' + encodeURIComponent(finalUrl), { signal: AbortSignal.timeout(6000) }).then((r) => r.json());
      const id = (/data-video-id="(\d+)"/.exec(o.html || '') || /\/video\/(\d+)/.exec(finalUrl) || [])[1];
      out.site = 'TikTok'; out.title = o.title || out.title; out.description = o.author_name ? '@' + String(o.author_name).replace(/^@/, '') : out.description;
      out.image = o.thumbnail_url || out.image; if (id) out.embed = 'https://www.tiktok.com/embed/v2/' + id;
    } catch { /* keep the page data */ }
  }
  const yt = youtubeId(finalUrl);
  if (yt) { out.site = 'YouTube'; out.embed = 'https://www.youtube.com/embed/' + yt; if (!out.image) out.image = `https://i.ytimg.com/vi/${yt}/hqdefault.jpg`; }
  if (!out.title && !out.image) return {};
  out.title = out.title.slice(0, 200); out.description = out.description.slice(0, 300); return out;
}
export async function preview(url) {
  const hit = cache.get(url); if (hit && Date.now() - hit.at < 3600e3) return hit.data;
  const data = await build(url).catch(() => ({}));
  if (cache.size > 500) cache.delete(cache.keys().next().value);
  cache.set(url, { at: Date.now(), data }); return data;
}
export function mountPreview(app, { verifyBearer }) {
  const hits = new Map(); setInterval(() => hits.clear(), 60e3).unref();
  app.get('/link-preview', async (req, res) => {
    try {
      const u = await verifyBearer(req); if (!u) return res.status(401).json({});
      const n = (hits.get(u.uid) || 0) + 1; hits.set(u.uid, n); if (n > 40) return res.status(429).json({});
      const url = String(req.query.url || '').slice(0, 1000); if (!/^https?:\/\//i.test(url)) return res.json({});
      res.json(await preview(url));
    } catch (e) { res.json({}); }
  });
}
