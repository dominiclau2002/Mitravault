package com.scrooge.transaction.service;

import com.scrooge.transaction.dto.FraudReviewDto.PendingResponse;
import com.scrooge.transaction.dto.FraudReviewDto.ResolveRequest;
import com.scrooge.transaction.dto.FraudReviewDto.ResolveRequest.ResolutionAction;
import com.scrooge.transaction.exception.TransactionNotFoundException;
import com.scrooge.transaction.fraud.FraudAnalysisResult;
import com.scrooge.transaction.fraud.FraudAnalysisResult.RiskLevel;
import com.scrooge.transaction.fraud.SqsFraudQueue;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class FraudReviewService {

    private final TransactionRepository transactionRepository;
    private final SqsFraudQueue         sqsFraudQueue;

    /**
     * Returns all transactions currently in PENDING_REVIEW status,
     * sorted by risk score descending (highest risk first).
     */
    public List<PendingResponse> getPendingReviews() {
        return transactionRepository.findAllPendingReview()
                .stream()
                .sorted((a, b) -> {
                    int ra = a.getRiskScore() != null ? a.getRiskScore() : 0;
                    int rb = b.getRiskScore() != null ? b.getRiskScore() : 0;
                    return Integer.compare(rb, ra); // DESC
                })
                .map(this::toPendingResponse)
                .toList();
    }

    /**
     * Processes an agent's resolution decision for a flagged transaction.
     *
     * <ul>
     *   <li>APPROVE  → status = APPROVED</li>
     *   <li>BLOCK    → status = REJECTED</li>
     *   <li>SMS_NOTIFY → status = PENDING (client notified, awaiting confirmation)</li>
     * </ul>
     *
     * In all cases the SQS message is deleted so the queue stays clean.
     */
    public PendingResponse resolve(String transactionId, ResolveRequest request) {
        Transaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));

        if (tx.getStatus() != TransactionStatus.PENDING_REVIEW) {
            throw new IllegalStateException(
                    "Transaction " + transactionId + " is not in PENDING_REVIEW state (current: " + tx.getStatus() + ")");
        }

        TransactionStatus newStatus = switch (request.getAction()) {
            case APPROVE      -> TransactionStatus.APPROVED;
            case BLOCK        -> TransactionStatus.REJECTED;
            case EMAIL_NOTIFY -> TransactionStatus.PENDING; // agent notified client via email, awaiting action
        };

        transactionRepository.updateFraudFields(
                transactionId, newStatus, tx.getRiskScore(), tx.getTriggeredSignals());

        log.info("Fraud review resolved — txId={} action={} newStatus={}",
                transactionId, request.getAction(), newStatus);

        // Delete the SQS message so it doesn't reappear in the queue.
        // Note: in a real system the SQS receipt handle would be stored on the record.
        // For now we call deleteMessage with the transaction ID as a placeholder;
        // wire in the actual receipt handle when you connect real SQS polling.
        sqsFraudQueue.deleteMessage(transactionId);

        tx.setStatus(newStatus);
        return toPendingResponse(tx);
    }

    // ── Mapping ───────────────────────────────────────────────────────────────

    private PendingResponse toPendingResponse(Transaction t) {
        String riskLevel = null;
        if (t.getRiskScore() != null) {
            riskLevel = computeRiskLevel(t.getRiskScore()).name();
        }
        return PendingResponse.builder()
                .id(t.getTransactionId())
                .clientId(t.getClientId())
                .agentId(t.getAgentId())
                .type(t.getType())
                .amount(t.getAmount())
                .date(t.getDate())
                .status(t.getStatus())
                .country(t.getCountry())
                .createdAt(t.getTimestamp())
                .riskScore(t.getRiskScore())
                .riskLevel(riskLevel)
                .triggeredSignals(t.getTriggeredSignals())
                .build();
    }

    private RiskLevel computeRiskLevel(int score) {
        if (score <= 33) return RiskLevel.LOW;
        if (score <= 66) return RiskLevel.MEDIUM;
        return RiskLevel.HIGH;
    }

    /**
     * TEST-ONLY: directly marks a transaction as PENDING_REVIEW with given fraud fields.
     * Called by the /api/fraud/{id}/flag debug endpoint.
     */
    public void flagForTesting(String transactionId, int riskScore, String signals) {
        transactionRepository.findById(transactionId)
                .orElseThrow(() -> new com.scrooge.transaction.exception.TransactionNotFoundException(transactionId));
        transactionRepository.updateFraudFields(
                transactionId,
                com.scrooge.transaction.model.Transaction.TransactionStatus.PENDING_REVIEW,
                riskScore,
                signals);
        log.info("Flagged for testing — txId={} riskScore={} signals={}", transactionId, riskScore, signals);
    }

}