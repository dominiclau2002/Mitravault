#!/usr/bin/env bash
# =============================================================================
# seed-asr-admins.sh  —  Create 5 k6 load-test ADMIN users in AWS Cognito
#
# Mirrors seed-test-users.sh but for the admin perspective of the ASR:
#   Username : load-admin-N@k6.invalid  (N = 1..5)
#   Group    : ADMIN
#
# Usage:
#   ./k6/seed-asr-admins.sh \
#     --pool-id  ap-southeast-1_XXXXXXXXX \
#     --region   ap-southeast-1 \
#     --password "***REDACTED***"
#
#   Or via env vars:
#   POOL_ID=... AWS_REGION=... K6_TEST_PASSWORD=... ./k6/seed-asr-admins.sh
# =============================================================================

set -euo pipefail

POOL_ID="${POOL_ID:-}"
REGION="${AWS_REGION:-ap-southeast-1}"
PASSWORD="${K6_TEST_PASSWORD:-}"
NUM_ADMINS=5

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

echo "==> Seeding ${NUM_ADMINS} k6 load-test ADMIN users"
echo "    Pool   : ${POOL_ID}"
echo "    Region : ${REGION}"
echo ""

created=0
skipped=0

for i in $(seq 1 "$NUM_ADMINS"); do
  USERNAME="load-admin-${i}@k6.invalid"

  if aws cognito-idp admin-create-user \
      --region          "$REGION" \
      --user-pool-id    "$POOL_ID" \
      --username        "$USERNAME" \
      --message-action  SUPPRESS \
      --output text > /dev/null 2>&1; then

    aws cognito-idp admin-set-user-password \
      --region       "$REGION" \
      --user-pool-id "$POOL_ID" \
      --username     "$USERNAME" \
      --password     "$PASSWORD" \
      --permanent > /dev/null

    aws cognito-idp admin-add-user-to-group \
      --region       "$REGION" \
      --user-pool-id "$POOL_ID" \
      --username     "$USERNAME" \
      --group-name   ADMIN > /dev/null

    echo "  [OK]     ${USERNAME}"
    (( created++ )) || true

  else
    echo "  [EXISTS] ${USERNAME} — skipping"
    (( skipped++ )) || true
  fi
done

echo ""
echo "==> Done.  Created: ${created}  Skipped: ${skipped}"
