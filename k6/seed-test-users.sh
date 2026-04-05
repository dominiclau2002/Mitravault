#!/usr/bin/env bash
# =============================================================================
# seed-test-users.sh  —  Create 100 k6 load-test AGENT users in AWS Cognito
#
# Each user is created as:
#   Username : load-agent-N@k6.invalid  (N = 1..100)
#   Group    : AGENT
#   Password : value of --password flag (must meet the pool's password policy:
#              12+ chars, upper, lower, digit, symbol)
#
# The script is IDEMPOTENT — it skips users that already exist and continues.
#
# Prerequisites:
#   - AWS CLI v2 installed and configured (aws configure or IAM role)
#   - Caller must have Cognito permissions:
#       cognito-idp:AdminCreateUser
#       cognito-idp:AdminSetUserPassword
#       cognito-idp:AdminAddUserToGroup
#
# Usage:
#   ./k6/seed-test-users.sh \
#     --pool-id  ap-southeast-1_XXXXXXXXX \
#     --region   ap-southeast-1 \
#     --password "***REDACTED***"
#
#   Or via env vars:
#   POOL_ID=... AWS_REGION=... K6_TEST_PASSWORD=... ./k6/seed-test-users.sh
# =============================================================================

set -euo pipefail

# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------
POOL_ID="${POOL_ID:-}"
REGION="${AWS_REGION:-ap-southeast-1}"
PASSWORD="${K6_TEST_PASSWORD:-}"
NUM_USERS=100

while [[ $# -gt 0 ]]; do
  case "$1" in
    --pool-id)  POOL_ID="$2";  shift 2 ;;
    --region)   REGION="$2";   shift 2 ;;
    --password) PASSWORD="$2"; shift 2 ;;
    *) echo "Unknown argument: $1" >&2; exit 1 ;;
  esac
done

if [[ -z "$POOL_ID" || -z "$PASSWORD" ]]; then
  echo "Usage: $0 --pool-id <pool-id> --region <region> --password <password>" >&2
  echo "  Or set POOL_ID, AWS_REGION, K6_TEST_PASSWORD environment variables." >&2
  exit 1
fi

echo "==> Seeding ${NUM_USERS} k6 load-test AGENT users"
echo "    Pool   : ${POOL_ID}"
echo "    Region : ${REGION}"
echo ""

created=0
skipped=0
failed=0

for i in $(seq 1 "$NUM_USERS"); do
  USERNAME="load-agent-${i}@k6.invalid"

  # ---- Create user (suppress error if already exists) ----------------------
  if aws cognito-idp admin-create-user \
      --region          "$REGION" \
      --user-pool-id    "$POOL_ID" \
      --username        "$USERNAME" \
      --message-action  SUPPRESS \
      --output text > /dev/null 2>&1; then

    echo "  [OK]     ${USERNAME}"
    (( created++ )) || true

  else
    echo "  [EXISTS] ${USERNAME} — resetting password"
    (( skipped++ )) || true
  fi

  # ---- Always set permanent password (clears FORCE_CHANGE_PASSWORD state) --
  aws cognito-idp admin-set-user-password \
    --region       "$REGION" \
    --user-pool-id "$POOL_ID" \
    --username     "$USERNAME" \
    --password     "$PASSWORD" \
    --permanent > /dev/null

  # ---- Ensure user is in AGENT group ---------------------------------------
  aws cognito-idp admin-add-user-to-group \
    --region       "$REGION" \
    --user-pool-id "$POOL_ID" \
    --username     "$USERNAME" \
    --group-name   AGENT > /dev/null 2>&1 || true
done

echo ""
echo "==> Done.  Created: ${created}  Skipped (already exist): ${skipped}  Failed: ${failed}"
