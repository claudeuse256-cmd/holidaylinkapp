// PesaJet-powered papers access. Additive module mounted from server.js.
//
// Two amounts can be used at the same time:
//   1. pageAccessPrice - unlocks the whole papers/guides page for a user.
//   2. paperPrice - stored on each paper/guide document, unlocks that one item.
//
// No secrets are hardcoded. Set the PESAJET_* variables in Render (see render.yaml).

import crypto from 'node:crypto';
import { verifyPesajetWebhook, webhookDiagnostics } from './pesajetWebhook.js';

const DEFAULT_BASE = 'https://payments.pesajet.com/api/v1';
const DEFAULT_CHECKOUT = 'https://pay.pesajet.com';

export function mountPapers(app, { db, guard }) {
  const cfg = () => db().collection('settings').doc('papersPricing');
  const access = (uid) => db().collection('paperAccess').doc(uid);
  const purchases = () => db().collection('paperPurchases');

  const baseUrl = () => String(process.env.PESAJET_BASE_URL || DEFAULT_BASE).replace(/\/+$/, '');
  const checkoutUrl = () => String(process.env.PESAJET_PUBLIC_URL || process.env.PESAJET_CHECKOUT_URL || DEFAULT_CHECKOUT).replace(/\/+$/, '');
  const key = () => String(process.env.PESAJET_API_KEY || process.env.PESAJET_SECRET_KEY || '').trim();
  const merchant = () => String(process.env.PESAJET_MERCHANT_ID || process.env.PESAJET_ACCOUNT_ID || '').trim();

  function headers(json = true) {
    const h = { Accept: 'application/json', 'User-Agent': 'HolidayLink-Server' };
    if (json) h['Content-Type'] = 'application/json';
    if (key()) {
      // Token and secret-style keys are both accepted so Render config is flexible.
      h.Authorization = /^(bearer |basic )/i.test(key()) ? key() : `Bearer ${key()}`;
      h['X-API-Key'] = key();
    }
    if (merchant()) h['X-Merchant-ID'] = merchant();
    return h;
  }

  async function getPricing() {
    const s = await cfg().get();
    const d = s.data() || {};
    return { pageAccessPrice: Math.max(0, Number(d.pageAccessPrice || 0)), currency: String(d.currency || 'TZS') };
  }

  /** Try a few common PesaJet response shapes so the UI works while exact docs are confirmed. */
  function extractCheckout(data) {
    const candidates = [
      data?.checkout_url, data?.checkoutUrl, data?.payment_url, data?.paymentUrl,
      data?.url, data?.link, data?.data?.checkout_url, data?.data?.payment_url,
      data?.data?.url, data?.data?.link, data?.redirect_url, data?.redirectUrl,
      data?.response?.url, data?.response?.checkout_url
    ];
    const found = candidates.find((v) => typeof v === 'string' && /^https?:\/\//i.test(v));
    return found || `${checkoutUrl()}/pay/${encodeURIComponent(String(data?.id || data?.reference || data?.txn_id || data?.data?.id || ''))}`;
  }

  function extractReference(data) {
    return String(data?.reference || data?.id || data?.txn_id || data?.transaction_id || data?.data?.id || data?.data?.reference || '').trim();
  }

  // ---- admin pricing
  app.get('/admin/papers/pricing', guard, async (_req, res) => {
    try { res.json(await getPricing()); }
    catch (e) { res.status(500).json({ error: 'FAILED', message: e.message }); }
  });

  app.post('/admin/papers/pricing', guard, async (req, res) => {
    try {
      const price = Math.max(0, Number(req.body?.pageAccessPrice || 0));
      const currency = String(req.body?.currency || 'TZS').trim().toUpperCase().slice(0, 8);
      await cfg().set({ pageAccessPrice: price, currency, updatedAt: new Date().toISOString() }, { merge: true });
      res.json({ ok: true, ...(await getPricing()) });
    } catch (e) { res.status(500).json({ error: 'FAILED', message: e.message }); }
  });

  // ---- public paper list (safe fields only) for the website papers page
  app.get('/papers/public', async (_req, res) => {
    try {
      const s = await db().collection('papers').limit(300).get();
      const g = await db().collection('guides').limit(300).get();
      const pick = (d) => {
        const price = Math.max(0, Number(d.get('paperPrice') ?? d.get('price') ?? 0));
        const stamp = (v) => (v && typeof v.toDate === 'function') ? v.toDate().toISOString() : (v || '');
        return {
          id: d.id,
          title: String(d.get('title') || ''),
          subject: String(d.get('subject') || ''),
          class: String(d.get('class') || ''),
          category: String(d.get('category') || d.get('class') || ''),
          year: String(d.get('year') || ''),
          board: String(d.get('board') || ''),
          fileUrl: String(d.get('fileUrl') || d.get('url') || d.get('driveUrl') || ''),
          fileType: String(d.get('fileType') || ''),
          price,
          paperPrice: price,
          createdAt: stamp(d.get('createdAt') || d.get('timestamp')),
          timestamp: stamp(d.get('timestamp') || d.get('createdAt')),
        };
      };
      const newest = (list) => list.sort((a, b) => String(b.createdAt || b.timestamp || '').localeCompare(String(a.createdAt || a.timestamp || '')));
      res.json({ papers: newest(s.docs.map(pick)), guides: newest(g.docs.map(pick)), ...(await getPricing()) });
    } catch (e) { res.status(500).json({ error: 'FAILED' }); }
  });

  // ---- user's current access (used by app + website)
  app.get('/papers/access/:uid', async (req, res) => {
    try {
      const uid = String(req.params.uid || '').trim();
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID' });
      const s = await access(uid).get(), d = s.data() || {};
      const now = Date.now();
      const pageUntil = Number(d.pageAccessUntil || 0);
      res.json({
        pageAccess: pageUntil > now,
        pageAccessUntil: d.pageAccessUntil || 0,
        papers: (d.papers && typeof d.papers === 'object') ? d.papers : {},
        billingPhone: String(d.billingPhone || '')
      });
    } catch (e) { res.status(500).json({ error: 'FAILED' }); }
  });

  // ---- start payment
  app.post('/papers/payment/start', async (req, res) => {
    try {
      const uid = String(req.body?.uid || '').trim();
      const paperId = String(req.body?.paperId || '').trim();
      const phone = String(req.body?.phone || '').trim().replace(/[^\d+]/g, '');
      if (!uid || !/^[\w-]+$/.test(uid)) return res.status(400).json({ error: 'INVALID', message: 'uid is required.' });
      if (paperId && !/^[\w-]+$/.test(paperId)) return res.status(400).json({ error: 'INVALID' });

      let amount, label;
      if (paperId) {
        const p = await db().collection('papers').doc(paperId).get();
        if (!p.exists) return res.status(404).json({ error: 'PAPER_NOT_FOUND' });
        amount = Math.max(0, Number(p.get('paperPrice') || 0));
        label = String(p.get('title') || 'HolidayLink paper');
      } else {
        const pricing = await getPricing();
        amount = pricing.pageAccessPrice;
        label = 'HolidayLink papers page access';
      }
      if (!amount) return res.status(400).json({ error: 'FREE', message: 'This content is free.' });
      // PesaJet requires phoneNumber as a string and rejects unknown fields such as
      // external_reference, callback_url and return_url (see its 400 validation response).
      if (!phone) return res.status(400).json({ error: 'PHONE_REQUIRED', message: 'Enter the mobile money phone number.' });
      if (!/^\+?\d{9,15}$/.test(phone)) return res.status(400).json({ error: 'INVALID_PHONE', message: 'Enter a valid mobile money phone number.' });
      if (!key()) return res.status(503).json({ error: 'PAYMENTS_NOT_CONFIGURED', message: 'PesaJet is not configured on the server.' });

      const reference = `HL-${Date.now()}-${crypto.randomUUID().slice(0, 8)}`;
      const payload = {
        amount,
        currency: (await getPricing()).currency,
        reference,
        phoneNumber: phone,
        description: label,
        metadata: { uid, paperId: paperId || null, type: paperId ? 'paper' : 'page_access' }
      };
      if (merchant()) payload.merchant_id = merchant();

      const path = String(process.env.PESAJET_CREATE_PAYMENT_PATH || '/payments');
      const r = await fetch(`${baseUrl()}${path}`, { method: 'POST', headers: headers(), body: JSON.stringify(payload) });
      const text = await r.text();
      let data = {};
      try { data = JSON.parse(text); } catch { data = { raw: text }; }
      if (!r.ok) {
        console.error('[pesajet] create failed', r.status, text.slice(0, 300));
        const providerMsg = Array.isArray(data?.message) ? data.message.join('. ') : String(data?.message || '');
        return res.status(502).json({ error: 'PAYMENT_PROVIDER_ERROR', message: providerMsg || 'Could not start payment. Try again.' });
      }
      const finalRef = extractReference(data) || reference;
      await purchases().doc(finalRef).set({
        uid, paperId: paperId || null, type: paperId ? 'paper' : 'page_access',
        amount, currency: payload.currency, status: 'pending', phone,
        reference: finalRef, createdAt: new Date().toISOString(), provider: 'pesajet'
      });
      res.json({ checkoutUrl: extractCheckout(data), reference: finalRef, amount, currency: payload.currency, type: payload.metadata.type });
    } catch (e) {
      console.error('[papers/payment/start]', e.message);
      res.status(503).json({ error: 'PAYMENT_UNAVAILABLE', message: e.message });
    }
  });

  /** Grant access from a confirmed payment. Called by webhook and manual verify. */
  async function grant(data) {
    const reference = String(data.reference || data.external_reference || data.txn_id || '').trim();
    if (!reference) return false;
    const rec = await purchases().doc(reference).get();
    if (!rec.exists) return false;
    const d = rec.data() || {};
    if (d.status === 'paid') return true;
    await rec.ref.update({ status: 'paid', paidAt: new Date().toISOString(), raw: data.raw || null });
    const uid = String(d.uid || '');
    if (!uid) return true;
    const ref = access(uid);
    if (d.type === 'page_access') {
      const days = Math.max(1, Number(process.env.PAPERS_ACCESS_DAYS || 365));
      await ref.set({ pageAccessUntil: Date.now() + days * 864e5, billingPhone: d.phone || '' }, { merge: true });
    } else if (d.type === 'paper' && d.paperId) {
      const cur = (await ref.get()).data() || {};
      await ref.set({ papers: { ...(cur.papers || {}), [d.paperId]: true }, billingPhone: d.phone || '' }, { merge: true });
    }
    return true;
  }

  app.post('/papers/payment/webhook', async (req, res) => {
    try {
      const verified = verifyPesajetWebhook(req);
      if (!verified.ok) {
        const diag = webhookDiagnostics(req);
        console.error('[papers/webhook] invalid signature', diag);
        return res.status(401).json({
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
        });
      }
      const raw = JSON.stringify(req.body || {});
      const b = req.body || {};
      const status = String(b.status || b.payment_status || b.state || '').toLowerCase();
      const paid = ['success', 'successful', 'paid', 'completed', 'complete'].includes(status);
      if (paid) await grant({ ...b, raw });
      else await purchases().doc(String(b.reference || b.external_reference || b.txn_id || '')).set({ status }, { merge: true }).catch(() => {});
      res.json({ ok: true });
    } catch (e) { console.error('[papers/webhook]', e.message); res.status(500).json({ error: 'FAILED' }); }
  });

  app.post('/papers/payment/verify', async (req, res) => {
    try {
      const reference = String(req.body?.reference || '').trim();
      if (!reference) return res.status(400).json({ error: 'INVALID' });
      const rec = await purchases().doc(reference).get();
      if (!rec.exists) return res.status(404).json({ error: 'NOT_FOUND' });
      if (rec.get('status') === 'paid') return res.json({ paid: true });
      if (!key()) return res.json({ paid: false });
      const path = process.env.PESAJET_VERIFY_PAYMENT_PATH
        ? String(process.env.PESAJET_VERIFY_PAYMENT_PATH)
        : `${String(process.env.PESAJET_VERIFY_PAYMENT_PATH_PREFIX || '/payments/')}${encodeURIComponent(reference)}`;
      const r = await fetch(`${baseUrl()}${path}`, { headers: headers(false) });
      const text = await r.text();
      let data = {};
      try { data = JSON.parse(text); } catch { data = { raw: text }; }
      const status = String(data.status || data.payment_status || data.state || data?.data?.status || '').toLowerCase();
      const paid = ['success', 'successful', 'paid', 'completed', 'complete'].includes(status);
      if (paid) await grant({ ...data, reference });
      res.json({ paid, status });
    } catch (e) { console.error('[papers/verify]', e.message); res.status(503).json({ error: 'FAILED' }); }
  });
}
