// Zero-Firestore-read session check for the admin dashboard watchdog. An open dashboard
// pings this every 20 s; a 401 means another sign-in replaced this session or it idled out,
// and the page closes back to the sign-in screen.
const { sessionFromEvent, json } = require('./_lib/admin-core.cjs');

exports.handler = async (event) => {
  if (event.httpMethod !== 'GET' && event.httpMethod !== 'POST') return json(405, { error: 'Method not allowed' });
  const session = sessionFromEvent(event);
  if (!session) return json(401, { error: 'Session ended. Please sign in again.' });
  return json(200, { ok: true, role: session.role });
};
