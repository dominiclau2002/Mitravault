# Client Service — Step-by-Step Testing Guide

End-to-end guide to test the CRM Client Service locally with the Cognito simulator.

> **Note:** This guide was tested with the **dev profile**, where WS-Security (signature, timestamp, encryption) is disabled. For testing with WS-Security enabled, see [Testing with WS-Security](#testing-with-ws-security). (if this link does not bring you there, just scroll to the bottom of this .md)

## Prerequisites

- Java 17+, Maven
- Docker and Docker Compose
- `curl` or a SOAP client (SoapUI, Postman) — PowerShell works for token requests

---

## Step 1: Start infrastructure

From the `client/` directory:

```bash
cd client
docker compose up -d
```

This starts:

- **PostgreSQL** on `localhost:5432` (database: `scrooge_bank`)
- **LocalStack** on `localhost:4566` (SQS)
- **Adminer** on `http://localhost:8081` (database GUI)
- **Cognito Simulator** on `http://localhost:9999` (JWT tokens)

Verify:

- Health: `curl http://localhost:8080/actuator/health` *(will fail until the app is running)*
- Adminer: open `http://localhost:8081` → System: PostgreSQL, Server: postgres, Username: postgres, Password: postgres

---

## Step 2: Prepare environment

```bash
cd client
cp .env.example .env
```

Ensure `.env` has (or set for local dev):

- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` (defaults work with Docker Postgres)
- `COGNITO_ISSUER_URI=http://localhost:9999`
- `COGNITO_JWKS_URI=http://localhost:9999/.well-known/jwks.json`
- `COGNITO_AUDIENCE=client-service`
- `LOG_SQS_QUEUE_URL=http://localhost:4566/000000000000/client-audit-log`
- `LOG_SQS_ENDPOINT=http://localhost:4566`

The dev profile overrides Cognito to the simulator when these are unset.

---

## Step 3: Start the client service

In another terminal:

```bash
cd client
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Wait until you see "Started ClientServiceApplication". Dev profile skips WS-Security (no keystore).

---

## Step 4: Get a JWT token

Obtain tokens for different roles. The token issuer must match how **client-service** sees cognito:
- **Full stack in Docker** (`docker compose --profile app up`): no `&issuer=` needed; cognito uses `ISSUER=http://cognito-simulator:9999`
- **Client runs locally** (`mvn run`) with cognito in Docker: add `&issuer=http://localhost:9999` so the token issuer matches client's `COGNITO_ISSUER_URI`

**AGENT** (can create clients):

**PowerShell:**

```powershell
(Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
```

**Bash** (requires jq):

```bash
curl -s "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999" | jq -r .access_token
```

**ADMIN** (cannot create clients; can view/update/delete all):

**PowerShell:**

```powershell
(Invoke-RestMethod "http://localhost:9999/token?sub=admin&groups=ADMIN&issuer=http://localhost:9999").access_token
```

**Bash** (requires jq):

```bash
curl -s "http://localhost:9999/token?sub=admin&groups=ADMIN&issuer=http://localhost:9999" | jq -r .access_token
```

Save each token in a variable for easier use:

**PowerShell:**

```powershell
$AGENT_TOKEN = (Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
$ADMIN_TOKEN = (Invoke-RestMethod "http://localhost:9999/token?sub=admin&groups=ADMIN&issuer=http://localhost:9999").access_token
```

**Bash** (requires jq):

```bash
export AGENT_TOKEN=$(curl -s "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999" | jq -r .access_token)
export ADMIN_TOKEN=$(curl -s "http://localhost:9999/token?sub=admin&groups=ADMIN&issuer=http://localhost:9999" | jq -r .access_token)
```

---

## Step 5: Test CreateClient (AGENT only)

Create a client with an AGENT token. The JWT `sub` becomes `agent_id`.

**PowerShell** (replace `YOUR_AGENT_TOKEN` with the token from Step 4):

```powershell
$token = "YOUR_AGENT_TOKEN"
$body = @"
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer $token</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:CreateClientRequest>
      <sch:firstName>Jane</sch:firstName>
      <sch:lastName>Doe</sch:lastName>
      <sch:email>jane.doe@example.com</sch:email>
    </sch:CreateClientRequest>
  </soapenv:Body>
</soapenv:Envelope>
"@
Invoke-RestMethod -Uri "http://localhost:8080/ws" -Method Post -ContentType "text/xml" -Body $body
```

**curl** (replace `YOUR_AGENT_TOKEN`):

```bash
curl -X POST http://localhost:8080/ws \
  -H "Content-Type: text/xml" \
  -d '<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer YOUR_AGENT_TOKEN</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:CreateClientRequest>
      <sch:firstName>Jane</sch:firstName>
      <sch:lastName>Doe</sch:lastName>
      <sch:email>jane.doe@example.com</sch:email>
    </sch:CreateClientRequest>
  </soapenv:Body>
</soapenv:Envelope>'
```

Expected: a SOAP response with `<clientId>` (e.g. `1`). Note this ID for GetClient.

---

## Step 6: Test GetClient

Use the `clientId` from Step 5. AGENT can only get their own clients; ADMIN can get any.

**curl** (replace `YOUR_TOKEN` and `CLIENT_ID`):

```bash
curl -X POST http://localhost:8080/ws \
  -H "Content-Type: text/xml" \
  -d '<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer YOUR_TOKEN</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:GetClientRequest>
      <sch:clientId>CLIENT_ID</sch:clientId>
    </sch:GetClientRequest>
  </soapenv:Body>
</soapenv:Envelope>'
```

---

## Step 7: Test RBAC — ADMIN cannot CreateClient

Call CreateClient with the ADMIN token:

```bash
curl -X POST http://localhost:8080/ws \
  -H "Content-Type: text/xml" \
  -d '<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer YOUR_ADMIN_TOKEN</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:CreateClientRequest>
      <sch:firstName>Admin</sch:firstName>
      <sch:lastName>User</sch:lastName>
    </sch:CreateClientRequest>
  </soapenv:Body>
</soapenv:Envelope>'
```

Expected: SOAP fault (Forbidden) — only AGENT can create clients.

---

## Step 8: Test without token (Unauthorized)

Omit the `Authorization` header or send an invalid token:

```bash
curl -X POST http://localhost:8080/ws \
  -H "Content-Type: text/xml" \
  -d '<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Body>
    <sch:GetClientRequest xmlns:sch="http://scrooge.com/clientservice/schema">
      <sch:clientId>1</sch:clientId>
    </sch:GetClientRequest>
  </soapenv:Body>
</soapenv:Envelope>'
```

Expected: SOAP fault (Unauthorized).

---

## Step 9: Verify data in Adminer

1. Open `http://localhost:8081`
2. Log in: System **PostgreSQL**, Server **postgres**, Username **postgres**, Password **postgres**
3. Select database **scrooge_bank**
4. Open table **client** — you should see the record created in Step 5
5. Optionally check **log_outbox** for audit entries

---

## Quick reference

| Endpoint        | URL                          |
|----------------|------------------------------|
| SOAP service   | `http://localhost:8080/ws`   |
| WSDL           | `http://localhost:8080/ws/clientService.wsdl` |
| Health         | `http://localhost:8080/actuator/health`       |
| Cognito tokens | `http://localhost:9999/token?sub=X&groups=AGENT` |
| Adminer        | `http://localhost:8081`      |

| Role  | CreateClient | GetClient (own) | GetClient (others) |
|-------|--------------|-----------------|-------------------|
| AGENT | Yes          | Yes             | No                |
| ADMIN | No           | Yes             | Yes               |

---

## Using Postman

Postman is a convenient way to test SOAP endpoints. The instructions below assume the client service is running with the **dev profile** (WS-Security disabled).

### Get the Postman collection

Import the shared collection:

**Collection URL:** [CS301 Scrooge – Team Workspace](https://cs301-scrooge.postman.co/workspace/Team-Workspace~537c6da6-8c6c-4a39-88a2-26320a7282e7/collection/52575760-456fc7e3-94c3-4aa5-bf36-2c118ccccec6?action=share&source=copy-link&creator=52575760)

### Postman setup

1. **Base URL:** Ensure the client service runs at `http://localhost:8080` and Cognito simulator at `http://localhost:9999`.
2. **Collection Pre-request Script:** Add the script below to the **collection** (edit collection → Pre-request Script) so every request auto-fetches a fresh JWT and sets `{{ACCESS_TOKEN}}`.

### Collection pre-request script (auto-fetch token)

```javascript
// Fetches AGENT token for local dev (issuer must match COGNITO_ISSUER_URI)
const tokenUrl = 'http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999';
const res = pm.sendRequest(tokenUrl);
if (res.code === 200) {
    const json = res.json();
    pm.collectionVariables.set('ACCESS_TOKEN', json.access_token);
} else {
    console.error('Token fetch failed:', res.text());
}
```

For **ADMIN** role, change the URL to:

`http://localhost:9999/token?sub=admin&groups=ADMIN&issuer=http://localhost:9999`

### SOAP request bodies (Postman Body → raw → XML)

| Operation | Method | URL |
|-----------|--------|-----|
| All SOAP | POST | `http://localhost:8080/ws` |
| Content-Type | | `text/xml` |

**No HTTP auth headers** — the Authorization token is inside the SOAP envelope (`<soapenv:Header><Authorization>Bearer {{ACCESS_TOKEN}}</Authorization></soapenv:Header>`), not as an HTTP header.

---

#### 1. Get token (standalone request)

Create a GET request: `http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999`  
Parse the JSON response and copy `access_token` into `{{ACCESS_TOKEN}}` if not using the pre-request script.

---

#### 2. CreateClient (Sarah Tan)

```xml
<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer {{ACCESS_TOKEN}}</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:CreateClientRequest>
      <sch:firstName>Sarah</sch:firstName>
      <sch:lastName>Tan</sch:lastName>
      <sch:dateOfBirth>1988-05-22</sch:dateOfBirth>
      <sch:gender>Female</sch:gender>
      <sch:email>sarah.tan@example.com</sch:email>
      <sch:phone>12345678</sch:phone>
      <sch:address>01 Orchard Road, #12-34</sch:address>
      <sch:city>Singapore</sch:city>
      <sch:state>Central</sch:state>
      <sch:country>Singapore</sch:country>
      <sch:postalCode>123456</sch:postalCode>
    </sch:CreateClientRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

---

#### 3. CreateClient (Client Two)

```xml
<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer {{ACCESS_TOKEN}}</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:CreateClientRequest>
      <sch:firstName>Client</sch:firstName>
      <sch:lastName>Two</sch:lastName>
      <sch:dateOfBirth>2000-01-01</sch:dateOfBirth>
      <sch:gender>Male</sch:gender>
      <sch:email>client.two@example.com</sch:email>
      <sch:phone>9876543210</sch:phone>
      <sch:address>45 Orchard Road, #12-34</sch:address>
      <sch:city>Singapore</sch:city>
      <sch:state>Central</sch:state>
      <sch:country>Singapore</sch:country>
      <sch:postalCode>238823</sch:postalCode>
    </sch:CreateClientRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

---

#### 4. GetClient

Replace `1` with the actual `clientId` from CreateClient response.

```xml
<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer {{ACCESS_TOKEN}}</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:GetClientRequest>
      <sch:clientId>1</sch:clientId>
    </sch:GetClientRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

---

#### 5. UpdateClient (partial update)

Only present fields are updated. Replace `1` with the actual `clientId`.

```xml
<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer {{ACCESS_TOKEN}}</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:UpdateClientRequest>
      <sch:clientId>1</sch:clientId>
      <sch:firstName>UPDATED</sch:firstName>
      <sch:lastName>CLIENT</sch:lastName>
    </sch:UpdateClientRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

---

#### 6. UpdateVerificationStatus

Replace `2` with the actual `clientId`. Valid statuses: `PENDING`, `VERIFIED`, `REJECTED`.

```xml
<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer {{ACCESS_TOKEN}}</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:UpdateVerificationStatusRequest>
      <sch:clientId>2</sch:clientId>
      <sch:verificationStatus>VERIFIED</sch:verificationStatus>
    </sch:UpdateVerificationStatusRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

---

#### 7. DeleteClient

Replace `1` with the actual `clientId`.

```xml
<?xml version="1.0"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:sch="http://scrooge.com/clientservice/schema">
  <soapenv:Header>
    <Authorization>Bearer {{ACCESS_TOKEN}}</Authorization>
  </soapenv:Header>
  <soapenv:Body>
    <sch:DeleteClientRequest>
      <sch:clientId>1</sch:clientId>
    </sch:DeleteClientRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

---

### Per-request pre-request scripts (optional)

If you prefer to fetch the token only for specific requests, add this to the **request** Pre-request Script:

```javascript
const tokenUrl = 'http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999';
const res = pm.sendRequest(tokenUrl);
if (res.code === 200) {
    pm.collectionVariables.set('ACCESS_TOKEN', res.json().access_token);
}
```

For **UpdateVerificationStatus** (often restricted to ADMIN/Lambda), use:

```javascript
const tokenUrl = 'http://localhost:9999/token?sub=admin&groups=ADMIN&issuer=http://localhost:9999';
const res = pm.sendRequest(tokenUrl);
if (res.code === 200) {
    pm.collectionVariables.set('ACCESS_TOKEN', res.json().access_token);
}
```

---

## Using SoapUI

1. Import WSDL: `http://localhost:8080/ws/clientService.wsdl`
2. Add a SOAP Header to each request:
   - Name: `Authorization`
   - Value: `Bearer <token from Step 4>`
3. Invoke CreateClient, GetClient, UpdateClient, DeleteClient as needed.

---

## Testing with WS-Security

**Note:** I have not tested this part yet.

The examples in this guide use the **dev profile**, which disables WS-Security (signature, timestamp, encryption). To test with WS-Security enabled:

### Prerequisites

1. **Generate keystore and truststore** — Follow `RUNBOOK.md` for keystore/truststore generation.
2. **Configure `.env`** — Set `WS_KEYSTORE_PATH`, `WS_TRUSTSTORE_PATH`, and their passwords.

### Running with WS-Security

1. **Run without dev profile:**
   ```bash
   mvn spring-boot:run
   ```
   Or set `SPRING_PROFILES_ACTIVE` to a profile that enables WS-Security (see `application.yml` / `application-*.yml`).

2. **Configure WS-Security in `application.yml`** (or a non-dev profile):
   ```yaml
   client-service:
     security:
       ws-security:
         inbound-signature-required: true
         inbound-timestamp-required: true
         require-encryption: true
         keystore-location: ${WS_KEYSTORE_PATH}
         truststore-location: ${WS_TRUSTSTORE_PATH}
         # ... other WS-Security properties
   ```

3. **Client support:** Postman and simple `curl` requests **cannot** sign or encrypt SOAP messages. Use one of:
   - **SoapUI** — Supports WS-Security outbound signing/encryption (configure keystore and algorithms).
   - **Custom Java client** — Use WSS4J or Spring-WS client to add Signature, Timestamp, and Encrypt elements.
   - **ws-security-cli** or similar tools that support WS-Security.

4. **Dev profile override:** The dev profile sets `inbound-signature-required`, `inbound-timestamp-required`, and `require-encryption` to `false`, so the service accepts plain SOAP with JWT only.

---

## Troubleshooting: "Invalid signature"

**Cause:** The JWT was signed with different keys than the client is using to verify (JWKS mismatch).

**Checklist:**

1. **Only one cognito-simulator running** — Stop any duplicate:
   ```powershell
   docker ps -a --filter "name=cognito"
   # If you also ran `npm start` in cognito-simulator, stop that process
   ```

2. **Restart both services in order** — JWKS is cached by the client:
   ```powershell
   docker compose restart cognito-simulator
   # Wait ~5 seconds, then restart the client
   mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
   ```

3. **Fresh token** — Pre-request script should fetch a new token each time. Confirm the token URL includes `&issuer=http://localhost:9999`.

4. **Verify JWKS is reachable:**
   ```powershell
   Invoke-RestMethod "http://localhost:9999/.well-known/jwks.json"
   ```
   Should return `{"keys":[...]}` with at least one key.

5. **Client startup log** — Look for `CognitoJwtValidator using JWKS: http://localhost:9999/.well-known/jwks.json`. If it shows a different URL, fix your `.env` or dev profile.

### Signature debugging with `/verify`

The cognito-simulator has a `/verify` endpoint that checks a token against its own keys. Use it to narrow down the failure:

1. **Rebuild and restart cognito-simulator** (to get the `/verify` endpoint):
   ```powershell
   docker compose build cognito-simulator
   docker compose up -d cognito-simulator
   ```

2. **Get a fresh token:**
   ```powershell
   $t = (Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
   ```

3. **Verify token with cognito's own keys:**
   ```powershell
   Invoke-RestMethod "http://localhost:9999/verify?token=$t"
   ```

4. **Interpret the result:**
   - **`ok: true`** — Token is valid when verified by cognito-simulator. If Java still fails with "Invalid signature", the Java client is fetching JWKS from somewhere else (different URL, proxy, or stale cache). Add `logging.level.[org.springframework.security.oauth2.jwt]: DEBUG` and restart the client to see the JWKS fetch.
   - **`ok: false`** with `ERR_JWT_SIGNATURE_VERIFICATION_FAILED` — Token was signed by different keys (e.g. another cognito instance, or token from before a simulator restart). Get a new token and try again.

5. **Compare JWKS** — Fetch the JWKS that Java uses and compare to cognito:
   ```powershell
   Invoke-RestMethod "http://localhost:9999/.well-known/jwks.json"
   ```
   Then check Java logs for any JWKS fetch. If Spring Boot runs locally, it should hit `http://localhost:9999`; if it runs in Docker, it may need `http://cognito-simulator:9999` — ensure `.env` / profile match how the client runs.

---

## Full stack in Docker

To run everything (including the app) in Docker:

```bash
cd client
cp .env.example .env
docker compose --profile app up --build
```

Get a token (PowerShell: `(Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT").access_token`) and follow Steps 5–9.
