package com.scrooge.transaction.controller;

import com.scrooge.transaction.dto.TransactionDto.AdminListResponse;
import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.dto.TransactionGlobalViewDto;
import com.scrooge.transaction.exception.TransactionAccessException;
import com.scrooge.transaction.service.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
@Tag(name = "Transactions", description = "Create, query, and delete bank transactions")
public class TransactionController {

    private final TransactionService transactionService;
    private static final int MAX_CLIENT_IDS_PER_GLOBAL_VIEW = 200;

    @Operation(
        summary = "Get transactions for a client",
        description = "Returns all transactions belonging to the given clientId, ordered by timestamp descending."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Transactions returned"),
        @ApiResponse(responseCode = "400", description = "Missing or blank clientId parameter"),
    })
    @GetMapping
    public ResponseEntity<List<Response>> getTransactions(
            @Parameter(description = "Bank client ID", required = true, example = "client-123")
            @RequestParam String clientId) {
        log.info("GET /api/v1/transactions?clientId={}", clientId);
        return ResponseEntity.ok(transactionService.getTransactionsByClientId(clientId));
    }

    @Operation(
        summary = "Get transactions for the authenticated agent",
        description = "Returns all transactions associated with the agent whose Cognito sub is in the JWT. AGENT role required."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Transactions returned"),
        @ApiResponse(responseCode = "401", description = "Missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Caller does not have the AGENT role"),
    })
    @GetMapping("/agent")
    public ResponseEntity<List<Response>> getTransactionsForAuthenticatedAgent(JwtAuthenticationToken authentication) {
        Jwt jwt = authentication != null ? authentication.getToken() : null;
        if (jwt == null || !StringUtils.hasText(jwt.getSubject())) {
            throw new TransactionAccessException(HttpStatus.UNAUTHORIZED, "Missing subject claim");
        }
        if (!hasAgentRole(jwt)) {
            throw new TransactionAccessException(HttpStatus.FORBIDDEN, "Role not permitted");
        }

        String agentId = jwt.getSubject();
        log.info("GET /api/v1/transactions/agent agentId={}", agentId);
        return ResponseEntity.ok(transactionService.getTransactionsByAgentId(agentId, jwt.getTokenValue()));
    }

    @Operation(
        summary = "List all transactions (platform admin)",
        description = "Cursor-paged list via GlobalTimeIndex. ADMIN or ROOT_ADMIN Cognito group required."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Page returned"),
        @ApiResponse(responseCode = "400", description = "Invalid cursor"),
        @ApiResponse(responseCode = "401", description = "Missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Caller is not ADMIN or ROOT_ADMIN"),
    })
    @GetMapping("/admin")
    public ResponseEntity<AdminListResponse> listTransactionsForAdmin(
            JwtAuthenticationToken authentication,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor) {
        Jwt jwt = authentication != null ? authentication.getToken() : null;
        if (jwt == null || !StringUtils.hasText(jwt.getSubject())) {
            throw new TransactionAccessException(HttpStatus.UNAUTHORIZED, "Missing subject claim");
        }
        if (!hasAdminOrRootRole(jwt)) {
            throw new TransactionAccessException(HttpStatus.FORBIDDEN, "Role not permitted");
        }
        log.info("GET /api/v1/transactions/admin limit={}", limit);
        return ResponseEntity.ok(transactionService.listTransactionsForAdmin(limit, cursor));
    }

    @Operation(
        summary = "Global transaction view for platform admins",
        description = "Same payload as /global-view but scopes data via GlobalTimeIndex (no clientId list). "
            + "ADMIN or ROOT_ADMIN required."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Global view data returned"),
        @ApiResponse(responseCode = "401", description = "Missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Caller is not ADMIN or ROOT_ADMIN"),
    })
    @GetMapping("/admin/global-view")
    public ResponseEntity<TransactionGlobalViewDto.Response> getAdminGlobalView(
            JwtAuthenticationToken authentication,
            @Parameter(description = "Transaction type filter: D (Deposit) or W (Withdrawal)")
            @RequestParam(required = false) String type,
            @Parameter(description = "Start date filter (ISO 8601)", example = "2025-01-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @Parameter(description = "End date filter (ISO 8601)", example = "2025-12-31")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @Parameter(description = "Minimum transaction amount (inclusive)")
            @RequestParam(required = false) BigDecimal minAmount,
            @Parameter(description = "Maximum transaction amount (inclusive)")
            @RequestParam(required = false) BigDecimal maxAmount,
            @Parameter(description = "Maximum number of flow items to return (default 500)")
            @RequestParam(defaultValue = "500") Integer limit
    ) {
        Jwt jwt = authentication != null ? authentication.getToken() : null;
        if (jwt == null || !StringUtils.hasText(jwt.getSubject())) {
            throw new TransactionAccessException(HttpStatus.UNAUTHORIZED, "Missing subject claim");
        }
        if (!hasAdminOrRootRole(jwt)) {
            throw new TransactionAccessException(HttpStatus.FORBIDDEN, "Role not permitted");
        }
        log.info("GET /api/v1/transactions/admin/global-view type={} dateFrom={} dateTo={} limit={}",
                type, dateFrom, dateTo, limit);
        return ResponseEntity.ok(transactionService.getAdminGlobalViewData(
                type,
                dateFrom,
                dateTo,
                minAmount,
                maxAmount,
                limit
        ));
    }

    @Operation(
        summary = "Global transaction view (geo + summary)",
        description = "Aggregates transactions across up to 200 client IDs. Returns a summary, Cesium terrain config, "
            + "and a list of geo-located transaction flows for the 3D map visualisation. "
            + "Supports optional filters: type (D/W), date range, and amount range."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Global view data returned"),
        @ApiResponse(responseCode = "400", description = "No valid clientIds supplied or more than 200 provided"),
    })
    @GetMapping("/global-view")
    public ResponseEntity<TransactionGlobalViewDto.Response> getGlobalView(
            @Parameter(description = "One or more bank client IDs (max 200)", required = true)
            @RequestParam(name = "clientId") List<String> clientIds,
            @Parameter(description = "Transaction type filter: D (Deposit) or W (Withdrawal)")
            @RequestParam(required = false) String type,
            @Parameter(description = "Start date filter (ISO 8601)", example = "2025-01-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @Parameter(description = "End date filter (ISO 8601)", example = "2025-12-31")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @Parameter(description = "Minimum transaction amount (inclusive)")
            @RequestParam(required = false) BigDecimal minAmount,
            @Parameter(description = "Maximum transaction amount (inclusive)")
            @RequestParam(required = false) BigDecimal maxAmount,
            @Parameter(description = "Maximum number of flow items to return (default 500)")
            @RequestParam(defaultValue = "500") Integer limit
    ) {
        if (clientIds == null || clientIds.stream().noneMatch(StringUtils::hasText)) {
            return ResponseEntity.badRequest().build();
        }

        if (clientIds.size() > MAX_CLIENT_IDS_PER_GLOBAL_VIEW) {
            return ResponseEntity.badRequest().build();
        }

        log.info("GET /api/v1/transactions/global-view clientIds={} type={} dateFrom={} dateTo={} limit={}",
                clientIds.size(), type, dateFrom, dateTo, limit);

        return ResponseEntity.ok(transactionService.getGlobalViewData(
                clientIds,
                type,
                dateFrom,
                dateTo,
                minAmount,
                maxAmount,
                limit
        ));
    }

    @Operation(summary = "Get a transaction by ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Transaction found"),
        @ApiResponse(responseCode = "404", description = "Transaction not found"),
    })
    @GetMapping("/{id}")
    public ResponseEntity<Response> getTransactionById(
            @Parameter(description = "Transaction ID", required = true)
            @PathVariable String id) {
        log.info("GET /api/v1/transactions/{}", id);
        return ResponseEntity.ok(transactionService.getTransactionById(id));
    }

    @Operation(
        summary = "Create a transaction",
        description = "Persists a new transaction and asynchronously runs anomaly detection via the fraud Lambda."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Transaction created"),
        @ApiResponse(responseCode = "400", description = "Validation error — see message for details"),
    })
    @PostMapping
    public ResponseEntity<Response> createTransaction(
            @Valid @RequestBody CreateRequest request) {
        log.info("POST /api/v1/transactions — clientId={}", request.getClientId());
        return ResponseEntity.status(HttpStatus.CREATED).body(transactionService.createTransaction(request));
    }

    @Operation(summary = "Delete a transaction by ID")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Transaction deleted"),
        @ApiResponse(responseCode = "404", description = "Transaction not found"),
    })
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTransaction(
            @Parameter(description = "Transaction ID", required = true)
            @PathVariable String id) {
        log.info("DELETE /api/v1/transactions/{}", id);
        transactionService.deleteTransaction(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(
        summary = "Delete all transactions for a client",
        description = "Bulk-deletes every transaction belonging to the given clientId. Used by the GDPR erasure flow."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Transactions deleted"),
    })
    @DeleteMapping("/client/{clientId}")
    public ResponseEntity<Void> deleteTransactionsByClientId(
            @Parameter(description = "Bank client ID", required = true)
            @PathVariable String clientId,
            @RequestHeader(value = "X-Erasure-Request-Id", required = false) String erasureRequestId) {
        log.info("DELETE /api/v1/transactions/client/{} erasureRequestId={}", clientId, erasureRequestId);
        transactionService.deleteAllByClientId(clientId, erasureRequestId);
        return ResponseEntity.noContent().build();
    }

    private boolean hasAgentRole(Jwt jwt) {
        Object groups = jwt.getClaims().get("cognito:groups");

        if (groups instanceof Collection<?> values) {
            for (Object value : values) {
                if (value != null && "AGENT".equalsIgnoreCase(String.valueOf(value).trim())) {
                    return true;
                }
            }
            return false;
        }

        if (groups instanceof String text) {
            String[] tokens = text.split(",");
            for (String token : tokens) {
                if ("AGENT".equalsIgnoreCase(token.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasAdminOrRootRole(Jwt jwt) {
        Object groups = jwt.getClaims().get("cognito:groups");

        if (groups instanceof Collection<?> values) {
            for (Object value : values) {
                if (value == null) {
                    continue;
                }
                String g = String.valueOf(value).trim().toUpperCase();
                if ("ADMIN".equals(g) || "ROOT_ADMIN".equals(g)) {
                    return true;
                }
            }
            return false;
        }

        if (groups instanceof String text) {
            for (String token : text.split(",")) {
                String g = token.trim().toUpperCase();
                if ("ADMIN".equals(g) || "ROOT_ADMIN".equals(g)) {
                    return true;
                }
            }
        }
        return false;
    }
}
