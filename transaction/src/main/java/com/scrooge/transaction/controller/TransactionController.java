package com.scrooge.transaction.controller;

import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.dto.TransactionGlobalViewDto;
import com.scrooge.transaction.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
}
