#!/bin/sh
# Startup script for the user-service Docker container.
# 1. Waits for dynamodb-local to be reachable.
# 2. Creates the DynamoDB table.
# 3. Seeds the ROOT_ADMIN DynamoDB record (Cognito user already exists in real AWS).
# 4. Starts uvicorn.
set -eu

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

# ── Initialise DynamoDB ───────────────────────────────────────────────────────
python scripts/create_table.py

# ── Seed ROOT_ADMIN DynamoDB record ──────────────────────────────────────────
python scripts/seed_root_admin.py

# ── Start app ─────────────────────────────────────────────────────────────────
exec uvicorn src.main:app --host 0.0.0.0 --port 8000 --reload
