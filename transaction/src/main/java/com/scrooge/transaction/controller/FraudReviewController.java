package com.scrooge.transaction.controller;

import com.scrooge.transaction.dto.FraudReviewDto.PendingResponse;
import com.scrooge.transaction.dto.FraudReviewDto.ResolveRequest;
import com.scrooge.transaction.service.FraudReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/fraud")
@RequiredArgsConstructor
@Tag(name = "Fraud Review", description = "Agent workflow for reviewing and resolving flagged transactions")
public class FraudReviewController {

    private final FraudReviewService fraudReviewService;

    @Operation(
        summary = "List pending fraud reviews",
        description = "Returns all transactions currently in PENDING_REVIEW status, sorted by risk score descending."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Pending reviews returned"),
    })
    @GetMapping("/pending")
    public ResponseEntity<List<PendingResponse>> getPendingReviews() {
        log.info("GET /api/v1/fraud/pending");
        return ResponseEntity.ok(fraudReviewService.getPendingReviews());
    }

    @Operation(
        summary = "Flag a transaction for review (test/debug only)",
        description = "Manually sets a transaction to PENDING_REVIEW with the given risk score and signals. "
            + "Simulates what the FraudDetectionHandler Lambda does. Not intended for production use."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Transaction flagged"),
        @ApiResponse(responseCode = "404", description = "Transaction not found"),
    })
    @PostMapping("/{id}/flag")
    public ResponseEntity<Void> flag(
            @Parameter(description = "Transaction ID", required = true)
            @PathVariable String id,
            @RequestBody Map<String, Object> body) {
        int riskScore   = (int) body.getOrDefault("riskScore", 33);
        String signals  = (String) body.getOrDefault("signals", "");
        log.info("POST /api/v1/fraud/{}/flag — riskScore={} signals={}", id, riskScore, signals);
        fraudReviewService.flagForTesting(id, riskScore, signals);
        return ResponseEntity.ok().build();
    }

    @Operation(
        summary = "Resolve a flagged transaction",
        description = "Applies an agent decision to a PENDING_REVIEW transaction. "
            + "Valid actions: APPROVE (clears the flag), BLOCK (rejects the transaction), "
            + "EMAIL_NOTIFY (sends an email alert to the client and keeps the transaction pending)."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Transaction resolved"),
        @ApiResponse(responseCode = "400", description = "Invalid or missing action"),
        @ApiResponse(responseCode = "404", description = "Transaction not found"),
    })
    @PostMapping("/{id}/resolve")
    public ResponseEntity<PendingResponse> resolve(
            @Parameter(description = "Transaction ID", required = true)
            @PathVariable String id,
            @Valid @RequestBody ResolveRequest request) {
        log.info("POST /api/v1/fraud/{}/resolve — action={}", id, request.getAction());
        return ResponseEntity.ok(fraudReviewService.resolve(id, request));
    }
}
