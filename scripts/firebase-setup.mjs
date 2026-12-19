// StayLinked Firebase setup — REST parts (run AFTER `firebase login` and project/app creation).
// Usage: node scripts/firebase-setup.mjs <projectId> <webClientId>
// Uses the local firebase-tools OAuth session (your own credentials, never printed).
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';

const [projectId, webClientId] = process.argv.slice(2);
if (!projectId) { console.error('usage: node firebase-setup.mjs <projectId> [webClientId]'); process.exit(1); }

const candidates = [
  process.env.XDG_CONFIG_HOME && path.join(process.env.XDG_CONFIG_HOME, 'configstore', 'firebase-tools.json'),
  path.join(os.homedir(), '.config', 'configstore', 'firebase-tools.json'),
  path.join(process.env.APPDATA || path.join(os.homedir(), '.config'), 'configstore', 'firebase-tools.json')
].filter(Boolean);
const cfgPath = candidates.find(p => fs.existsSync(p));
if (!cfgPath) { console.error('firebase-tools config not found'); process.exit(1); }
const cfg = JSON.parse(fs.readFileSync(cfgPath, 'utf8'));
if (!cfg.tokens?.refresh_token) { console.error('NOT LOGGED IN — run: firebase login'); process.exit(1); }

// firebase-tools public OAuth client (embedded in the open-source CLI)
const CLIENT_ID = '563584335869-fgrhgmd47bqnekij5i8b5pr03ho849e6.apps.googleusercontent.com';
const CLIENT_SECRET = 'j9iVZfS8kkCEFUPaAeJV0sAi';

async function accessToken() {
  const r = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      client_id: CLIENT_ID, client_secret: CLIENT_SECRET,
      refresh_token: cfg.tokens.refresh_token, grant_type: 'refresh_token'
    })
  });
  const j = await r.json();
  if (!j.access_token) throw new Error('token refresh failed: ' + JSON.stringify(j));
  return j.access_token;
}

const token = await accessToken();
const H = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };

async function call(method, url, body, label) {
  const r = await fetch(url, { method, headers: H, body: body ? JSON.stringify(body) : undefined });
  const text = await r.text();
  let j; try { j = JSON.parse(text); } catch { j = text; }
  if (r.status === 409) { console.log(`[OK] ${label} (already exists)`); return j; }
  if (!r.ok) { console.log(`[FAIL] ${label}: ${r.status} ${typeof j === 'string' ? j.slice(0, 300) : JSON.stringify(j).slice(0, 300)}`); return null; }
  console.log(`[OK] ${label}`);
  return j;
}

// 1. Enable Email/Password auth
await call('PATCH',
  `https://identitytoolkit.googleapis.com/admin/v2/projects/${projectId}/config?updateMask=signIn.email.enabled,signIn.email.passwordRequired`,
  { signIn: { email: { enabled: true, passwordRequired: true } } },
  'Enable Email/Password sign-in');

// 2. Enable Google sign-in (supported IdP)
if (webClientId) {
  await call('POST',
    `https://identitytoolkit.googleapis.com/admin/v2/projects/${projectId}/defaultSupportedIdpConfigs?idpId=google.com`,
    { clientId: webClientId, name: `projects/${projectId}/defaultSupportedIdpConfigs/google.com` },
    'Enable Google sign-in');
} else {
  console.log('[SKIP] Google sign-in: no webClientId passed');
}

// 3. Default Storage bucket (name from google-services.json; new projects use .firebasestorage.app)
const gs = JSON.parse(fs.readFileSync(new URL('../app/google-services.json', import.meta.url), 'utf8'));
const bucketName = gs.project_info.storage_bucket || `${projectId}.appspot.com`;
const bucketExists = await fetch(`https://storage.googleapis.com/storage/v1/b/${bucketName}`, { headers: H });
if (bucketExists.ok) {
  console.log(`[OK] Bucket ${bucketName} already exists`);
} else {
  await call('POST', `https://storage.googleapis.com/storage/v1/b?project=${projectId}`,
    { name: bucketName, location: 'ASIA-SOUTH1', storageClass: 'STANDARD' },
    `Create default bucket ${bucketName}`);
}

// 4. Bucket lifecycle: delete objects older than 3 days
await call('PATCH', `https://storage.googleapis.com/storage/v1/b/${bucketName}`,
  { lifecycle: { rule: [{ action: { type: 'Delete' }, condition: { age: 3 } }] } },
  'Lifecycle rule: auto-delete after 3 days');

// 5. Service account key for the admin dashboard
const saEmail = `${projectId}@appspot.com`;
const key = await call('POST',
  `https://iam.googleapis.com/v1/projects/${projectId}/serviceAccounts/${saEmail}/keys`,
  { privateKeyType: 'TYPE_GOOGLE_CREDENTIALS_FILE', keyAlgorithm: 'KEY_ALG_RSA_2048' },
  'Create admin service-account key');
if (key?.privateKeyData) {
  const out = path.join(process.cwd(), 'admin-service-account.json');
  fs.writeFileSync(out, Buffer.from(key.privateKeyData, 'base64').toString('utf8'));
  console.log(`[OK] Service account key saved to ${out} (keep private, gitignored)`);
}

// 6. Authorized domains (localhost + Vercel wildcard added later)
await call('PATCH',
  `https://identitytoolkit.googleapis.com/admin/v2/projects/${projectId}/config?updateMask=authorizedDomains`,
  { authorizedDomains: ['localhost', '127.0.0.1', `${projectId}.firebaseapp.com`, `${projectId}.web.app`] },
  'Authorized domains');

console.log('DONE');