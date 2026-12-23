// Developer portal accounts: phone + password. Created automatically when an application is approved.
import crypto from 'node:crypto';
const secret = () => process.env.ADMIN_SESSION_SECRET || '';
const mac = (b) => crypto.createHmac('sha256', secret()).update('dev.' + b).digest('base64url');
export const hashPw = (pw) => { const salt = crypto.randomBytes(16).toString('hex'); return `${salt}:${crypto.scryptSync(pw, salt, 64).toString('hex')}`; };
export const checkPw = (pw, stored) => { const [salt, h] = String(stored || '').split(':'); if (!salt || !h) return false; const g = crypto.scryptSync(String(pw), salt, 64), w = Buffer.from(h, 'hex'); return g.length === w.length && crypto.timingSafeEqual(g, w); };
export const signDev = (uid) => { const b = Buffer.from(JSON.stringify({ uid, exp: Date.now() + 8 * 3600e3 })).toString('base64url'); return `${b}.${mac(b)}`; };
export const verifyDev = (t) => { if (!secret() || !t || !t.includes('.')) return null; const [b, s] = t.split('.'); const e = mac(b);
  if (s.length !== e.length || !crypto.timingSafeEqual(Buffer.from(s), Buffer.from(e))) return null;
  try { const p = JSON.parse(Buffer.from(b, 'base64url').toString()); return p.exp > Date.now() ? p : null; } catch { return null; } };
/** Returns a temporary password for a new account, or null when the developer already has one. */
export async function ensureDevAccount(db, F, uid) {
  if (uid) await db().collection('users').doc(uid).set({ premium: true, premiumDeveloper: true }, { merge: true }).catch(() => {});
  const ref = db().collection('devAccounts').doc(uid); if ((await ref.get()).exists) return null;
  const raw = crypto.randomBytes(5).toString('hex').toUpperCase(), temp = raw.slice(0, 5) + '-' + raw.slice(5);
  await ref.set({ passHash: hashPw(temp), mustChange: true, createdAt: F.Timestamp.now() }); return temp;
}
export const credsText = (temp) => temp ? `Sign in at holidaylink.org/developer/login.html with your phone number and this temporary password: ${temp}\nYou will be asked to change it.` : 'Sign in at holidaylink.org/developer/login.html with your phone number and your existing developer password.';
