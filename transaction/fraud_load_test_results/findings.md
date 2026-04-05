# Fraud Detection Stress Test — Findings Report

**Date:** 2026-04-05
**Tester:** daikon-radish

---

## Setup

| Parameter | Value |
|---|---|
| Transactions uploaded | 100 |
| Client ID | 100 |
| Type | Withdrawal |
| Amount range | $200 – $900 (normal, matching client baseline) |
| Countries | 30 rotating non-IN countries (CN, NG, PK, UA, BR, MX, TR, ...) |
| Dates | Spread across 2026-03-25 to 2026-04-05 |
| Target signal | GEO_SHIFT (client baseline country: IN) |
| S3 bucket | `itsa-testing-setup-dev-bucket-sftp` |
| DynamoDB table | `itsa-testing-setup-dev-table-transactions` |

---

## Timeline (UTC)

| Time (UTC) | Event |
|---|---|
| 14:20:18 | CSV uploaded to S3 |
| 14:24:46.024Z | S3 ingest Lambda completed — 100 rows written to DynamoDB |
| 14:24:56 | First AI explanation generated |
| 14:25:12.319Z | Last AI explanation generated |

---

## Results

| Metric | Value |
|---|---|
| Ingestion latency (S3 → DynamoDB) | ~4.5 min (S3 ingest Lambda schedule) |
| Rule-based detection (100 tx) | < 20s |
| Transactions with signals fired | 91 / 100 |
| Signal breakdown | 91 VELOCITY + GEO_SHIFT, 9 VELOCITY only |
| **AI explanations generated** | **91** |
| **AI explainer total time** | **26 seconds** |
| **AI explainer throughput** | **~3.5 tx/s** |

---

## Key Findings

### 1. Ingestion latency is schedule-bound (~4.5 min)
The S3 ingest Lambda runs on a fixed polling interval. All 100 transactions arrived in DynamoDB in a single batch. This is expected and not a performance concern.

### 2. AI explainer processed 91 transactions in 26 seconds (~3.5 tx/s)
From the moment ingestion completed (`14:24:46Z`) to the last Bedrock response (`14:25:12Z`), all 91 flagged transactions received a full AI explanation. This includes Bedrock LLM calls with full transaction context and historical analysis.

---

## Files

| File | Description |
|---|---|
| `measure_stress.py` | Polling measurement script used to track ingestion and detection phases |
| `stress_test_100.csv` | The 100 transactions uploaded for this test |
| `findings.md` | This report |
