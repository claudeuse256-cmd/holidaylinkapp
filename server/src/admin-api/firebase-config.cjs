// server/functions/firebase-config.js
//
// Serves the Firebase Web SDK config (apiKey, authDomain, projectId, etc.)
// from the server environment variables instead of it being hardcoded in every
// HTML/JS file. Every page fetches this once (via firebase-config-loader.js)
// and initializes Firebase with the result.
//
// IMPORTANT — read this before assuming this "hides" your Firebase project:
// Firebase Web SDK config is NOT a secret. It is designed by Google to be
// public — it ends up visible in this endpoint's response, in Network tab,
// in "View Source" of the compiled bundle, everywhere. The actual security
// boundary for your data is firestore.rules (and Storage rules), not this
// value being hidden. Moving it here is about having ONE place to update it
// instead of 25, not about making the app more secure. See:
// https://firebase.google.com/docs/projects/api-keys
//
// Set these six values in the server → Site configuration → Environment
// variables (see readme-admin-setup.md, section 3):
//   FIREBASE_API_KEY
//   FIREBASE_AUTH_DOMAIN
//   FIREBASE_PROJECT_ID
//   FIREBASE_STORAGE_BUCKET
//   FIREBASE_MESSAGING_SENDER_ID
//   FIREBASE_APP_ID

exports.handler = async () => {
  const config = {
    apiKey: process.env.FIREBASE_API_KEY,
    authDomain: process.env.FIREBASE_AUTH_DOMAIN,
    projectId: process.env.FIREBASE_PROJECT_ID,
    storageBucket: process.env.FIREBASE_STORAGE_BUCKET,
    messagingSenderId: process.env.FIREBASE_MESSAGING_SENDER_ID,
    appId: process.env.FIREBASE_APP_ID,
  };

  const missing = Object.entries(config)
    .filter(([, v]) => !v)
    .map(([k]) => k);

  if (missing.length) {
    return {
      statusCode: 500,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        error: 'Missing Firebase env vars on the server: ' + missing.join(', ') +
          '. See readme-admin-setup.md, section 3.',
      }),
    };
  }

  return {
    statusCode: 200,
    headers: {
      'Content-Type': 'application/json',
      // Config rarely changes; let the browser cache it for a while, but not
      // forever, so a key rotation doesn't need every user to hard-refresh.
      'Cache-Control': 'public, max-age=3600',
    },
    body: JSON.stringify(config),
  };
};
