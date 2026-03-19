package com.scrooge.transaction.controller;

import com.scrooge.transaction.dto.FraudReviewDto.PendingResponse;
import com.scrooge.transaction.dto.FraudReviewDto.ResolveRequest;
import com.scrooge.transaction.service.FraudReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST endpoints for the agent fraud detection review workflow.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>{@code GET  /api/fraud/pending}        — list all PENDING_REVIEW transactions (sorted by risk DESC)</li>
 *   <li>{@code POST /api/fraud/{id}/flag}       — test-only: manually flag a transaction as PENDING_REVIEW</li>
 *   <li>{@code POST /api/fraud/{id}/resolve}    — approve, block, or SMS-notify on a flagged transaction</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/api/fraud")
@RequiredArgsConstructor
public class FraudReviewController {

    private final FraudReviewService fraudReviewService;

    /**
     * Returns all transactions awaiting agent review, sorted by risk score descending.
     */
    @GetMapping("/pending")
    public ResponseEntity<List<PendingResponse>> getPendingReviews() {
        log.info("GET /api/fraud/pending");
        return ResponseEntity.ok(fraudReviewService.getPendingReviews());
    }

    /**
     * TEST/DEBUG endpoint — manually flags a transaction as PENDING_REVIEW.
     * Simulates what FraudDetectionHandler does, without needing the Lambda deployed.
     * Body: { "riskScore": 66, "signals": "Z_SCORE,VELOCITY" }
     */
    @PostMapping("/{id}/flag")
    public ResponseEntity<Void> flag(
            @PathVariable String id,
            @RequestBody Map<String, Object> body) {
        int riskScore   = (int) body.getOrDefault("riskScore", 33);
        String signals  = (String) body.getOrDefault("signals", "");
        log.info("POST /api/fraud/{}/flag — riskScore={} signals={}", id, riskScore, signals);
        fraudReviewService.flagForTesting(id, riskScore, signals);
        return ResponseEntity.ok().build();
    }

    /**
     * Resolves a flagged transaction.
     * Valid actions: {@code APPROVE}, {@code BLOCK}, {@code SMS_NOTIFY}
     */
    @PostMapping("/{id}/resolve")
    public ResponseEntity<PendingResponse> resolve(
            @PathVariable String id,
            @Valid @RequestBody ResolveRequest request) {
        log.info("POST /api/fraud/{}/resolve — action={}", id, request.getAction());
        return ResponseEntity.ok(fraudReviewService.resolve(id, request));
    }
}