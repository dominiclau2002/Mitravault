package com.scrooge.transaction.fraud;

import lombok.Builder;
import lombok.Data;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Immutable result produced by {@link AnomalyDetector} for a single transaction.
 */
@Data
@Builder
public class FraudAnalysisResult {

    /** 0–100. Higher = more suspicious. */
    private final int riskScore;

    /** Which signals fired. Empty set means no anomaly. */
    @Builder.Default
    private final Set<FraudSignal> triggeredSignals = EnumSet.noneOf(FraudSignal.class);

    public enum RiskLevel { LOW, MEDIUM, HIGH }

    public RiskLevel riskLevel() {
        if (riskScore <= 33) return RiskLevel.LOW;
        if (riskScore <= 66) return RiskLevel.MEDIUM;
        return RiskLevel.HIGH;
    }

    /** Convenience: comma-separated signal names for DynamoDB storage. */
    public String triggeredSignalsAsString() {
        return triggeredSignals.stream()
                .map(Enum::name)
                .collect(Collectors.joining(","));
    }

    public boolean isAnomalous() {
        return !triggeredSignals.isEmpty();
    }
}
