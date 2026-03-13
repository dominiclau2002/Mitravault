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

// Load RS256 key pair from pre-generated PEM files (stable across restarts)
const privatePem = await fs.readFile(path.join(__dirname, 'private.pem'), 'utf-8');
const publicPem = await fs.readFile(path.join(__dirname, 'public.pem'), 'utf-8');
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
        token_endpoint: `${BASE_URL}/token`,
        response_types_supported: ['token'],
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
    // subjext claim of jwt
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

    const now = Math.floor(Date.now() / 1000);
    const token = await new jose.SignJWT({
        'cognito:groups': groups,
        'cognito:username': sub,
        username: sub,
    })
        .setProtectedHeader({ alg: 'RS256', typ: 'JWT', kid: 'simulator-1' })
        .setIssuer(issuer)
        .setSubject(sub)
        .setAudience(aud)
        .setIssuedAt(now)
        .setExpirationTime(now + TOKEN_TTL_SEC)
        .sign(privateKey);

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
    console.log(`  Keys:   private.pem, public.pem (fixed; tokens valid across restarts)`);
    console.log(`  JWKS:   ${BASE_URL}/.well-known/jwks.json`);
    console.log(`  Token:  ${BASE_URL}/token?user=agent-1&groups=AGENT`);
});

function defaultIssuer() {
    return process.env.ISSUER || process.env.BASE_URL || `http://localhost:${PORT}`;
}

function firstQuery(value) {
    return Array.isArray(value) ? value[0] : value;
}
