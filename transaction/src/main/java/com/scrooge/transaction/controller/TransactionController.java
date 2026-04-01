package com.scrooge.transaction.controller;

import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.dto.TransactionGlobalViewDto;
import com.scrooge.transaction.exception.TransactionAccessException;
import com.scrooge.transaction.service.TransactionService;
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
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;
    private static final int MAX_CLIENT_IDS_PER_GLOBAL_VIEW = 200;

    @GetMapping
    public ResponseEntity<List<Response>> getTransactions(@RequestParam String clientId) {
        log.info("GET /api/transactions?clientId={}", clientId);
        return ResponseEntity.ok(transactionService.getTransactionsByClientId(clientId));
    }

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
        log.info("GET /api/transactions/agent agentId={}", agentId);
        return ResponseEntity.ok(transactionService.getTransactionsByAgentId(agentId, jwt.getTokenValue()));
    }

    @GetMapping("/global-view")
    public ResponseEntity<TransactionGlobalViewDto.Response> getGlobalView(
            @RequestParam(name = "clientId") List<String> clientIds,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestParam(defaultValue = "500") Integer limit
    ) {
        if (clientIds == null || clientIds.stream().noneMatch(StringUtils::hasText)) {
            return ResponseEntity.badRequest().build();
        }

        if (clientIds.size() > MAX_CLIENT_IDS_PER_GLOBAL_VIEW) {
            return ResponseEntity.badRequest().build();
        }

        log.info("GET /api/transactions/global-view clientIds={} type={} dateFrom={} dateTo={} limit={}",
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

    @GetMapping("/{id}")
    public ResponseEntity<Response> getTransactionById(@PathVariable String id) {
        log.info("GET /api/transactions/{}", id);
        return ResponseEntity.ok(transactionService.getTransactionById(id));
    }

    @PostMapping
    public ResponseEntity<Response> createTransaction(@Valid @RequestBody CreateRequest request) {
        log.info("POST /api/transactions — clientId={}", request.getClientId());
        return ResponseEntity.status(HttpStatus.CREATED).body(transactionService.createTransaction(request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTransaction(@PathVariable String id) {
        log.info("DELETE /api/transactions/{}", id);
        transactionService.deleteTransaction(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/client/{clientId}")
    public ResponseEntity<Void> deleteTransactionsByClientId(@PathVariable String clientId) {
        log.info("DELETE /api/transactions/client/{}", clientId);
        transactionService.deleteAllByClientId(clientId);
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
}
