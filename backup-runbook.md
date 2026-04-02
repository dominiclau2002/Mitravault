# Backup & Restore Runbook

## Overview

AWS Backup is configured to automatically snapshot all critical data stores daily. This document covers how to monitor backups, verify they are running, and restore data in the event of an incident.

**Resources covered:**
- DynamoDB: `table-accounts`, `table-logs`, `table-users`, `table-transactions`
- RDS Aurora: `itsa-testing-setup-dev-aurora`

**Schedule:** Daily at 02:00 UTC (10:00 SGT)
**Retention:** 30 days — recovery points older than 30 days are automatically deleted

---

## Where to Find Everything

All backup operations live in the AWS Console under **AWS Backup** (ap-southeast-1).

| What you want | Where to go |
|---|---|
| See all backup jobs and their status | AWS Backup → Jobs |
| See all stored snapshots | AWS Backup → Vaults → `itsa-testing-setup-dev-backup-vault` |
| See which resources are covered | AWS Backup → Backup plans → `itsa-testing-setup-dev-backup-plan` → scroll to Resource assignments |
| See which resources have been backed up | AWS Backup → Protected resources |
| Trigger a manual backup | AWS Backup → Protected resources → select resource → Create on-demand backup |
| Restore from a snapshot | AWS Backup → Vaults → select recovery point → Restore |

---

## Checking That Backups Are Running

1. Go to **AWS Backup → Jobs**
2. Filter by **Backup jobs**
3. You should see a completed job for each resource every day after 02:00 UTC
4. If any job shows **Failed**, check the error message and verify the resource still exists

> **Note:** The Protected Resources page only shows resources that have had at least one backup job run. After the first scheduled run at 02:00 UTC, all 5 resources will appear there.

---

## Triggering a Manual Backup

Use this when you want a snapshot before a major deployment or data migration.

1. Go to **AWS Backup → Protected resources**
2. Click the resource you want to back up
3. Click **Create on-demand backup** (top right)
4. Select vault: `itsa-testing-setup-dev-backup-vault`
5. Leave retention as default (30 days) or set a custom value
6. Click **Create on-demand backup**
7. Go to **Jobs** to monitor progress — it typically completes within 1–2 minutes for DynamoDB

---

## Restoring from a Backup

> **Important:** AWS Backup always restores to a **new** resource. It never overwrites the existing table or cluster. After restoring, you must update your application config to point at the new resource name.

### Restoring a DynamoDB Table

1. Go to **AWS Backup → Vaults → `itsa-testing-setup-dev-backup-vault`**
2. Find the recovery point for the table you want to restore (filter by resource name)
3. Click the recovery point → **Restore**
4. Enter a new table name (e.g. `itsa-testing-setup-dev-table-users-restored`)
5. Click **Restore backup**
6. Go to **Jobs → Restore jobs** to monitor progress
7. Once complete, verify the restored table has the expected data in DynamoDB
8. Update the relevant Lambda environment variable or ECS task definition to point at the new table name

### Restoring RDS Aurora

1. Go to **AWS Backup → Vaults → `itsa-testing-setup-dev-backup-vault`**
2. Find the recovery point for `itsa-testing-setup-dev-aurora`
3. Click the recovery point → **Restore**
4. Enter a new cluster identifier (e.g. `itsa-testing-setup-dev-aurora-restored`)
5. Select the same VPC, subnet group, and security group as the original cluster
6. Click **Restore backup**
7. Once complete, update the `rds_cluster_endpoint` in your ECS task definitions to point at the new cluster endpoint
8. Redeploy ECS services to pick up the new endpoint

---

## Recovery Time & Data Loss Expectations

| Scenario | Expected RTO | Expected RPO |
|---|---|---|
| DynamoDB table corrupted or accidentally deleted | ~5 minutes to restore | Up to 24 hours (last backup), or any second in last 35 days via PITR |
| RDS Aurora corrupted | ~15–30 minutes to restore cluster | Up to 24 hours (last backup) |
| Accidental row-level deletion (DynamoDB) | ~5 minutes | Any second in last 35 days via DynamoDB PITR |

> DynamoDB Point-in-Time Recovery (PITR) is enabled independently on all tables — this allows restoration to any specific second within the last 35 days, not just the daily backup snapshots.

---

## Vault Details

| Property | Value |
|---|---|
| Vault name | `itsa-testing-setup-dev-backup-vault` |
| Region | ap-southeast-1 (Singapore) |
| Encryption | Customer-managed KMS key (`alias/itsa-testing-setup-dev-backup`) |
| Retention | 30 days |
