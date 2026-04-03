#!/usr/bin/env node
/**
 * Cognito Simulator – Local OAuth2 / JWT issuer for development.
 *
 * Implements the full Authorization Code + PKCE flow so the frontend uses the
 * same Cognito OAuth path in local dev as in production.  No dev-only branches
 * are needed in application code.
 *
 * Endpoints
 * ─────────
 *   GET  /.well-known/openid-configuration  OpenID discovery
 *   GET  /.well-known/jwks.json             Public keys for JWT verification
 *   GET  /oauth2/authorize                  Login page (HTML)
 *   POST /oauth2/authorize                  Process login form → redirect with code
 *   POST /oauth2/token                      Exchange code for tokens (authorization_code)
 *                                           or issue service token (client_credentials)
 *   GET  /logout                            Clear session → redirect to logout_uri
 *   GET  /token                             Dev shortcut – issue token directly (kept for scripts)
 *   GET  /health                            Health check
 *   GET|POST /verify                        Debug – verify a token using this simulator's keys
 *
 * User validation
 * ───────────────
 * On login the simulator calls moto-server (Cognito mock) to check that the
 * email exists and is enabled, and to fetch the user's role groups.
 * Password checking is intentionally skipped for local dev – the same pattern
 * as the production Hosted UI would use for admin-created temporary passwords.
 *
 * Set COGNITO_ENDPOINT (e.g. http://moto-server:5000) to enable user lookup.
 * If unset, login is accepted for any email (useful for quick UI iteration).
 */

import express from 'express';
import fs from 'fs/promises';
import path from 'path';
import { fileURLToPath } from 'url';
import { generateKeyPairSync, createHash, randomBytes } from 'crypto';
import * as jose from 'jose';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
await loadDotEnv(path.join(__dirname, '.env'));

const PORT = parseInt(process.env.PORT || '9999', 10);
const HOST = process.env.HOST || '0.0.0.0';
const BASE_URL = process.env.BASE_URL || process.env.ISSUER || `http://localhost:${PORT}`;
const DEFAULT_AUDIENCE = process.env.AUDIENCE || 'client-service';
const TOKEN_TTL_SEC = parseInt(process.env.TOKEN_TTL_SEC || '3600', 10);
const DEFAULT_CLIENT_ID = process.env.CLIENT_CREDENTIALS_CLIENT_ID || 'metrics-checker-local';
// Keep backward compatibility:
// - preferred: CLIENT_CREDENTIALS_CLIENT_SECRET (matches README/.env.example)
// - legacy: CLIENT_CREDENTIALS_SECRET
const DEFAULT_CLIENT_SECRET = process.env.CLIENT_CREDENTIALS_CLIENT_SECRET
  || process.env.CLIENT_CREDENTIALS_SECRET
  || 'metrics-checker-local-secret';
const DEFAULT_SERVICE_SCOPE = process.env.CLIENT_CREDENTIALS_SCOPE || 'monitoring.inbox.read';

/** moto-server base URL – set in docker-compose. Empty = skip user validation. */
const COGNITO_ENDPOINT = process.env.COGNITO_ENDPOINT || '';

// Load RS256 key pair from local PEM files when available; otherwise generate fresh keys.
const { privatePem, publicPem, source: keySource } = await loadOrCreateKeyPair(__dirname);
const privateKey = await jose.importPKCS8(privatePem, 'RS256');
const publicKey  = await jose.importSPKI(publicPem, 'RS256');

// ── In-memory store for pending authorization codes ───────────────────────────
// code → { sub, email, groups, redirectUri, codeChallenge, codeChallengeMethod, clientId, expires }
const pendingCodes = new Map();
const CODE_TTL_MS = 10 * 60 * 1000; // 10 minutes

// Clean up expired codes every minute
setInterval(() => {
  const now = Date.now();
  for (const [code, data] of pendingCodes) {
    if (now > data.expires) pendingCodes.delete(code);
  }
}, 60_000);

// Cached user pool ID discovered from moto
let _cachedPoolId = null;

// ── Express setup ─────────────────────────────────────────────────────────────
const app = express();
app.disable('x-powered-by');
app.use(express.json());
app.use(express.urlencoded({ extended: false }));

// CORS – allow the Vite dev server to call /oauth2/token directly from the browser
app.use((req, res, next) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');
  if (req.method === 'OPTIONS') return res.sendStatus(204);
  next();
});

// ── OpenID discovery ──────────────────────────────────────────────────────────
app.get('/.well-known/openid-configuration', (_req, res) => {
  res.json({
    issuer: BASE_URL,
    authorization_endpoint: `${BASE_URL}/oauth2/authorize`,
    token_endpoint: `${BASE_URL}/oauth2/token`,
    end_session_endpoint: `${BASE_URL}/logout`,
    jwks_uri: `${BASE_URL}/.well-known/jwks.json`,
    response_types_supported: ['code'],
    grant_types_supported: ['authorization_code', 'client_credentials'],
    code_challenge_methods_supported: ['S256', 'plain'],
    token_endpoint_auth_methods_supported: ['client_secret_basic', 'client_secret_post', 'none'],
  });
});

// ── JWKS ──────────────────────────────────────────────────────────────────────
app.get('/.well-known/jwks.json', async (_req, res) => {
  const jwk = await jose.exportJWK(publicKey);
  jwk.kid = 'simulator-1';
  jwk.alg = 'RS256';
  jwk.use = 'sig';
  res.json({ keys: [jwk] });
});

// ── Login page (GET /oauth2/authorize) ────────────────────────────────────────
app.get('/oauth2/authorize', (req, res) => {
  const {
    response_type,
    redirect_uri,
    state,
    code_challenge,
    code_challenge_method,
    client_id,
  } = req.query;

  if (response_type !== 'code') {
    return res.status(400).send('Only response_type=code is supported');
  }
  if (!redirect_uri || !state) {
    return res.status(400).send('Missing redirect_uri or state');
  }

  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.send(renderLoginPage({
    state: firstQuery(state),
    redirectUri: firstQuery(redirect_uri),
    codeChallenge: firstQuery(code_challenge) || '',
    codeChallengeMethod: firstQuery(code_challenge_method) || 'S256',
    clientId: firstQuery(client_id) || '',
    error: null,
  }));
});

// ── Login form submit (POST /oauth2/authorize) ────────────────────────────────
app.post('/oauth2/authorize', async (req, res) => {
  const { email, state, redirect_uri, code_challenge, code_challenge_method, client_id } = req.body;

  const renderError = (msg) => {
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.status(400).send(renderLoginPage({
      state, redirectUri: redirect_uri,
      codeChallenge: code_challenge, codeChallengeMethod: code_challenge_method,
      clientId: client_id, error: msg,
    }));
  };

  if (!email) return renderError('Email is required');
  if (!state || !redirect_uri) return renderError('Invalid request: missing OAuth parameters');

  // Validate user against moto-server (or skip if no moto endpoint configured)
  const user = await getUserFromMoto(email.trim().toLowerCase());
  if (user === null && COGNITO_ENDPOINT) {
    // moto is configured but user was not found / is disabled
    return renderError('Invalid credentials');
  }

  // Generate authorization code
  const code = randomBytes(32).toString('hex');
  pendingCodes.set(code, {
    sub: user?.sub || email,
    email: user?.email || email,
    groups: user?.groups || [],
    redirectUri: redirect_uri,
    codeChallenge: code_challenge || '',
    codeChallengeMethod: code_challenge_method || 'S256',
    clientId: client_id || '',
    expires: Date.now() + CODE_TTL_MS,
  });

  const callbackUrl = new URL(redirect_uri);
  callbackUrl.searchParams.set('code', code);
  callbackUrl.searchParams.set('state', state);
  res.redirect(callbackUrl.toString());
});

// ── Token endpoint (POST /oauth2/token) ───────────────────────────────────────
app.post('/oauth2/token', async (req, res) => {
  const grantType = firstForm(req.body.grant_type);

  // ── Authorization Code + PKCE ─────────────────────────────────────────────
  if (grantType === 'authorization_code') {
    const code         = firstForm(req.body.code);
    const codeVerifier = firstForm(req.body.code_verifier);
    const redirectUri  = firstForm(req.body.redirect_uri);
    const clientId     = firstForm(req.body.client_id);

    if (!code) {
      return res.status(400).json({ error: 'invalid_request', error_description: 'Missing code' });
    }

    const pending = pendingCodes.get(code);
    if (!pending || Date.now() > pending.expires) {
      return res.status(400).json({ error: 'invalid_grant', error_description: 'Authorization code expired or invalid' });
    }

    // Verify PKCE code_challenge
    if (pending.codeChallenge) {
      if (!codeVerifier) {
        return res.status(400).json({ error: 'invalid_request', error_description: 'Missing code_verifier' });
      }
      const ok = verifyPkce(codeVerifier, pending.codeChallenge, pending.codeChallengeMethod);
      if (!ok) {
        return res.status(400).json({ error: 'invalid_grant', error_description: 'PKCE verification failed' });
      }
    }

    // One-time use
    pendingCodes.delete(code);

    const issuer = resolveIssuer();
    const [accessToken, idToken] = await Promise.all([
      issueAccessToken({
        subject:  pending.sub,
        issuer,
        audience: DEFAULT_AUDIENCE,
        groups:   pending.groups,
        scope:    '',
        clientId: '',
      }),
      issueIdToken({
        subject:  pending.sub,
        issuer,
        audience: clientId || pending.clientId || DEFAULT_AUDIENCE,
        email:    pending.email,
        groups:   pending.groups,
      }),
    ]);

    return res.json({
      access_token:  accessToken,
      id_token:      idToken,
      token_type:    'Bearer',
      expires_in:    TOKEN_TTL_SEC,
    });
  }

  // ── Client Credentials (machine-to-machine) ───────────────────────────────
  if (grantType === 'client_credentials') {
    const auth = parseClientCredentials(req);
    const clientId     = auth.clientId     || firstForm(req.body.client_id);
    const clientSecret = auth.clientSecret || firstForm(req.body.client_secret);
    if (!isValidClient(clientId, clientSecret)) {
      return res.status(401).json({ error: 'invalid_client', error_description: 'Client authentication failed' });
    }

    const scope    = firstForm(req.body.scope) || DEFAULT_SERVICE_SCOPE;
    const audience = firstForm(req.body.aud) || firstForm(req.body.audience) || DEFAULT_AUDIENCE;
    const issuer   = resolveIssuer();
    const token    = await issueAccessToken({
      subject:  `service:${clientId}`,
      issuer, audience, groups: [], scope, clientId,
    });
    return res.json({ access_token: token, token_type: 'Bearer', expires_in: TOKEN_TTL_SEC, scope });
  }

  return res.status(400).json({
    error: 'unsupported_grant_type',
    error_description: `grant_type="${grantType}" is not supported. Use authorization_code or client_credentials.`,
  });
});

// ── Logout ─────────────────────────────────────────────────────────────────────
app.get('/logout', (req, res) => {
  const target = firstQuery(req.query.logout_uri) || firstQuery(req.query.post_logout_redirect_uri) || BASE_URL;
  res.redirect(target);
});

// ── Dev shortcut: issue token directly (kept for scripts / Postman) ───────────
app.get('/token', async (req, res) => {
  const requestedUser = firstQuery(req.query.user) || firstQuery(req.query.userId) || 'dev-user';
  const sub      = String(requestedUser).trim() || 'dev-user';
  const groupsRaw = req.query.groups || 'AGENT';
  const aud      = req.query.aud || req.query.audience || DEFAULT_AUDIENCE;
  const issuerParam = firstQuery(req.query.issuer);
  const issuer   = (typeof issuerParam === 'string' && issuerParam.trim()) ? issuerParam.trim() : resolveIssuer();

  const groups = Array.isArray(groupsRaw)
    ? groupsRaw
    : String(groupsRaw).split(',').map((g) => g.trim()).filter(Boolean);

  const token = await issueAccessToken({ subject: sub, issuer, audience: aud, groups, scope: '', clientId: '' });
  res.json({ access_token: token, token_type: 'Bearer', expires_in: TOKEN_TTL_SEC, subject: sub, groups, audience: aud, issuer });
});

// ── Health ─────────────────────────────────────────────────────────────────────
app.get('/health', (_req, res) => {
  res.json({ status: 'ok', issuer: BASE_URL, moto: COGNITO_ENDPOINT || 'not configured' });
});

// ── Verify (debug) ─────────────────────────────────────────────────────────────
async function verifyToken(token) {
  const { payload, protectedHeader } = await jose.jwtVerify(token, publicKey);
  return { ok: true, kid: protectedHeader.kid, iss: payload.iss, sub: payload.sub, aud: payload.aud };
}

app.get('/verify', async (req, res) => {
  const token = req.query.token;
  if (!token) return res.status(400).json({ ok: false, error: 'Add ?token=YOUR_JWT to the URL' });
  try {
    res.json({ ...await verifyToken(token), message: "Token valid (verified with THIS simulator's keys)" });
  } catch (err) {
    res.status(401).json({ ok: false, error: err.message });
  }
});

app.post('/verify', async (req, res) => {
  const token = req.body?.access_token || req.body?.token;
  if (!token) return res.status(400).json({ ok: false, error: 'Missing access_token in JSON body' });
  try {
    res.json({ ...await verifyToken(token), message: "Token valid (verified with THIS simulator's keys)" });
  } catch (err) {
    res.status(401).json({ ok: false, error: err.message });
  }
});

// ── Start ─────────────────────────────────────────────────────────────────────
app.listen(PORT, HOST, () => {
  console.log(`Cognito Simulator running at ${BASE_URL}`);
  console.log(`  Issuer:  ${resolveIssuer()}`);
  console.log(`  Keys:    private.pem, public.pem (${keySource})`);
  console.log(`  Login:   ${BASE_URL}/oauth2/authorize`);
  console.log(`  Tokens:  ${BASE_URL}/oauth2/token`);
  console.log(`  JWKS:    ${BASE_URL}/.well-known/jwks.json`);
  console.log(`  Moto:    ${COGNITO_ENDPOINT || 'not configured (any email accepted)'}`);
});

// ── Helpers ───────────────────────────────────────────────────────────────────

function resolveIssuer() {
  return process.env.ISSUER || process.env.BASE_URL || `http://localhost:${PORT}`;
}

function firstQuery(value) {
  return Array.isArray(value) ? value[0] : value;
}

function firstForm(value) {
  return Array.isArray(value) ? value[0] : value;
}

/** Verify PKCE code_verifier against stored code_challenge. */
function verifyPkce(codeVerifier, codeChallenge, method) {
  if (!method || method === 'S256') {
    const hash = createHash('sha256').update(codeVerifier).digest();
    const encoded = hash.toString('base64')
      .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    return encoded === codeChallenge;
  }
  if (method === 'plain') {
    return codeVerifier === codeChallenge;
  }
  return false;
}

/** Look up a user in moto-server by email. Returns { sub, email, groups } or null. */
async function getUserFromMoto(email) {
  if (!COGNITO_ENDPOINT) return undefined; // undefined = skip validation (no moto configured)

  const poolId = await getPoolId();
  if (!poolId) {
    console.warn('[simulator] No user pool found in moto – accepting login without validation');
    return undefined;
  }

  try {
    const userData = await motoPost('AdminGetUser', { UserPoolId: poolId, Username: email });
    if (!userData || userData.__type === 'UserNotFoundException' || userData.UserStatus === 'UNKNOWN') {
      return null; // user not found
    }
    if (userData.Enabled === false) {
      return null; // user disabled
    }

    const attrs = Object.fromEntries(
      (userData.UserAttributes || []).map((a) => [a.Name, a.Value])
    );

    const groupsData = await motoPost('AdminListGroupsForUser', { UserPoolId: poolId, Username: email });
    const groups = (groupsData?.Groups || []).map((g) => g.GroupName);

    return { sub: attrs.sub || email, email: attrs.email || email, groups };
  } catch (err) {
    console.error('[simulator] getUserFromMoto error:', err.message);
    return undefined; // treat as "moto unavailable" — allow login
  }
}

/** Auto-discover the Cognito user pool ID from moto. Result is cached. */
async function getPoolId() {
  if (_cachedPoolId) return _cachedPoolId;
  if (process.env.COGNITO_USER_POOL_ID) {
    _cachedPoolId = process.env.COGNITO_USER_POOL_ID;
    return _cachedPoolId;
  }
  try {
    const data = await motoPost('ListUserPools', { MaxResults: 10 });
    const pool = data?.UserPools?.[0];
    if (pool) {
      _cachedPoolId = pool.Id;
      console.log(`[simulator] Discovered user pool: ${_cachedPoolId}`);
      return _cachedPoolId;
    }
  } catch (err) {
    console.warn('[simulator] Could not list user pools:', err.message);
  }
  return null;
}

/** Make a raw POST to moto-server using the Cognito JSON API. */
async function motoPost(target, body) {
  const date = new Date().toISOString().replace(/[-:]/g, '').split('.')[0] + 'Z';
  const res = await fetch(COGNITO_ENDPOINT, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/x-amz-json-1.1',
      'X-Amz-Target': `AWSCognitoIdentityProviderService.${target}`,
      'X-Amz-Date': date,
      // moto ignores signature validation – any credential string works
      'Authorization': `AWS4-HMAC-SHA256 Credential=test/${date.slice(0,8)}/us-east-1/cognito-idp/aws4_request, SignedHeaders=content-type;x-amz-date;x-amz-target, Signature=test`,
    },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(3000),
  });
  return res.json().catch(() => null);
}

/** Issue a Cognito-compatible access token. */
async function issueAccessToken({ subject, issuer, audience, groups, scope, clientId }) {
  const now = Math.floor(Date.now() / 1000);
  const claims = { token_use: 'access' };
  if (groups?.length) claims['cognito:groups'] = groups;
  if (subject) { claims['cognito:username'] = subject; claims.username = subject; }
  if (scope)   claims.scope = scope;
  if (clientId) claims.client_id = clientId;

  return new jose.SignJWT(claims)
    .setProtectedHeader({ alg: 'RS256', typ: 'JWT', kid: 'simulator-1' })
    .setIssuer(issuer)
    .setSubject(subject)
    .setAudience(audience)
    .setIssuedAt(now)
    .setExpirationTime(now + TOKEN_TTL_SEC)
    .sign(privateKey);
}

/** Issue an OIDC id_token containing email and role groups. */
async function issueIdToken({ subject, issuer, audience, email, groups }) {
  const now = Math.floor(Date.now() / 1000);
  const claims = {
    token_use: 'id',
    email,
    email_verified: true,
  };
  if (groups?.length) claims['cognito:groups'] = groups;

  return new jose.SignJWT(claims)
    .setProtectedHeader({ alg: 'RS256', typ: 'JWT', kid: 'simulator-1' })
    .setIssuer(issuer)
    .setSubject(subject)
    .setAudience(audience)
    .setIssuedAt(now)
    .setExpirationTime(now + TOKEN_TTL_SEC)
    .sign(privateKey);
}

/** Escape a value for safe insertion into HTML attributes. */
const esc = (s) =>
  String(s || '')
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');

/** Render the login page HTML. */
function renderLoginPage({ state, redirectUri, codeChallenge, codeChallengeMethod, clientId, error }) {
  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Sign in – CRM</title>
  <style>
    *, *::before, *::after { box-sizing: border-box; }
    body {
      margin: 0; padding: 0;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
      background: #f1f5f9;
      display: flex; align-items: center; justify-content: center; min-height: 100vh;
    }
    .card {
      background: #fff; border-radius: 10px; padding: 2.5rem 2rem;
      box-shadow: 0 4px 24px rgba(0,0,0,.08); width: 100%; max-width: 380px;
    }
    .logo { font-size: 1.5rem; font-weight: 700; color: #1e3a5f; margin-bottom: 0.25rem; }
    .subtitle { font-size: 0.85rem; color: #64748b; margin-bottom: 2rem; }
    label { display: block; font-size: 0.85rem; font-weight: 500; color: #374151; margin-bottom: 0.3rem; }
    input[type=email], input[type=password] {
      display: block; width: 100%; padding: 0.6rem 0.75rem;
      border: 1px solid #d1d5db; border-radius: 6px;
      font-size: 0.95rem; color: #111; margin-bottom: 1.1rem;
      outline: none; transition: border-color .15s;
    }
    input:focus { border-color: #4f46e5; box-shadow: 0 0 0 3px rgba(79,70,229,.15); }
    button {
      width: 100%; padding: 0.7rem; background: #4f46e5; color: #fff;
      border: none; border-radius: 6px; font-size: 1rem; font-weight: 500;
      cursor: pointer; transition: background .15s;
    }
    button:hover { background: #4338ca; }
    .error {
      background: #fef2f2; border: 1px solid #fecaca; color: #dc2626;
      border-radius: 6px; padding: 0.6rem 0.75rem; font-size: 0.875rem;
      margin-bottom: 1rem;
    }
    .badge {
      margin-top: 1.5rem; text-align: center;
      font-size: 0.75rem; color: #94a3b8;
    }
  </style>
</head>
<body>
  <div class="card">
    <div class="logo">Scrooge Bank CRM</div>
    <div class="subtitle">Sign in to your account</div>
    ${error ? `<div class="error">${esc(error)}</div>` : ''}
    <form method="POST" action="/oauth2/authorize">
      <input type="hidden" name="state"                value="${esc(state)}" />
      <input type="hidden" name="redirect_uri"         value="${esc(redirectUri)}" />
      <input type="hidden" name="code_challenge"       value="${esc(codeChallenge)}" />
      <input type="hidden" name="code_challenge_method" value="${esc(codeChallengeMethod)}" />
      <input type="hidden" name="client_id"            value="${esc(clientId)}" />
      <label for="email">Email address</label>
      <input id="email" type="email" name="email" autocomplete="email" required autofocus />
      <label for="password">Password</label>
      <input id="password" type="password" name="password" autocomplete="current-password" required />
      <button type="submit">Sign in</button>
    </form>
    <p class="badge">Local development &bull; Cognito Simulator</p>
  </div>
</body>
</html>`;
}

function isValidClient(clientId, clientSecret) {
  if (!clientId || !clientSecret) return false;
  if (clientId === DEFAULT_CLIENT_ID && clientSecret === DEFAULT_CLIENT_SECRET) return true;
  const raw = process.env.CLIENT_CREDENTIALS_MAP_JSON;
  if (!raw) return false;
  try {
    const parsed = JSON.parse(raw);
    return Object.prototype.hasOwnProperty.call(parsed, clientId)
      && String(parsed[clientId]) === clientSecret;
  } catch {
    return false;
  }
}

function parseClientCredentials(req) {
  const header = req.headers.authorization;
  if (!header || !header.startsWith('Basic ')) return { clientId: '', clientSecret: '' };
  try {
    const decoded = Buffer.from(header.substring(6), 'base64').toString('utf-8');
    const idx = decoded.indexOf(':');
    if (idx < 0) return { clientId: '', clientSecret: '' };
    return { clientId: decoded.substring(0, idx), clientSecret: decoded.substring(idx + 1) };
  } catch {
    return { clientId: '', clientSecret: '' };
  }
}

async function loadDotEnv(filePath) {
  let content;
  try { content = await fs.readFile(filePath, 'utf-8'); } catch { return; }
  for (const line of content.split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const idx = trimmed.indexOf('=');
    if (idx <= 0) continue;
    const key = trimmed.substring(0, idx).trim();
    let value = trimmed.substring(idx + 1).trim();
    if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'"))) {
      value = value.substring(1, value.length - 1);
    }
    if (!Object.prototype.hasOwnProperty.call(process.env, key)) process.env[key] = value;
  }
}

async function loadOrCreateKeyPair(baseDir) {
  const privatePath = path.join(baseDir, 'private.pem');
  const publicPath  = path.join(baseDir, 'public.pem');
  try {
    const [privatePem, publicPem] = await Promise.all([
      fs.readFile(privatePath, 'utf-8'),
      fs.readFile(publicPath, 'utf-8'),
    ]);
    return { privatePem, publicPem, source: 'loaded from local files' };
  } catch {
    const { privateKey, publicKey } = generateKeyPairSync('rsa', {
      modulusLength: 2048,
      publicKeyEncoding: { type: 'spki', format: 'pem' },
      privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
    });
    await Promise.all([
      fs.writeFile(privatePath, privateKey, 'utf-8'),
      fs.writeFile(publicPath, publicKey, 'utf-8'),
    ]);
    return { privatePem: privateKey, publicPem: publicKey, source: 'generated at startup' };
  }
}
