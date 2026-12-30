import { verifyPesajetWebhook, webhookDiagnostics, probeSignature } from './pesajetWebhook.js';

function failureBody(req) {
  const diag = webhookDiagnostics(req);
  console.error('[webhook] invalid signature', diag);
  return {
    error: 'INVALID_SIGNATURE',
    secretKind: diag.secretKind,
    secretLen: diag.secretLen,
    secretQuoted: diag.secretQuoted,
    secretWhitespace: diag.secretHadWhitespace,
    rawLen: diag.rawLen,
    rawHasSig: diag.rawHasSignatureField,
    bodySig: diag.bodyHasSignature,
    sigFormat: diag.sigFormat,
    sigLen: diag.sigLengths.join(','),
    variants: diag.variantsTried,
    diag,
  };
}

/**
 * One verified PesaJet webhook for every payment product. Each mounted module
 * registers { name, handle(body) } on app.locals.pesajetWebhookHandlers.
 */
export function mountPesajetWebhook(app) {
  let lastTest = null;

  const dispatch = async (req, res) => {
    try {
      const verified = verifyPesajetWebhook(req);
      if (!verified.ok) {
        if (String(req.body?.event || '').toLowerCase() === 'webhook.test') {
          lastTest = {
            at: new Date().toISOString(),
            raw: typeof req.rawBody === 'string' ? req.rawBody.slice(0, 5000) : '',
            signature: String(req.headers['x-webhook-signature'] || ''),
            bodyKeys: Object.keys(req.body || {}),
          };
        }
        return res.status(401).json(failureBody(req));
      }
      if (verified.matched && verified.matched !== 'as-set') {
        console.warn('[webhook] signature matched via fallback', verified.matched);
      }
      const body = req.body && typeof req.body === 'object' ? req.body : {};
      const handlers = Array.isArray(app.locals.pesajetWebhookHandlers) ? app.locals.pesajetWebhookHandlers : [];
      const handled = [];
      for (const entry of handlers) {
        try {
          const ok = await entry.handle(body);
          handled.push({ name: entry.name, ok: ok !== false });
        } catch (e) {
          console.error(`[webhook/${entry.name}]`, e.message);
          handled.push({ name: entry.name, error: true });
        }
      }
      res.json({ ok: true, handled });
    } catch (e) {
      console.error('[webhook]', e.message);
      res.status(500).json({ error: 'FAILED' });
    }
  };

  // Canonical URL plus aliases for older dashboard configurations.
  for (const path of ['/monetise/pay/webhook', '/papers/payment/webhook', '/pay/webhook']) {
    app.post(path, dispatch);
  }

  app.get('/monetise/pay/webhook/last-test', (_req, res) => {
    res.json(lastTest || { empty: true });
  });

  // Temporary diagnostic: can the merchant API key read the webhook config
  // directly from PesaJet? Values are never returned, only shape.
  app.get('/monetise/pay/webhook/merchant-check', async (_req, res) => {
    const key = String(process.env.PESAJET_API_KEY || process.env.PESAJET_SECRET_KEY || '').trim();
    const base = String(process.env.PESAJET_BASE_URL || 'https://payments.pesajet.com/api/v1').replace(/\/+$/, '');
    const out = {
      render: {
        serviceId: process.env.RENDER_SERVICE_ID || '',
        serviceName: process.env.RENDER_SERVICE_NAME || '',
        host: process.env.RENDER_EXTERNAL_HOSTNAME || '',
      },
      keySet: !!key,
    };
    if (!key) return res.json(out);
    out.api = {};
    for (const path of ['/merchants/webhook', '/merchants/credentials']) {
      try {
        const r = await fetch(`${base}${path}`, {
          headers: { 'X-API-Key': key, Authorization: `Bearer ${key}`, Accept: 'application/json' },
        });
        const text = await r.text();
        let data = null;
        try { data = JSON.parse(text); } catch { data = null; }
        const source = data && typeof data === 'object' ? (data.data && typeof data.data === 'object' ? data.data : data) : {};
        const shape = {};
        for (const [k, v] of Object.entries(source)) {
          if (typeof v === 'string' && /secret|webhook/i.test(k)) {
            shape[k] = { len: v.length, hasWhsec: v.startsWith('whsec_') };
          }
        }
        out.api[path] = { status: r.status, keys: Object.keys(source), webhookUrl: source.webhookUrl || null, shape };
      } catch (e) {
        out.api[path] = { error: String(e.message || e).slice(0, 120) };
      }
    }
    res.json(out);
  });

  // Temporary diagnostic: explains whether any signing transform matches the
  // configured secret. Accepts the last captured test or a replayed raw/sig.
  app.get('/monetise/pay/webhook/self-check', (req, res) => {
    const raw = String(req.query.raw || lastTest?.raw || '').slice(0, 5000);
    const signature = String(req.query.sig || lastTest?.signature || '').trim();
    if (!raw || !signature) return res.json({ empty: true });
    res.json(probeSignature(raw, signature, { bruteOrder: req.query.deep === '1' }));
  });
}
