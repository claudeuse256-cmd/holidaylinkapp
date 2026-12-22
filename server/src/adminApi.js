// Serves the admin session, sub-admin and settings functions at /admin-api/<name>.
// The website forwards /api/<name> here, so the existing admin pages keep their login and permissions.
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const NAMES = ['admin-login', 'admin-verify', 'admin-ping', 'admin-manage', 'admin-app', 'admin-quicklinks', 'admin-set-user-password', 'firebase-config'];

export function mountAdminApi(app) {
  const handlers = Object.fromEntries(NAMES.map((n) => [n, require(`./admin-api/${n}.cjs`).handler]));
  app.all('/admin-api/:name', async (req, res) => {
    const h = handlers[req.params.name]; if (!h) return res.status(404).json({ error: 'Not found' });
    try {
      const r = await h({ httpMethod: req.method, headers: req.headers, queryStringParameters: req.query, path: req.path, body: req.method === 'GET' ? null : JSON.stringify(req.body || {}) });
      res.status(r.statusCode || 200); for (const [k, v] of Object.entries(r.headers || {})) res.set(k, v);
      res.send(r.body ?? '');
    } catch (e) { console.error('[admin-api]', req.params.name, e.message); res.status(500).json({ error: 'Server error' }); }
  });
}
export const core = require('./admin-api/_lib/admin-core.cjs');
