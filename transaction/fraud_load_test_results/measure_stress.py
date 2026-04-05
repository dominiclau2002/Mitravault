#!/usr/bin/env python3
"""
Stress test measurement script.
Phase 1: Upload CSV → all 100 stress transactions appear in DynamoDB (ingestion)
Phase 2: All 100 PENDING → all 100 PENDING_REVIEW (fraud detection + AI pipeline)
"""

import boto3, time, datetime, subprocess, sys

TABLE     = "itsa-testing-setup-dev-table-transactions"
BUCKET    = "itsa-testing-setup-dev-bucket-sftp"
S3_KEY    = "transactions/incoming/stress_test_100.csv"
LOCAL_CSV = "C:/Users/USER/Desktop/stress_test_100.csv"
TOTAL     = 100
POLL_SEC  = 10

dynamo = boto3.client("dynamodb", region_name="ap-southeast-1")
s3     = boto3.client("s3",       region_name="ap-southeast-1")

log_lines = []

def log(msg):
    ts = datetime.datetime.now().strftime("%H:%M:%S")
    line = f"[{ts}] {msg}"
    print(line, flush=True)
    log_lines.append(line)

def query_stress_transactions():
    """Query all transactions for client 100 via GSI, filter for stress- prefix."""
    paginator = dynamo.get_paginator("query")
    pages = paginator.paginate(
        TableName=TABLE,
        IndexName="ClientTimeIndex",
        KeyConditionExpression="client_id = :cid",
        ExpressionAttributeValues={":cid": {"S": "100"}},
    )
    items = []
    for page in pages:
        for item in page["Items"]:
            tx_id = item.get("transaction_id", {}).get("S", "")
            if tx_id.startswith("stress-"):
                items.append(item)
    return items

def count_by_status(items):
    counts = {}
    for item in items:
        status = item.get("status", {}).get("S", "UNKNOWN")
        counts[status] = counts.get(status, 0) + 1
    return counts

# ── Upload ────────────────────────────────────────────────────────────────────
log("Uploading stress_test_100.csv to S3...")
upload_start = time.time()
s3.upload_file(LOCAL_CSV, BUCKET, S3_KEY)
upload_end = time.time()
log(f"Upload complete ({upload_end - upload_start:.1f}s). Starting measurement.")
log(f"Polling every {POLL_SEC}s...")
log("")

phase1_done = False
phase1_time = None
phase2_done = False
phase2_time = None

poll_start = time.time()

while True:
    items = query_stress_transactions()
    counts = count_by_status(items)
    total_found = len(items)
    pending_review = counts.get("PENDING_REVIEW", 0)
    pending        = counts.get("PENDING", 0)
    approved       = counts.get("APPROVED", 0)
    elapsed        = time.time() - poll_start

    status_str = ", ".join(f"{k}:{v}" for k, v in sorted(counts.items()))
    log(f"t+{elapsed:5.0f}s | found={total_found:3d} | {status_str}")

    # Phase 1: all 100 ingested (any status)
    if not phase1_done and total_found >= TOTAL:
        phase1_done = True
        phase1_time = elapsed
        log(f">>> PHASE 1 COMPLETE: all {TOTAL} transactions ingested in {phase1_time:.1f}s")

    # Phase 2: all 100 in PENDING_REVIEW
    if phase1_done and not phase2_done and pending_review >= TOTAL:
        phase2_done = True
        phase2_time = elapsed
        log(f">>> PHASE 2 COMPLETE: all {TOTAL} transactions flagged PENDING_REVIEW in {phase2_time:.1f}s")
        log(f">>> Fraud detection pipeline time (after ingestion): {phase2_time - phase1_time:.1f}s")
        break

    if phase2_done:
        break

    # Safety timeout: 30 minutes
    if elapsed > 1800:
        log("TIMEOUT: 30 minutes elapsed, stopping.")
        break

    time.sleep(POLL_SEC)

# ── Summary ───────────────────────────────────────────────────────────────────
log("")
log("=" * 60)
log("RESULTS SUMMARY")
log("=" * 60)
log(f"Transactions uploaded  : {TOTAL}")
log(f"Phase 1 (ingestion)    : {phase1_time:.1f}s" if phase1_time else "Phase 1: incomplete")
log(f"Phase 2 (fraud detect) : {phase2_time:.1f}s total from upload" if phase2_time else "Phase 2: incomplete")
if phase1_time and phase2_time:
    log(f"Pipeline time only     : {phase2_time - phase1_time:.1f}s")
    log(f"Throughput             : {TOTAL / (phase2_time - phase1_time):.1f} tx/s (fraud detection)")
log("=" * 60)

# ── Write MD report ───────────────────────────────────────────────────────────
md_path = "C:/Users/USER/Downloads/stress_test_findings.md"
with open(md_path, "w") as f:
    f.write("# Fraud Detection Stress Test — 100 Transactions\n\n")
    f.write(f"**Date:** {datetime.datetime.now().strftime('%Y-%m-%d')}\n\n")
    f.write("## Setup\n\n")
    f.write("| Parameter | Value |\n|---|---|\n")
    f.write(f"| Transactions | 100 |\n")
    f.write(f"| Client ID | 100 |\n")
    f.write(f"| Type | Withdrawal |\n")
    f.write(f"| Amount range | $50,000 – $99,000 (vs client baseline $100/$800) |\n")
    f.write(f"| Country | RU (vs client baseline IN) |\n")
    f.write(f"| Date | 2026-04-05 (all same day — triggers VELOCITY) |\n")
    f.write(f"| Expected signals | Z_SCORE, VELOCITY, GEO_SHIFT |\n\n")
    f.write("## Results\n\n")
    f.write("| Metric | Value |\n|---|---|\n")
    if phase1_time:
        f.write(f"| Phase 1 — Ingestion (S3 → DynamoDB) | {phase1_time:.1f}s |\n")
    if phase2_time:
        f.write(f"| Phase 2 — Total time from upload | {phase2_time:.1f}s |\n")
    if phase1_time and phase2_time:
        pipeline = phase2_time - phase1_time
        f.write(f"| Fraud detection pipeline only | {pipeline:.1f}s |\n")
        f.write(f"| Throughput | {TOTAL / pipeline:.1f} tx/s |\n")
    f.write("\n## Poll Log\n\n```\n")
    f.write("\n".join(log_lines))
    f.write("\n```\n")

print(f"\nReport written to {md_path}")
