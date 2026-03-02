## Quickstart

```bash
    docker-compose up 
```
this starts the dynamodb-local service and the account-service service.


## WS-Security keystore and truststore

WS-Security uses SHA-256, AES-256, and RSA-OAEP. Keys should be RSA 4096 for production.

**Production:** In production, the keystore and truststore (and their passwords) must be sourced from **AWS Secrets Manager** or equivalent. Generate the keystore/truststore locally (below), upload to Secrets Manager, then configure `WS_KEYSTORE_PATH`, `WS_TRUSTSTORE_PATH`, and password env variables to reference those secrets. For local dev, use file paths and `.env`; change all WS-Security env variables for production.

### Generate keystore (server private key + cert)

```bash
keytool -genkeypair -alias account-service -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 3650 -storetype PKCS12 -keystore keystore.p12 -storepass password -dname "CN=account-service"
```

If using a different password, replace `password` with your keystore password.

Export the server cert for clients to obtain `account-service-cert.cer`:

```bash
keytool -exportcert -alias account-service -keystore keystore.p12 -storetype PKCS12 -storepass password -file account-service-cert.cer
```

If using a different password, replace `password` with your keystore password.

### Generate truststore (client certs)

Import each trusted client certificate into the truststore. Replace `account-public.cer` with the certificate file from each client you trust:

```bash
keytool -importcert -alias account-public -file account-public.cer -keystore truststore.p12 -storetype PKCS12 -storepass password -noprompt
```

If using a different password, replace `password` with your truststore password.

### Configuration

Set in environment or `application.yml`. **For production:** these values must reference AWS Secrets Manager (or equivalent); change all env variables from local file paths to secret references.

| Variable | Description |
|----------|-------------|
| `WS_KEYSTORE_PATH` | Path to keystore (local) or reference to secret (production) |
| `WS_KEYSTORE_PASSWORD` | Keystore password — inject from Secrets Manager in production |
| `WS_PRIVATE_KEY_PASSWORD` | Private key password (defaults to keystore password) |
| `WS_KEY_ALIAS` | Alias for signing/decryption (default: `account-service`) |
| `WS_TRUSTSTORE_PATH` | Path to truststore (local) or reference to secret (production) |
| `WS_TRUSTSTORE_PASSWORD` | Truststore password — inject from Secrets Manager in production |

To run without Signature/Encrypt (e.g. local dev), set `inbound-signature-required: false` and `require-encryption: false` in `account-service.security.ws-security`.

## Business rules
- Only agents can create clients; admins cannot.
- Every client must have a non-null `agent_id` (corresponding agent).

## Security operations
- Rotate Cognito app client secrets and keys per policy.
- Rotate WS-Security key material on a fixed schedule.
- Block requests missing valid JWT or invalid WS-Security headers.
- Lambda logging service keeps logs immutable in DynamoDB; do not expose sensitive data in before/after values.
