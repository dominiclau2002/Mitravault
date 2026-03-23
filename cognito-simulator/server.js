#!/usr/bin/env node
/**
 * Cognito Simulator – Local JWT issuer for development.
 * Serves JWKS and issues tokens with sub, aud, cognito:groups compatible with CognitoJwtValidator.
 * Uses fixed keys from private.pem and public.pem so tokens remain valid across restarts.
 *
 * Usage:
 *   npm start
 *   curl "http://localhost:9999/token?user=agent-1&groups=AGENT"
 *   curl "http://localhost:9999/token?user=admin&groups=ADMIN,AGENT"
 */

import express from 'express';
import fs from 'fs/promises';
import path from 'path';
import { fileURLToPath } from 'url';
import { generateKeyPairSync } from 'crypto';
import * as jose from 'jose';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
await loadDotEnv(path.join(__dirname, '.env'));

const PORT = parseInt(process.env.PORT || '9999', 10);
const HOST = process.env.HOST || '0.0.0.0';
/** Base URL for OpenID discovery; issuer in JWTs matches how client-service sees us (ISSUER env in Docker). */
const BASE_URL = process.env.BASE_URL || process.env.ISSUER || `http://localhost:${PORT}`;
const DEFAULT_AUDIENCE = process.env.AUDIENCE || 'client-service';
const TOKEN_TTL_SEC = parseInt(process.env.TOKEN_TTL_SEC || '3600', 10);
const DEFAULT_CLIENT_ID = process.env.CLIENT_CREDENTIALS_CLIENT_ID || 'metrics-checker-local';
const DEFAULT_CLIENT_SECRET = process.env.CLIENT_CREDENTIALS_CLIENT_SECRET || 'metrics-checker-local-secret';
const DEFAULT_SERVICE_SCOPE = process.env.CLIENT_CREDENTIALS_SCOPE || 'monitoring.inbox.read';

// Load RS256 key pair from local PEM files when available; otherwise generate fresh keys for local dev.
const { privatePem, publicPem, source: keySource } = await loadOrCreateKeyPair(__dirname);
const privateKey = await jose.importPKCS8(privatePem, 'RS256');
const publicKey = await jose.importSPKI(publicPem, 'RS256');

const app = express();
app.disable('x-powered-by');
app.use(express.json());
app.use(express.urlencoded({ extended: false }));

// OpenID Discovery (optional, for tooling)
app.get('/.well-known/openid-configuration', (_req, res) => {
  res.json({
    issuer: BASE_URL,
    jwks_uri: `${BASE_URL}/.well-known/jwks.json`,
    token_endpoint: `${BASE_URL}/oauth2/token`,
    response_types_supported: ['token'],
    token_endpoint_auth_methods_supported: ['client_secret_basic', 'client_secret_post'],
    grant_types_supported: ['client_credentials'],
  });
});

// JWKS – used by CognitoJwtValidator to verify JWT signatures
app.get('/.well-known/jwks.json', async (_req, res) => {
  const jwk = await jose.exportJWK(publicKey);
  jwk.kid = 'simulator-1';
  jwk.alg = 'RS256';
  jwk.use = 'sig';
  res.json({
    keys: [jwk],
  });
});

// Token endpoint – issue a signed JWT for testing
// Issuer must match how client-service sees us (COGNITO_ISSUER_URI). Postman always hits localhost;
// client-service in Docker sees cognito-simulator:9999, client locally sees localhost:9999.
// Use ?issuer= param > ISSUER env (set in Docker) > localhost default.
app.get('/token', async (req, res) => {
  const requestedUser = firstQuery(req.query.user)
    || firstQuery(req.query.userId)
    || firstQuery(req.query.username)
    || firstQuery(req.query.sub);
  const sub = (typeof requestedUser === 'string' && requestedUser.trim()) ? requestedUser.trim() : 'dev-user';
  const groupsRaw = req.query.groups || 'AGENT';
  const aud = req.query.aud || req.query.audience || DEFAULT_AUDIENCE;
  const issuerParam = firstQuery(req.query.issuer);
  const issuerFromEnv = process.env.ISSUER || process.env.BASE_URL;
  const defaultIssuer = issuerFromEnv || `http://localhost:${PORT}`;
  const issuer = (typeof issuerParam === 'string' && issuerParam.trim())
    ? issuerParam.trim()
    : defaultIssuer;
  console.log(`Token: iss=${issuer} (${process.env.ISSUER ? 'ISSUER env' : process.env.BASE_URL ? 'BASE_URL env' : 'localhost default'})`);

  const groups = Array.isArray(groupsRaw)
    ? groupsRaw
    : String(groupsRaw).split(',').map((g) => g.trim()).filter(Boolean);

  const token = await issueAccessToken({
    subject: sub,
    issuer,
    audience: aud,
    groups,
    scope: '',
    clientId: '',
  });

  res.json({
    access_token: token,
    token_type: 'Bearer',
    expires_in: TOKEN_TTL_SEC,
    subject: sub,
    groups,
    audience: aud,
    issuer,
  });
});

// OAuth2 token endpoint for machine-to-machine flows.
// Supports client_secret_basic and client_secret_post for grant_type=client_credentials.
app.post('/oauth2/token', async (req, res) => {
  const grantType = firstForm(req.body.grant_type);
  if (grantType !== 'client_credentials') {
    return res.status(400).json({
      error: 'unsupported_grant_type',
      error_description: 'Only grant_type=client_credentials is supported by simulator',
    });
  }

  const auth = parseClientCredentials(req);
  const clientId = auth.clientId || firstForm(req.body.client_id);
  const clientSecret = auth.clientSecret || firstForm(req.body.client_secret);
  if (!isValidClient(clientId, clientSecret)) {
    return res.status(401).json({
      error: 'invalid_client',
      error_description: 'Client authentication failed',
    });
  }

  const scope = firstForm(req.body.scope) || DEFAULT_SERVICE_SCOPE;
  const audience = firstForm(req.body.aud) || firstForm(req.body.audience) || DEFAULT_AUDIENCE;
  const issuer = process.env.ISSUER || process.env.BASE_URL || `http://localhost:${PORT}`;
  const subject = `service:${clientId}`;
  const token = await issueAccessToken({
    subject,
    issuer,
    audience,
    groups: [],
    scope,
    clientId,
  });

  return res.json({
    access_token: token,
    token_type: 'Bearer',
    expires_in: TOKEN_TTL_SEC,
    scope,
  });
});

app.get('/health', (_req, res) => {
  res.json({ status: 'ok', issuer: BASE_URL });
});

// Debug: verify a token using this simulator's keys
// GET /verify?token=xxx or POST /verify with body { "access_token": "..." } or { "token": "..." }
// If this succeeds but Java fails, the Java client is fetching JWKS from a different source.
async function verifyToken(token) {
  const { payload, protectedHeader } = await jose.jwtVerify(token, publicKey);
  return { ok: true, kid: protectedHeader.kid, iss: payload.iss, sub: payload.sub, aud: payload.aud };
}

app.get('/verify', async (req, res) => {
  const token = req.query.token;
  if (!token) {
    return res.status(400).json({ ok: false, error: 'Add ?token=YOUR_JWT to the URL' });
  }
  try {
    const result = await verifyToken(token);
    res.json({ ...result, message: 'Token valid (verified with THIS simulator\'s keys)' });
  } catch (err) {
    res.status(401).json({
      ok: false,
      error: err.message,
      hint: err.code === 'ERR_JWT_SIGNATURE_VERIFICATION_FAILED'
        ? 'Token signed by different keys (another cognito or simulator was restarted)'
        : err.code,
    });
  }
});

app.post('/verify', async (req, res) => {
  const token = req.body?.access_token || req.body?.token;
  if (!token) {
    return res.status(400).json({ ok: false, error: 'Missing access_token in JSON body' });
  }
  try {
    const result = await verifyToken(token);
    res.json({ ...result, message: 'Token valid (verified with THIS simulator\'s keys)' });
  } catch (err) {
    res.status(401).json({
      ok: false,
      error: err.message,
      hint: err.code === 'ERR_JWT_SIGNATURE_VERIFICATION_FAILED'
        ? 'Token was signed by different keys (another cognito instance or restarted simulator)'
        : err.code,
    });
  }
});

app.listen(PORT, HOST, () => {
  console.log(`Cognito Simulator running at ${BASE_URL}`);
  console.log(`  Issuer: ${defaultIssuer()} (matches how client-service sees us — set ISSUER in Docker)`);
  console.log(`  Keys:   private.pem, public.pem (${keySource})`);
  console.log(`  JWKS:   ${BASE_URL}/.well-known/jwks.json`);
  console.log(`  Token:  ${BASE_URL}/token?user=agent-1&groups=AGENT`);
  console.log(`  OAuth2: ${BASE_URL}/oauth2/token (client_credentials)`);
});

function defaultIssuer() {
  return process.env.ISSUER || process.env.BASE_URL || `http://localhost:${PORT}`;
}

function firstQuery(value) {
  return Array.isArray(value) ? value[0] : value;
}

function firstForm(value) {
  return Array.isArray(value) ? value[0] : value;
}

function isValidClient(clientId, clientSecret) {
  if (!clientId || !clientSecret) {
    return false;
  }
  if (clientId === DEFAULT_CLIENT_ID && clientSecret === DEFAULT_CLIENT_SECRET) {
    return true;
  }
  const raw = process.env.CLIENT_CREDENTIALS_MAP_JSON;
  if (!raw) {
    return false;
  }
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
  if (!header || !header.startsWith('Basic ')) {
    return { clientId: '', clientSecret: '' };
  }
  try {
    const decoded = Buffer.from(header.substring(6), 'base64').toString('utf-8');
    const idx = decoded.indexOf(':');
    if (idx < 0) {
      return { clientId: '', clientSecret: '' };
    }
    return {
      clientId: decoded.substring(0, idx),
      clientSecret: decoded.substring(idx + 1),
    };
  } catch {
    return { clientId: '', clientSecret: '' };
  }
}

async function issueAccessToken({ subject, issuer, audience, groups, scope, clientId }) {
  const now = Math.floor(Date.now() / 1000);
  const claims = {
    token_use: 'access',
  };
  if (groups && groups.length > 0) {
    claims['cognito:groups'] = groups;
  }
  if (subject) {
    claims['cognito:username'] = subject;
    claims.username = subject;
  }
  if (scope) {
    claims.scope = scope;
  }
  if (clientId) {
    claims.client_id = clientId;
  }

  return new jose.SignJWT(claims)
    .setProtectedHeader({ alg: 'RS256', typ: 'JWT', kid: 'simulator-1' })
    .setIssuer(issuer)
    .setSubject(subject)
    .setAudience(audience)
    .setIssuedAt(now)
    .setExpirationTime(now + TOKEN_TTL_SEC)
    .sign(privateKey);
}

async function loadDotEnv(filePath) {
  let content;
  try {
    content = await fs.readFile(filePath, 'utf-8');
  } catch {
    return;
  }
  const lines = content.split(/\r?\n/);
  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) {
      continue;
    }
    const idx = trimmed.indexOf('=');
    if (idx <= 0) {
      continue;
    }
    const key = trimmed.substring(0, idx).trim();
    let value = trimmed.substring(idx + 1).trim();
    if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith('\'') && value.endsWith('\''))) {
      value = value.substring(1, value.length - 1);
    }
    if (!Object.prototype.hasOwnProperty.call(process.env, key)) {
      process.env[key] = value;
    }
  }
}

async function loadOrCreateKeyPair(baseDir) {
  const privatePath = path.join(baseDir, 'private.pem');
  const publicPath = path.join(baseDir, 'public.pem');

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
