#!/usr/bin/env bash
# =============================================================================
# Distributed k6 Load Test Launcher
#
# Runs N ECS Fargate tasks in parallel, each in a public subnet with its own
# unique AWS-assigned public IP. Together they simulate 100 concurrent users
# from N different IP addresses, bypassing CloudFront WAF rate limiting via
# the X-Load-Test-Key header.
#
# Usage:
#   ./launch-distributed-test.sh
#
# Prerequisites:
#   - AWS CLI configured with sufficient permissions
#   - Terraform applied with latest k6 task definition
#   - 100 Cognito test users seeded (seed-test-users.sh)
#
# Configuration: edit the variables below before running.
# =============================================================================

set -euo pipefail

# ---------------------------------------------------------------------------
# Configuration — fill these in before running
# ---------------------------------------------------------------------------

AWS_REGION="ap-southeast-1"
CLUSTER="itsa-testing-setup-dev-ecs-cluster"
TASK_FAMILY="itsa-testing-setup-dev-k6"

# Public subnet IDs — tasks placed here get unique AWS-assigned public IPs.
# Find via: aws ec2 describe-subnets --filters "Name=tag:Name,Values=*public*" \
#           --query 'Subnets[*].[SubnetId,Tags[?Key==`Name`].Value|[0]]' --output table
PUBLIC_SUBNET_1="subnet-0bb9e8c1a2ddaec90"
PUBLIC_SUBNET_2="subnet-047bf1baf9d61f54e"

# k6 ECS task security group ID.
# Find via: aws ec2 describe-security-groups \
#           --filters "Name=tag:Name,Values=*k6*" --query 'SecurityGroups[*].[GroupId,GroupName]'
K6_SECURITY_GROUP="sg-04c7887abb0c259c1"

# Number of parallel tasks. VUs are split evenly across tasks.
# 10 tasks × 10 VUs = 100 total VUs from 10 different IPs.
# Must divide evenly into 100 (e.g. 2, 4, 5, 10, 20).
TOTAL_TASKS=10
TOTAL_VUS=100
VUS_PER_TASK=$((TOTAL_VUS / TOTAL_TASKS))

# ---------------------------------------------------------------------------
# Resolve latest active task definition revision
# ---------------------------------------------------------------------------

TASK_DEF=$(aws ecs describe-task-definition \
  --task-definition "$TASK_FAMILY" \
  --region "$AWS_REGION" \
  --query 'taskDefinition.taskDefinitionArn' \
  --output text)

echo "[launcher] Using task definition: $TASK_DEF"
echo "[launcher] Launching $TOTAL_TASKS tasks × $VUS_PER_TASK VUs = $TOTAL_VUS total VUs"
echo ""

TASK_ARNS=()

# ---------------------------------------------------------------------------
# Launch tasks in parallel with staggered user offsets
# ---------------------------------------------------------------------------

for ((idx=0; idx<TOTAL_TASKS; idx++)); do
  VU_OFFSET=$((idx * VUS_PER_TASK))

  # Alternate subnets round-robin for even AZ distribution
  if (( idx % 2 == 0 )); then
    SUBNET="$PUBLIC_SUBNET_1"
  else
    SUBNET="$PUBLIC_SUBNET_2"
  fi

  echo "[launcher] Starting task $((idx+1))/$TOTAL_TASKS — VU offset=$VU_OFFSET, subnet=$SUBNET"

  TASK_ARN=$(aws ecs run-task \
    --cluster "$CLUSTER" \
    --task-definition "$TASK_DEF" \
    --launch-type FARGATE \
    --region "$AWS_REGION" \
    --network-configuration "awsvpcConfiguration={subnets=[$SUBNET],securityGroups=[$K6_SECURITY_GROUP],assignPublicIp=ENABLED}" \
    --overrides "{
      \"containerOverrides\": [{
        \"name\": \"k6\",
        \"environment\": [
          {\"name\": \"K6_VUS\",       \"value\": \"$VUS_PER_TASK\"},
          {\"name\": \"K6_VU_OFFSET\", \"value\": \"$VU_OFFSET\"}
        ]
      }]
    }" \
    --query 'tasks[0].taskArn' \
    --output text)

  TASK_ARNS+=("$TASK_ARN")
  echo "[launcher]   → $TASK_ARN"
done

echo ""
echo "[launcher] All $TOTAL_TASKS tasks launched. Monitoring status..."
echo ""

# ---------------------------------------------------------------------------
# Poll until all tasks reach STOPPED (test complete)
# ---------------------------------------------------------------------------

while true; do
  ALL_DONE=true
  STATUS_LINE=""

  for ARN in "${TASK_ARNS[@]}"; do
    SHORT="${ARN##*/}"
    STATUS=$(aws ecs describe-tasks \
      --cluster "$CLUSTER" \
      --tasks "$ARN" \
      --region "$AWS_REGION" \
      --query 'tasks[0].lastStatus' \
      --output text 2>/dev/null || echo "UNKNOWN")

    STATUS_LINE+="  ${SHORT:0:8}…: $STATUS\n"
    if [[ "$STATUS" != "STOPPED" ]]; then
      ALL_DONE=false
    fi
  done

  echo -e "[$(date -u +%H:%M:%SZ)] Task statuses:\n$STATUS_LINE"

  if $ALL_DONE; then
    echo "[launcher] All tasks finished."
    break
  fi

  sleep 30
done

# ---------------------------------------------------------------------------
# Print CloudWatch log tail command for each task
# ---------------------------------------------------------------------------

echo ""
echo "[launcher] View logs per task:"
for ARN in "${TASK_ARNS[@]}"; do
  TASK_ID="${ARN##*/}"
  echo "  aws logs get-log-events --log-group /ecs/itsa-testing-setup-dev-k6 \\"
  echo "    --log-stream-name ecs/k6/$TASK_ID --region $AWS_REGION --output text"
done
