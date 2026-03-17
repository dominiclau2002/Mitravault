#!/bin/sh
# Startup script for the user-service Docker container.
# 1. Waits for dynamodb-local and moto-server to be reachable.
# 2. Creates the DynamoDB table.
# 3. Creates the Cognito user pool + groups in moto-server; captures the pool ID.
# 4. Seeds the ROOT_ADMIN account.
# 5. Starts uvicorn with the correct COGNITO_USER_POOL_ID.
set -e

# ── Wait helpers (Python-based — no nc/curl needed in slim image) ────────────
wait_for() {
    python - "$1" "$2" <<'EOF'
import socket, sys, time
host, port = sys.argv[1], int(sys.argv[2])
print(f"Waiting for {host}:{port}...", flush=True)
for _ in range(60):
    try:
        socket.create_connection((host, port), timeout=1).close()
        print(f"{host}:{port} ready.", flush=True)
        sys.exit(0)
    except OSError:
        time.sleep(1)
print(f"ERROR: {host}:{port} not ready after 60s", flush=True)
sys.exit(1)
EOF
}

wait_for dynamodb-local 8000
wait_for moto-server    5000

# ── Initialise DynamoDB ───────────────────────────────────────────────────────
python scripts/create_table.py

# ── Initialise Cognito pool and capture the generated pool ID ─────────────────
# init_cognito.py prints ONLY the pool ID to stdout; diagnostics go to stderr.
POOL_ID=$(python scripts/init_cognito.py)
export COGNITO_USER_POOL_ID="$POOL_ID"
echo "[start] Using Cognito pool: $COGNITO_USER_POOL_ID"

# ── Seed ROOT_ADMIN ───────────────────────────────────────────────────────────
python scripts/seed_root_admin.py

# ── Start app ─────────────────────────────────────────────────────────────────
# exec replaces the shell process so uvicorn inherits the exported env vars
# (including COGNITO_USER_POOL_ID set above).
exec uvicorn src.main:app --host 0.0.0.0 --port 8000 --reload
