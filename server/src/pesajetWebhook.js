import crypto from 'crypto';

// PesaJet signs webhook payloads with HMAC-SHA256 over the raw body, or over the
// parsed body with the `signature` key removed (what their official SDK does).
function signatureCandidates(req, body) {
  const values = [];
  for (const h of ['x-webhook-signature', 'x-pesajet-signature', 'x-signature']) {
    const v = req.headers[h];
    if (Array.isArray(v)) values.push(...v);
    else if (v) values.push(String(v));
  }
  if (body && typeof body.signature === 'string') values.push(body.signature);
  const out = [];
  for (const raw of values) {
    for (const part of String(raw).split(',')) {
      const trimmed = part.trim();
      if (!trimmed) continue;
      out.push(trimmed);
      const eq = trimmed.indexOf('=');
      if (eq > 0) out.push(trimmed.slice(eq + 1).trim());
    }
  }
  return [...new Set(out.filter(Boolean))];
}

function readSecret(name) {
  return String(process.env[name] || '');
}

function secretVariants() {
  const out = [];
  const add = (label, value) => {
    const v = String(value || '').trim();
    if (v && !out.some((x) => x.value === v)) out.push({ label, value: v });
  };
  const raw = readSecret('PESAJET_WEBHOOK_SECRET');
  const trimmed = raw.trim();
  if (trimmed) {
    add('as-set', trimmed);
    if (raw !== trimmed) add('trimmed', trimmed);
    const unquoted = trimmed.replace(/^['"]+|['"]+$/g, '').trim();
    if (unquoted && unquoted !== trimmed) add('unquoted', unquoted);
    const invisible = trimmed.replace(/[\s\u00a0\u200b-\u200f\u2028\u2029\ufeff]+/g, '');
    if (invisible && invisible !== trimmed) add('stripped-invisible', invisible);
    for (const base of [trimmed, unquoted, invisible].filter((v, i, a) => v && a.indexOf(v) === i)) {
      if (/^whsec_/i.test(base)) add('without-whsec-prefix', base.replace(/^whsec_/i, ''));
      else add('with-whsec-prefix', `whsec_${base}`);
    }
  }
  for (const name of ['PESAJET_API_KEY', 'PESAJET_SECRET_KEY', 'PESAJET_API_SECRET', 'PESAJET_SECRET']) {
    const v = readSecret(name).trim();
    if (v) add('provider-secret-fallback', v);
  }
  return out;
}

function hexEqual(a, b) {
  const x = Buffer.from(String(a).toLowerCase());
  const y = Buffer.from(String(b).toLowerCase());
  return x.length === y.length && crypto.timingSafeEqual(x, y);
}

function candidateEquals(expectedHex, expectedB64, got) {
  const g = String(got || '').trim();
  if (!g) return false;
  if (hexEqual(expectedHex, g)) return true;
  if (hexEqual(expectedHex, g.replace(/^sha256=/i, ''))) return true;
  const a = Buffer.from(expectedB64);
  const b = Buffer.from(g);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

/** Returns { ok, noSecret?, matched? }. Never throws. */
export function verifyPesajetWebhook(req, bodyOverride) {
  const body = bodyOverride !== undefined ? bodyOverride : req.body;
  const b = body && typeof body === 'object' && !Array.isArray(body) ? body : {};
  const variants = secretVariants();
  if (!variants.length) return { ok: true, noSecret: true };
  const candidates = signatureCandidates(req, b);
  if (!candidates.length) return { ok: false };
  const raw = typeof req.rawBody === 'string' ? req.rawBody : '';
  const { signature: _sig, ...clean } = b;
  const payloads = [];
  const push = (p) => { if (typeof p === 'string' && p && !payloads.includes(p)) payloads.push(p); };
  push(raw);
  push(raw.trim());
  if (raw) {
    push(raw.replace(/,\s*"signature"\s*:\s*(?:"(?:[^"\\]|\\.)*"|null|true|false|-?\d+(?:\.\d+)?)/g, '')
      .replace(/"signature"\s*:\s*(?:"(?:[^"\\]|\\.)*"|null|true|false|-?\d+(?:\.\d+)?)\s*,\s*/g, ''));
  }
  push(JSON.stringify(clean));
  push(JSON.stringify(clean, null, 2));
  push(JSON.stringify({ ...clean, signature: '' }));
  push(`${JSON.stringify(clean)}\n`);
  for (const variant of variants) {
    for (const payload of payloads) {
      const expectedHex = crypto.createHmac('sha256', variant.value).update(payload).digest('hex');
      const expectedB64 = crypto.createHmac('sha256', variant.value).update(payload).digest('base64');
      for (const got of candidates) {
        if (candidateEquals(expectedHex, expectedB64, got)) {
          return { ok: true, matched: variant.label };
        }
      }
    }
  }
  return { ok: false };
}

/** Safe, secret-free details for diagnosing a rejected delivery. */
export function webhookDiagnostics(req) {  const rawSecret = readSecret('PESAJET_WEBHOOK_SECRET');
  const trimmed = rawSecret.trim();
  const b = req.body && typeof req.body === 'object' ? req.body : {};
  const candidates = signatureCandidates(req, b);
  const first = candidates[0] || '';
  const raw = typeof req.rawBody === 'string' ? req.rawBody : '';
  const sigFormat = !first ? 'none'
    : /^[a-f0-9]{64}$/i.test(first) ? 'hex64'
      : /^sha256=[a-f0-9]{64}$/i.test(first) ? 'sha256-hex64'
        : /^[A-Za-z0-9+/]{43}=?$/.test(first) ? 'base64'
          : 'other';
  return {
    sigHeaderPresent: candidates.length > 0,
    sigHeaders: Object.keys(req.headers || {}).filter((h) => /signature|webhook/i.test(h)),
    sigFormat,
    sigLengths: [...new Set(candidates.map((c) => c.length))].slice(0, 4),
    rawLen: raw.length,
    rawHasSignatureField: /"signature"\s*:/.test(raw),
    bodyKeys: Object.keys(b).slice(0, 12),
    bodyHasSignature: typeof b.signature === 'string',
    secretSet: !!trimmed,
    secretLen: trimmed.length,
    secretKind: /^whsec_/i.test(trimmed) ? 'whsec' : (trimmed ? 'other' : 'none'),
    secretQuoted: /^['"]|['"]$/.test(trimmed),
    secretHadWhitespace: rawSecret !== trimmed,
    variantsTried: secretVariants().map((v) => v.label),
  };
}

function parseBody(raw) {
  try {
    const v = JSON.parse(raw);
    return v && typeof v === 'object' && !Array.isArray(v) ? v : {};
  } catch {
    return {};
  }
}

function payloadVariants(raw, clean) {
  const out = [];
  const add = (label, value) => {
    if (typeof value === 'string' && value && !out.some((x) => x.value === value)) out.push({ label, value });
  };
  add('raw', raw);
  add('raw-trimmed', raw.trim());
  add('raw-without-signature', raw
    .replace(/,\s*"signature"\s*:\s*(?:"(?:[^"\\]|\\.)*"|null|true|false|-?\d+(?:\.\d+)?)/g, '')
    .replace(/"signature"\s*:\s*(?:"(?:[^"\\]|\\.)*"|null|true|false|-?\d+(?:\.\d+)?)\s*,\s*/g, ''));
  add('clean-compact', JSON.stringify(clean));
  add('clean-pretty', JSON.stringify(clean, null, 2));
  add('clean-empty-signature', JSON.stringify({ ...clean, signature: '' }));
  add('clean-newline', `${JSON.stringify(clean)}\n`);
  return out;
}

/** Reports which payload/secret transform (if any) matches, using only the configured secret. */
export function probeSignature(raw, signature, { bruteOrder = false } = {}) {
  const cleanBody = parseBody(raw);
  const { signature: _sig, ...clean } = cleanBody;
  const variants = secretVariants();
  const payloads = payloadVariants(raw, clean);
  const matches = [];
  for (const variant of variants) {
    for (const payload of payloads) {
      const hex = crypto.createHmac('sha256', variant.value).update(payload.value).digest('hex');
      const b64 = crypto.createHmac('sha256', variant.value).update(payload.value).digest('base64');
      if (candidateEquals(hex, b64, signature)) matches.push({ secret: variant.label, payload: payload.label });
    }
  }
  let order = null;
  if (bruteOrder && !matches.length) {
    const keys = Object.keys(clean);
    const secret = variants[0]?.value;
    if (secret && keys.length && keys.length <= 10) {
      let tried = 0;
      const found = [];
      const walk = (rest, prefix) => {
        if (!rest.length || found.length) {
          tried++;
          const candidate = JSON.stringify(Object.fromEntries(prefix));
          const hex = crypto.createHmac('sha256', secret).update(candidate).digest('hex');
          if (hexEqual(hex, signature)) found.push(prefix.map(([k]) => k).join(','));
          return;
        }
        for (let i = 0; i < rest.length; i++) {
          if (found.length) break;
          walk(rest.slice(0, i).concat(rest.slice(i + 1)), prefix.concat([rest[i]]));
        }
      };
      walk(keys.map((k) => [k, clean[k]]), []);
      order = { secret: variants[0].label, keys: keys.length, tried, matched: found };
    }
  }
  return {
    payloadVariants: payloads.map((p) => p.label),
    secretsTried: variants.map((v) => v.label),
    matches,
    order,
  };
}
