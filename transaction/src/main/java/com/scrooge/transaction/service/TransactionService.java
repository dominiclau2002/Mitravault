package com.scrooge.transaction.service;

import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.exception.TransactionNotFoundException;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {

    private final TransactionRepository transactionRepository;

    public Response createTransaction(CreateRequest request) {
        var transaction = Transaction.builder()
                .id(UUID.randomUUID().toString())
                .clientId(request.getClientId())
                .type(request.getType())
                .amount(request.getAmount())
                .date(request.getDate())
                .status(request.getStatus())
                .build();

        transactionRepository.save(transaction);
        log.info("Created transaction id={} for clientId={}", transaction.getId(), transaction.getClientId());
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

    public void ingestFromS3(String bucketName, String objectKey) {
        log.info("[STUB] S3 ingestion triggered — bucket={} key={}", bucketName, objectKey);
        // TODO:
        // 1. Use S3Client to fetch the object at bucket/key
        // 2. Parse the file (CSV or JSON) into Transaction records
        // 3. Call transactionRepository.save(...) for each record
    }

    private Response toResponse(Transaction t) {
        return Response.builder()
                .id(t.getId())
                .clientId(t.getClientId())
                .type(t.getType())
                .amount(t.getAmount())
                .date(t.getDate())
                .status(t.getStatus())
                .build();
    }
}
