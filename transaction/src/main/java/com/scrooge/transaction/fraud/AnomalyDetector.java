package com.scrooge.transaction.fraud;

import com.scrooge.transaction.model.Transaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Stateless anomaly detector. Computes three signals against a baseline of
 * the client's last N transactions and returns a {@link FraudAnalysisResult}.
 *
 * <p>All logic is pure Java — no AWS SDK calls — so it is easy to unit-test.
 *
 * <h2>Signals</h2>
 * <ol>
 *   <li><b>Z-score</b>: flags when the new transaction amount is &gt;3σ from baseline mean.</li>
 *   <li><b>Velocity</b>: flags when &gt;5 baseline transactions occurred in the last hour.</li>
 *   <li><b>Geo-shift</b>: flags when the new transaction country differs from ALL of the
 *       client's last 3 transaction countries (simple country-code comparison).</li>
 * </ol>
 *
 * <h2>Scoring</h2>
 * Each triggered signal contributes 33 points to the risk score (max 99 for 3 signals).
 * A clean result scores 0.
 */
public final class AnomalyDetector {

    private static final Logger LOG = Logger.getLogger(AnomalyDetector.class.getName());

    // Thresholds — adjust to tune sensitivity
    private static final double Z_SCORE_THRESHOLD   = 3.0;
    private static final int    VELOCITY_LIMIT      = 5;    // transactions per hour
    private static final int    POINTS_PER_SIGNAL   = 33;

    private AnomalyDetector() {}

    /**
     * Analyses {@code incoming} against {@code baseline} (last N transactions for the client).
     *
     * @param incoming  the new transaction being evaluated (not yet in baseline)
     * @param baseline  ordered list of recent transactions (newest first); may be empty
     * @return analysis result with risk score and triggered signals
     */
    public static FraudAnalysisResult analyse(Transaction incoming, List<Transaction> baseline) {
        Set<FraudSignal> signals = EnumSet.noneOf(FraudSignal.class);

        if (!baseline.isEmpty()) {
            if (isZScoreAnomaly(incoming, baseline)) {
                signals.add(FraudSignal.Z_SCORE);
                LOG.info(() -> "Z-score anomaly for clientId=" + incoming.getClientId()
                        + " txId=" + incoming.getTransactionId());
            }

            if (isVelocityAnomaly(baseline)) {
                signals.add(FraudSignal.VELOCITY);
                LOG.info(() -> "Velocity anomaly for clientId=" + incoming.getClientId());
            }

            if (isGeoShiftAnomaly(incoming, baseline)) {
                signals.add(FraudSignal.GEO_SHIFT);
                LOG.info(() -> "Geo-shift anomaly for clientId=" + incoming.getClientId()
                        + " country=" + incoming.getCountry());
            }
        } else {
            // No history — cannot evaluate anomalies for a brand-new client
            LOG.info(() -> "No baseline for clientId=" + incoming.getClientId() + "; skipping anomaly check");
        }

        int score = signals.size() * POINTS_PER_SIGNAL;

        return FraudAnalysisResult.builder()
                .riskScore(score)
                .triggeredSignals(signals)
                .build();
    }

    // ── Signal implementations ────────────────────────────────────────────────

    /**
     * Z-score: compares incoming amount against mean ± stddev of baseline amounts.
     * Returns true when |z| > Z_SCORE_THRESHOLD.
     */
    static boolean isZScoreAnomaly(Transaction incoming, List<Transaction> baseline) {
        if (baseline.size() < 2) return false;  // need at least 2 points for stddev

        double[] amounts = baseline.stream()
                .map(Transaction::getAmount)
                .mapToDouble(BigDecimal::doubleValue)
                .toArray();

        double mean   = Arrays.stream(amounts).average().orElse(0);
        double stddev = stddev(amounts, mean);

        if (stddev == 0) return false;  // all amounts identical — no anomaly possible

        double incomingAmount = incoming.getAmount().doubleValue();
        double z = Math.abs((incomingAmount - mean) / stddev);

        LOG.fine(() -> String.format("Z-score=%.2f (mean=%.2f stddev=%.2f) for txId=%s",
                z, mean, stddev, incoming.getTransactionId()));

        return z > Z_SCORE_THRESHOLD;
    }

    /**
     * Velocity: counts how many baseline transactions occurred in the last hour.
     * Returns true when count > VELOCITY_LIMIT.
     */
    static boolean isVelocityAnomaly(List<Transaction> baseline) {
        long oneHourAgoMs = Instant.now().minusSeconds(3600).toEpochMilli();

        long recentCount = baseline.stream()
                .filter(t -> t.getTimestamp() != null && t.getTimestamp() >= oneHourAgoMs)
                .count();

        LOG.fine(() -> "Velocity count in last hour: " + recentCount);
        return recentCount > VELOCITY_LIMIT;
    }

    /**
     * Geo-shift: compares incoming country against the last 3 transaction countries.
     * Flags if the incoming country does not appear in any of the last 3.
     *
     * <p>Uses country codes (e.g. "SG", "US") rather than coordinates.
     * Null/blank countries are treated as matching (no false positives).
     */
    static boolean isGeoShiftAnomaly(Transaction incoming, List<Transaction> baseline) {
        if (incoming.getCountry() == null || incoming.getCountry().isBlank()) return false;

        Set<String> recentCountries = baseline.stream()
                .limit(3)
                .map(Transaction::getCountry)
                .filter(c -> c != null && !c.isBlank())
                .collect(Collectors.toSet());

        if (recentCountries.isEmpty()) return false;  // no country history — skip

        return !recentCountries.contains(incoming.getCountry());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static double stddev(double[] values, double mean) {
        double variance = Arrays.stream(values)
                .map(v -> Math.pow(v - mean, 2))
                .average()
                .orElse(0);
        return Math.sqrt(variance);
    }
}
