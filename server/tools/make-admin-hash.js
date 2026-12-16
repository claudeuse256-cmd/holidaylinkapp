// Usage: node tools/make-admin-hash.js "your password"  -> paste output into OWNER_ADMIN_PASSWORD_HASH on Render
import crypto from 'node:crypto';
const pw = process.argv[2];
if (!pw || pw.length < 10) { console.error('Give a password of at least 10 characters.'); process.exit(1); }
const salt = crypto.randomBytes(16).toString('hex');
console.log(`${salt}:${crypto.scryptSync(pw, salt, 64).toString('hex')}`);
