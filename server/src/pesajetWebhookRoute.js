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

  // Temporary diagnostic: explains whether any signing transform matches the
  // configured secret. Accepts the last captured test or a replayed raw/sig.
  app.get('/monetise/pay/webhook/self-check', (req, res) => {
    const raw = String(req.query.raw || lastTest?.raw || '').slice(0, 5000);
    const signature = String(req.query.sig || lastTest?.signature || '').trim();
    if (!raw || !signature) return res.json({ empty: true });
    res.json(probeSignature(raw, signature, { bruteOrder: req.query.deep === '1' }));
  });
}
