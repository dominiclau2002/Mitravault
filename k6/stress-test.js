/**
 * k6 Stress Test — Client + Account API (100 Concurrent Agents)
 *
 * Simulates 100 concurrent CRM agents performing CREATE, UPDATE, and DELETE
 * operations on /api/v1/clients, and CREATE + READ operations on
 * /api/v1/accounts. Each operation is tagged and measured individually so
 * Grafana can break down throughput and latency per transaction type.
 *
 * Prerequisites (all running locally):
 *   - client-service   : http://localhost:8080  (client/docker-compose.yml)
 *   - cognito-simulator: http://localhost:9999  (cognito-simulator/)
 *   - InfluxDB + Grafana: http://localhost:8086 / http://localhost:3000
 *                         (k6/docker-compose.yml)
 *
 * Run:
 *   k6 run --out influxdb=http://localhost:8086/k6 k6/stress-test.js
 *
 * Or via Docker (see k6/docker-compose.yml):
 *   docker compose -f k6/docker-compose.yml run k6
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Counter, Rate } from 'k6/metrics';

// ---------------------------------------------------------------------------
// Custom metrics — each shows up as its own series in Grafana
// ---------------------------------------------------------------------------

// Client metrics
const createDuration = new Trend('tx_create_duration_ms', true);
const readDuration   = new Trend('tx_read_duration_ms',   true);
const updateDuration = new Trend('tx_update_duration_ms', true);
const deleteDuration = new Trend('tx_delete_duration_ms', true);
const createTotal    = new Counter('tx_create_total');
const readTotal      = new Counter('tx_read_total');
const updateTotal    = new Counter('tx_update_total');
const deleteTotal    = new Counter('tx_delete_total');

// Account metrics
const acctCreateDuration = new Trend('acct_create_duration_ms', true);
const acctReadDuration   = new Trend('acct_read_duration_ms',   true);
const acctDeleteDuration = new Trend('acct_delete_duration_ms', true);
const acctCreateTotal    = new Counter('acct_create_total');
const acctReadTotal      = new Counter('acct_read_total');
const acctDeleteTotal    = new Counter('acct_delete_total');

const txFailRate = new Rate('tx_fail_rate');

// ---------------------------------------------------------------------------
// Configuration — override via environment variables
//
// Local mode  (default):
//   K6_CLIENT_BASE_URL  = http://localhost:8080
//   K6_AUTH_BASE_URL    = http://localhost:9999   (Cognito simulator)
//
// AWS mode  (set K6_COGNITO_CLIENT_ID to switch):
//   K6_CLIENT_BASE_URL       = https://itsag1t2.com  (CloudFront / ALB URL)
//   K6_COGNITO_CLIENT_ID     = <terraform output: k6_client_id>
//   K6_COGNITO_REGION        = ap-southeast-1
//   K6_COGNITO_USER_PASSWORD = <password used in seed-test-users.sh>
// ---------------------------------------------------------------------------
const CLIENT_BASE_URL        = __ENV.K6_CLIENT_BASE_URL        || 'http://localhost:8080';
const ACCOUNT_BASE_URL       = __ENV.K6_ACCOUNT_BASE_URL       || 'http://localhost:8081';
const AUTH_BASE_URL          = __ENV.K6_AUTH_BASE_URL          || 'http://localhost:9999';
const COGNITO_CLIENT_ID      = __ENV.K6_COGNITO_CLIENT_ID      || '';
const COGNITO_REGION         = __ENV.K6_COGNITO_REGION         || 'ap-southeast-1';
const COGNITO_USER_PASSWORD  = __ENV.K6_COGNITO_USER_PASSWORD  || '';

// Distributed mode: each ECS task handles a slice of users and VUs.
// K6_VUS controls how many VUs this task runs (default 100 = single-task mode).
// K6_VU_OFFSET shifts which Cognito users are authenticated (task 0 = users 1-N,
// task 1 = users N+1 to 2N, etc.), so each task uses a distinct identity pool.
const TARGET_VUS = parseInt(__ENV.K6_VUS       || '100');
const VU_OFFSET  = parseInt(__ENV.K6_VU_OFFSET || '0');

// True when K6_COGNITO_CLIENT_ID is provided — uses real AWS Cognito
const AWS_MODE = COGNITO_CLIENT_ID.length > 0;

// ---------------------------------------------------------------------------
// Test options
// ---------------------------------------------------------------------------
export const options = {
  tags: { testid: 'stress-test' },

  // Controls which percentiles are pushed to Prometheus.
  // 'med' is k6's default name for p50 — override here so the metric is
  // exported as p50 to match dashboard queries (k6_*_p50).
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)', 'min', 'max', 'count'],

  // Total test duration: 9 minutes (2m ramp-up + 5m sustained + 2m ramp-down)
  scenarios: {
    stress: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '2m', target: TARGET_VUS },  // ramp up
        { duration: '5m', target: TARGET_VUS },  // sustain
        { duration: '2m', target: 0           },  // ramp down
      ],
    },
  },

  // vus is read by setup() to determine how many Cognito tokens to pre-fetch.
  // In distributed mode K6_VUS is set per-task (e.g. 10); single-task default is 100.
  vus: TARGET_VUS,

  thresholds: {
    // Overall HTTP health
    http_req_duration: ['p(95)<1500'],  // 95th percentile under 1.5 s
    http_req_failed:   ['rate<0.05'],   // fewer than 5% transport-level failures

    // Per-transaction-type latency — full HTTP round trip
    tx_create_duration_ms:   ['p(95)<2000', 'p(99)<3500'],
    tx_read_duration_ms:     ['p(95)<500',  'p(99)<1000'],
    tx_update_duration_ms:   ['p(95)<800',  'p(99)<1500'],
    tx_delete_duration_ms:   ['p(95)<1000', 'p(99)<2000'],
    acct_create_duration_ms: ['p(95)<2000', 'p(99)<3500'],
    acct_read_duration_ms:   ['p(95)<500',  'p(99)<1000'],
    acct_delete_duration_ms: ['p(95)<1000', 'p(99)<2000'],

    // Business-level failure rate (4xx/5xx from the API)
    tx_fail_rate: ['rate<0.05'],

  },
};
    

// ---------------------------------------------------------------------------
// setup() — runs ONCE before all VUs start.
//
// AWS mode  (K6_COGNITO_CLIENT_ID is set):
//   Calls the real Cognito InitiateAuth API with USER_PASSWORD_AUTH for each
//   of the 100 pre-seeded test users (created by seed-test-users.sh).
//   Endpoint: https://cognito-idp.{region}.amazonaws.com/
//
// Local mode  (default, K6_COGNITO_CLIENT_ID is empty):
//   Uses the Cognito simulator's dev shortcut:
//   GET /token?user=load-agent-N&groups=AGENT
//
// The returned token array is passed to every VU as `data.tokens`.
// ---------------------------------------------------------------------------
export function setup() {
  const numVus = options.vus;
  const tokens = [];

  console.log(`[setup] Mode: ${AWS_MODE ? 'AWS Cognito' : 'local simulator'} | VUs: ${numVus} | Offset: ${VU_OFFSET}`);

  for (let i = 1; i <= numVus; i++) {
    // VU_OFFSET shifts user index so distributed tasks use different identities:
    // task 0 (offset 0) → load-agent-1..10, task 1 (offset 10) → load-agent-11..20, etc.
    const userIndex = VU_OFFSET + i;
    let res;

    if (AWS_MODE) {
      // Real AWS Cognito — USER_PASSWORD_AUTH via direct API call (no browser needed)
      res = http.post(
        `https://cognito-idp.${COGNITO_REGION}.amazonaws.com/`,
        JSON.stringify({
          AuthFlow: 'USER_PASSWORD_AUTH',
          AuthParameters: {
            USERNAME: `load-agent-${userIndex}@k6.invalid`,
            PASSWORD: COGNITO_USER_PASSWORD,
          },
          ClientId: COGNITO_CLIENT_ID,
        }),
        {
          headers: {
            'Content-Type': 'application/x-amz-json-1.1',
            'X-Amz-Target': 'AWSCognitoIdentityProviderService.InitiateAuth',
          },
          tags: { name: 'auth_token_fetch' },
        },
      );

      const ok = check(res, {
        [`cognito auth ok for agent-${userIndex}`]: (r) => r.status === 200,
      });

      if (!ok) {
        console.error(`[setup] Cognito auth failed for load-agent-${userIndex}: HTTP ${res.status} — ${res.body}`);
        tokens.push(null);
        continue;
      }

      const body = JSON.parse(res.body);
      if (!body.AuthenticationResult) {
        // Cognito returned a challenge (e.g. NEW_PASSWORD_REQUIRED) — password not set permanently.
        // Run seed-test-users.sh with --permanent to fix, or use admin-set-user-password --permanent.
        console.error(`[setup] Cognito challenge for load-agent-${userIndex}: ${res.body}`);
        tokens.push(null);
        continue;
      }
      tokens.push(body.AuthenticationResult.AccessToken);

    } else {
      // Local Cognito simulator — dev shortcut, no password required
      res = http.get(
        `${AUTH_BASE_URL}/token?user=load-agent-${userIndex}&groups=AGENT`,
        { tags: { name: 'auth_token_fetch' } },
      );

      const ok = check(res, {
        [`token issued for agent-${userIndex}`]: (r) => r.status === 200,
      });

      if (!ok) {
        console.error(`[setup] Failed to obtain token for load-agent-${userIndex}: HTTP ${res.status}`);
        tokens.push(null);
        continue;
      }

      const body = JSON.parse(res.body);
      tokens.push(body.access_token);
    }
  }

  console.log(`[setup] Obtained ${tokens.filter(Boolean).length}/${numVus} tokens`);
  return { tokens };
}

// ---------------------------------------------------------------------------
// default function — runs once per VU iteration.
// VU state (createdClients) is module-level so it persists across iterations
// within the same VU — each VU tracks the clients it created.
// ---------------------------------------------------------------------------

// Module-level state: each VU has its own copy (k6 isolates VU JS contexts).
const createdClients  = [];
const createdAccounts = []; // { accountId, clientId }

export default function (data) {
  const token = data.tokens[__VU - 1];
  if (!token) {
    console.warn(`[VU ${__VU}] No token available — skipping iteration`);
    return;
  }

  const headers = {
    'Content-Type':  'application/json',
    'Authorization': `Bearer ${token}`,
  };

  // Distribution: 25% client create, 20% client read, 20% client update,
  //               10% client delete, 15% account create, 10% account read.
  // Always create a client first when none exist yet.
  const roll = Math.random();

  if (createdClients.length === 0 || roll < 0.25) {
    doCreate(headers);
  } else if (roll < 0.45) {
    doRead(headers);
  } else if (roll < 0.65) {
    doUpdate(headers);
  } else if (roll < 0.75) {
    doDelete(headers);
  } else if (roll < 0.87) {
    doCreateAccount(headers);
  } else if (roll < 0.94) {
    doReadAccount(headers);
  } else {
    doDeleteAccount(headers);
  }

  const mode = 'stress'

  if (mode == 'load') {
    sleep(Math.random() * 4 + 1);  // 1–5 seconds between actions
  } else if (mode == 'stress') {
    sleep(0.05);  // Short pause to prevent thundering herd on first tick
  }

}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

/**
 * Builds a unique client payload for this VU iteration.
 * Uses __VU (VU number) and Date.now() to ensure uniqueness across
 * 100 concurrent agents running for 2 minutes.
 */
function buildClientPayload() {
  const ts = Date.now();
  return JSON.stringify({
    firstName:   `Load`,
    lastName:    `Agent`,
    dateOfBirth: '1990-06-15',
    gender:      'Male',
    email:       `load.vu${__VU}.${ts}@test.invalid`,
    phone:       `+6591${String(600000 + __VU * 1000 + (ts % 1000)).padStart(6, '0')}`,
    address:     `${__VU} Stress Test Road`,
    city:        'Singapore',
    state:       'Singapore',
    country:     'SG',
    postalCode:  String(100000 + (__VU * 1000 % 700000)),
  });
}


function doCreate(headers) {
  const res = http.post(
    `${CLIENT_BASE_URL}/api/v1/clients`,
    buildClientPayload(),
    { headers, tags: { transaction: 'create' } },
  );

  const ok = check(res, { 'create → 201': (r) => r.status === 201 });

  createDuration.add(res.timings.duration, { transaction: 'create' });
  createTotal.add(1);
  txFailRate.add(!ok);

  if (ok) {
    const body = JSON.parse(res.body);
    // IdResponse returns { "clientId": <Long> }
    if (body.clientId != null) {
      createdClients.push(body.clientId);
    }
  }
}

function doRead(headers) {
  const clientId = createdClients[Math.floor(Math.random() * createdClients.length)];

  const res = http.get(
    `${CLIENT_BASE_URL}/api/v1/clients/${clientId}`,
    { headers, tags: { transaction: 'read' } },
  );

  const ok = check(res, { 'read → 200': (r) => r.status === 200 });

  readDuration.add(res.timings.duration, { transaction: 'read' });
  readTotal.add(1);
  txFailRate.add(!ok);
}

function doUpdate(headers) {
  // Pick a random client this VU owns
  const clientId = createdClients[Math.floor(Math.random() * createdClients.length)];

  const res = http.patch(
    `${CLIENT_BASE_URL}/api/v1/clients/${clientId}`,
    JSON.stringify({
      city:    'Updated City',
      address: `Updated Street ${Date.now()}`,
    }),
    { headers, tags: { transaction: 'update' } },
  );

  const ok = check(res, { 'update → 200': (r) => r.status === 200 });

  updateDuration.add(res.timings.duration, { transaction: 'update' });
  updateTotal.add(1);
  txFailRate.add(!ok);
}

function doDelete(headers) {
  if (createdClients.length === 0) {
    // Safety fallback: nothing to delete yet, create instead
    doCreate(headers);
    return;
  }

  // Always delete the last-created client to keep the list bounded
  const clientId = createdClients.pop();

  const res = http.del(
    `${CLIENT_BASE_URL}/api/v1/clients/${clientId}`,
    null,
    { headers, tags: { transaction: 'delete' } },
  );

  const ok = check(res, { 'delete → 200': (r) => r.status === 200 });

  deleteDuration.add(res.timings.duration, { transaction: 'delete' });
  deleteTotal.add(1);
  txFailRate.add(!ok);
}

// ---------------------------------------------------------------------------
// Account operations
// ---------------------------------------------------------------------------

const ACCOUNT_TYPES    = ['SAVINGS', 'CHECKING', 'BUSINESS'];
const ACCOUNT_STATUSES = ['ACTIVE', 'ACTIVE', 'INACTIVE'];
const CURRENCIES       = ['SGD', 'USD', 'EUR'];
const DEPOSITS         = [100, 500, 1000, 2500, 5000, 10000];

function doCreateAccount(headers) {
  if (createdClients.length === 0) {
    doCreate(headers);
    return;
  }

  const clientId = createdClients[Math.floor(Math.random() * createdClients.length)];
  const idx = createdAccounts.length;

  const res = http.post(
    `${ACCOUNT_BASE_URL}/api/v1/accounts`,
    JSON.stringify({
      clientID:       clientId,
      accountType:    ACCOUNT_TYPES[idx % ACCOUNT_TYPES.length],
      accountStatus:  ACCOUNT_STATUSES[idx % ACCOUNT_STATUSES.length],
      initialDeposit: DEPOSITS[(__VU + idx) % DEPOSITS.length],
      currency:       CURRENCIES[idx % CURRENCIES.length],
      branchID:       (idx % 5) + 1,
    }),
    { headers, tags: { transaction: 'acct_create' } },
  );

  const ok = check(res, { 'acct create → 201': (r) => r.status === 201 || r.status === 200 });

  acctCreateDuration.add(res.timings.duration, { transaction: 'acct_create' });
  acctCreateTotal.add(1);
  txFailRate.add(!ok);

  if (ok) {
    const body = JSON.parse(res.body);
    const accountId = body.accountID || body.id || null;
    if (accountId) createdAccounts.push({ accountId: String(accountId), clientId });
  }
}

function doReadAccount(headers) {
  if (createdAccounts.length === 0) {
    doCreateAccount(headers);
    return;
  }

  const { clientId } = createdAccounts[Math.floor(Math.random() * createdAccounts.length)];

  const res = http.get(
    `${ACCOUNT_BASE_URL}/api/v1/accounts?clientId=${clientId}`,
    { headers, tags: { transaction: 'acct_read' } },
  );

  const ok = check(res, { 'acct read → 200': (r) => r.status === 200 });

  acctReadDuration.add(res.timings.duration, { transaction: 'acct_read' });
  acctReadTotal.add(1);
  txFailRate.add(!ok);
}

function doDeleteAccount(headers) {
  if (createdAccounts.length === 0) {
    doCreateAccount(headers);
    return;
  }

  const { accountId } = createdAccounts.pop();

  const res = http.del(
    `${ACCOUNT_BASE_URL}/api/v1/accounts/${accountId}`,
    null,
    { headers, tags: { transaction: 'acct_delete' } },
  );

  const ok = check(res, { 'acct delete → 200': (r) => r.status === 200 });

  acctDeleteDuration.add(res.timings.duration, { transaction: 'acct_delete' });
  acctDeleteTotal.add(1);
  txFailRate.add(!ok);
}
