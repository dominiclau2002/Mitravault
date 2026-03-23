package com.scrooge.transaction.service;

import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.exception.TransactionNotFoundException;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {

    private final TransactionRepository transactionRepository;

    public Response createTransaction(CreateRequest request) {
        var transaction = Transaction.builder()
                .transactionId(UUID.randomUUID().toString())
                .clientId(request.getClientId())
                .type(request.getType())
                .amount(request.getAmount())
                .date(request.getDate())
                .status(request.getStatus())
                .timestamp(Instant.now().toEpochMilli())
                .country(StringUtils.hasText(request.getCountry()) ? request.getCountry() : "SG")
                .build();

        transactionRepository.save(transaction);
        log.info("Created transaction id={} for clientId={}", transaction.getTransactionId(), transaction.getClientId());
        return toResponse(transaction);
    }

    public Response getTransactionById(String id) {
        return transactionRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new TransactionNotFoundException(id));
    }

    public List<Response> getTransactionsByClientId(String clientId) {
        log.debug("Fetching transactions for clientId={}", clientId);
        return transactionRepository.findByClientId(clientId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public void deleteTransaction(String id) {
        boolean deleted = transactionRepository.deleteById(id);
        if (!deleted) throw new TransactionNotFoundException(id);
        log.info("Deleted transaction id={}", id);
    }

    public Response toResponse(Transaction t) {
        return Response.builder()
                .id(t.getTransactionId())
                .clientId(t.getClientId())
                .type(t.getType())
                .amount(t.getAmount())
                .date(t.getDate())
                .status(t.getStatus())
                .country(t.getCountry())
                .createdAt(t.getTimestamp())
                .riskScore(t.getRiskScore())
                .triggeredSignals(t.getTriggeredSignals())
                .build();
    }
}