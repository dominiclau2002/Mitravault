package com.scrooge.transaction.repository;

import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import com.scrooge.transaction.outbox.OutboxEntry;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Slf4j
@Repository
@RequiredArgsConstructor
public class TransactionRepository {

    private final DynamoDbClient dynamoDbClient;

    @Value("${aws.dynamodb.table-name}")
    private String tableName;

    @Value("${aws.dynamodb.outbox-table-name:transaction_outbox}")
    private String outboxTableName;

    private static final String ATTR_ID                = "transaction_id";
    private static final String ATTR_CLIENT_ID         = "client_id";
    private static final String ATTR_ACCOUNT_ID        = "account_id";
    private static final String ATTR_AGENT_ID          = "agent_id";
    private static final String ATTR_TYPE              = "type";
    private static final String ATTR_AMOUNT            = "amount";
    private static final String ATTR_DATE              = "date";
    private static final String ATTR_STATUS            = "status";
    private static final String ATTR_TIMESTAMP         = "timestamp";
    private static final String ATTR_COUNTRY           = "country";
    private static final String ATTR_RISK_SCORE                = "riskScore";
    private static final String ATTR_TRIGGERED_SIGNALS         = "triggeredSignals";
    private static final String ATTR_AI_EXPLANATION             = "aiExplanation";
    private static final String ATTR_AI_EXPLANATION_GENERATED_AT = "aiExplanationGeneratedAt";

    private static final String GSI_CLIENT_TIME        = "ClientTimeIndex";
    private static final String GSI_GLOBAL_TIME        = "GlobalTimeIndex";
    private static final String ATTR_GLOBAL_PARTITION  = "global_partition";
    private static final String ATTR_GLOBAL_SORT       = "global_sort";
    private static final String GLOBAL_PARTITION_ALL   = "ALL";

    public record GlobalAdminQueryPage(
            List<Transaction> items,
            Map<String, AttributeValue> lastEvaluatedKey) {
    }

    // ── Write ────────────────────────────────────────────────────────────────

    public void save(Transaction transaction) {
        log.debug("Saving transaction id={}", transaction.getTransactionId());
        dynamoDbClient.putItem(PutItemRequest.builder()
                .tableName(tableName)
                .item(toAttributeMap(transaction))
                .build());
    }

    /**
     * Atomically writes the transaction record and its outbox entry using
     * {@code TransactWriteItems}. Either both land in DynamoDB or neither does,
     * ensuring that every persisted transaction has a corresponding audit-log
     * event waiting to be published — even if the process crashes immediately
     * after the write.
     */
    public void saveWithOutbox(Transaction transaction, OutboxEntry outboxEntry) {
        log.debug("Saving transaction id={} with outbox entry outboxId={}",
                transaction.getTransactionId(), outboxEntry.getOutboxId());
        dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                .transactItems(
                        TransactWriteItem.builder()
                                .put(Put.builder()
                                        .tableName(tableName)
                                        .item(toAttributeMap(transaction))
                                        .build())
                                .build(),
                        TransactWriteItem.builder()
                                .put(Put.builder()
                                        .tableName(outboxTableName)
                                        .item(toOutboxAttributeMap(outboxEntry))
                                        .build())
                                .build()
                )
                .build());
    }

    // ── Read ─────────────────────────────────────────────────────────────────

    /**
     * Finds a transaction by its partition key (transaction_id) using a Query,
     * since the table has a composite key and we do not always have the sort key.
     */
    public Optional<Transaction> findById(String id) {
        log.debug("Finding transaction id={}", id);
        var response = dynamoDbClient.query(QueryRequest.builder()
                .tableName(tableName)
                .keyConditionExpression("transaction_id = :id")
                .expressionAttributeValues(Map.of(":id", AttributeValue.fromS(id)))
                .limit(1)
                .build());
        return response.items().isEmpty()
                ? Optional.empty()
                : Optional.of(fromAttributeMap(response.items().get(0)));
    }

    /**
     * Exact lookup by composite primary key (partition + sort).
     * Used by FraudDetectionHandler to merge fields EventBridge may omit from {@code detail}.
     */
    public Optional<Transaction> findByTransactionIdAndTimestamp(String transactionId, long timestampEpochMs) {
        var response = dynamoDbClient.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        ATTR_ID, AttributeValue.fromS(transactionId),
                        ATTR_TIMESTAMP, AttributeValue.fromS(String.valueOf(timestampEpochMs))
                ))
                .build());
        if (!response.hasItem() || response.item().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(fromAttributeMap(response.item()));
    }

    public List<Transaction> findByClientId(String clientId) {
        log.debug("Querying transactions for clientId={}", clientId);
        var response = dynamoDbClient.query(QueryRequest.builder()
                .tableName(tableName)
                .indexName(GSI_CLIENT_TIME)
                .keyConditionExpression("client_id = :clientId")
                .expressionAttributeValues(Map.of(
                        ":clientId", AttributeValue.fromS(clientId)
                ))
                .build());
        return response.items().stream().map(this::fromAttributeMap).toList();
    }

    /**
     * Returns the last {@code limit} transactions for a client ordered by
     * timestamp DESC. Uses the ClientTimeIndex GSI (partition=client_id, sort=timestamp).
     * Used by FraudDetectionHandler to build the anomaly-detection baseline.
     */
    public List<Transaction> findRecentByClientId(String clientId, int limit) {
        log.debug("Querying last {} transactions for clientId={} via ClientTimeIndex", limit, clientId);
        var response = dynamoDbClient.query(QueryRequest.builder()
                .tableName(tableName)
                .indexName(GSI_CLIENT_TIME)
                .keyConditionExpression("client_id = :clientId")
                .expressionAttributeValues(Map.of(
                        ":clientId", AttributeValue.fromS(clientId)
                ))
                .scanIndexForward(false)   // DESC — newest first
                .limit(limit)
                .build());
        return response.items().stream().map(this::fromAttributeMap).toList();
    }

    /**
     * Newest-first page across all transactions via {@code GlobalTimeIndex}
     * ({@code global_partition = ALL}). {@code exclusiveStartKey} may be {@code null} or empty.
     */
    public GlobalAdminQueryPage queryGlobalPartitionNewestFirst(int limit,
                                                                Map<String, AttributeValue> exclusiveStartKey) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        var builder = QueryRequest.builder()
                .tableName(tableName)
                .indexName(GSI_GLOBAL_TIME)
                .keyConditionExpression("global_partition = :gp")
                .expressionAttributeValues(Map.of(
                        ":gp", AttributeValue.fromS(GLOBAL_PARTITION_ALL)))
                .scanIndexForward(false)
                .limit(safeLimit);
        if (exclusiveStartKey != null && !exclusiveStartKey.isEmpty()) {
            builder.exclusiveStartKey(exclusiveStartKey);
        }
        var response = dynamoDbClient.query(builder.build());
        List<Transaction> items = response.items().stream().map(this::fromAttributeMap).toList();
        Map<String, AttributeValue> lek = response.lastEvaluatedKey();
        return new GlobalAdminQueryPage(items, lek != null && !lek.isEmpty() ? lek : Map.of());
    }

    /**
     * Returns all transactions currently in PENDING_REVIEW status.
     * Performs a full table scan filtered by status — acceptable at this scale.
     */
    public List<Transaction> findAllPendingReview() {
        log.debug("Scanning for PENDING_REVIEW transactions");
        var response = dynamoDbClient.scan(ScanRequest.builder()
                .tableName(tableName)
                .filterExpression("#s = :status")
                .expressionAttributeNames(Map.of("#s", ATTR_STATUS))
                .expressionAttributeValues(Map.of(
                        ":status", AttributeValue.fromS(TransactionStatus.PENDING_REVIEW.name())
                ))
                .build());
        return response.items().stream().map(this::fromAttributeMap).toList();
    }

    // ── Update ───────────────────────────────────────────────────────────────

    /**
     * Partial update — sets status, riskScore, triggeredSignals on an existing item.
     * Queries first to obtain the sort key (timestamp) needed for the composite key.
     * Called by FraudDetectionHandler and FraudReviewService.
     */
    public void updateFraudFields(String id, TransactionStatus status,
                                   Integer riskScore, String triggeredSignals) {
        log.debug("Updating fraud fields for id={} status={}", id, status);
        Optional<Transaction> existing = findById(id);
        if (existing.isEmpty()) {
            log.warn("updateFraudFields: transaction not found id={}", id);
            return;
        }
        Transaction t = existing.get();
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        ATTR_ID,        AttributeValue.fromS(t.getTransactionId()),
                        ATTR_TIMESTAMP, AttributeValue.fromS(String.valueOf(t.getTimestamp()))
                ))
                .updateExpression("SET #s = :status, riskScore = :rs, triggeredSignals = :ts")
                .expressionAttributeNames(Map.of("#s", ATTR_STATUS))
                .expressionAttributeValues(Map.of(
                        ":status", AttributeValue.fromS(status.name()),
                        ":rs",     riskScore != null
                                        ? AttributeValue.fromN(String.valueOf(riskScore))
                                        : AttributeValue.fromNul(true),
                        ":ts",     triggeredSignals != null
                                        ? AttributeValue.fromS(triggeredSignals)
                                        : AttributeValue.fromNul(true)
                ))
                .build());
    }

    // ── Delete ───────────────────────────────────────────────────────────────

    /**
     * Queries first to obtain the sort key (timestamp) needed for the composite key,
     * then issues a DeleteItem with the full composite key.
     */
    public boolean deleteById(String id) {
        log.debug("Deleting transaction id={}", id);
        Optional<Transaction> existing = findById(id);
        if (existing.isEmpty()) return false;
        Transaction t = existing.get();
        dynamoDbClient.deleteItem(DeleteItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        ATTR_ID,        AttributeValue.fromS(t.getTransactionId()),
                        ATTR_TIMESTAMP, AttributeValue.fromS(String.valueOf(t.getTimestamp()))
                ))
                .build());
        return true;
    }

    public int deleteAllByClientId(String clientId) {
        log.debug("Deleting all transactions for clientId={}", clientId);
        List<Transaction> transactions = findByClientId(clientId);
        for (Transaction t : transactions) {
            dynamoDbClient.deleteItem(DeleteItemRequest.builder()
                    .tableName(tableName)
                    .key(Map.of(
                            ATTR_ID,        AttributeValue.fromS(t.getTransactionId()),
                            ATTR_TIMESTAMP, AttributeValue.fromS(String.valueOf(t.getTimestamp()))
                    ))
                    .build());
        }
        return transactions.size();
    }

    // ── Mapping ──────────────────────────────────────────────────────────────

    private Map<String, AttributeValue> toAttributeMap(Transaction t) {
        Map<String, AttributeValue> map = new HashMap<>();
        map.put(ATTR_ID,        AttributeValue.fromS(t.getTransactionId()));
        map.put(ATTR_CLIENT_ID, AttributeValue.fromS(t.getClientId()));
        if (t.getAccountId() != null && !t.getAccountId().isBlank()) {
            map.put(ATTR_ACCOUNT_ID, AttributeValue.fromS(t.getAccountId()));
        }
        if (t.getAgentId() != null && !t.getAgentId().isBlank()) {
            map.put(ATTR_AGENT_ID, AttributeValue.fromS(t.getAgentId()));
        }
        map.put(ATTR_TYPE,      AttributeValue.fromS(t.getType().name()));
        map.put(ATTR_AMOUNT,    AttributeValue.fromN(t.getAmount().toPlainString()));
        map.put(ATTR_DATE,      AttributeValue.fromS(t.getDate().toString()));
        map.put(ATTR_STATUS,    AttributeValue.fromS(t.getStatus().name()));
        long ts = t.getTimestamp() != null ? t.getTimestamp() : 0L;
        map.put(ATTR_TIMESTAMP, AttributeValue.fromS(String.valueOf(ts)));
        map.put(ATTR_GLOBAL_PARTITION, AttributeValue.fromS(GLOBAL_PARTITION_ALL));
        map.put(ATTR_GLOBAL_SORT, AttributeValue.fromS(globalSortKey(ts, t.getTransactionId())));

        if (t.getCountry() != null) {
            map.put(ATTR_COUNTRY, AttributeValue.fromS(t.getCountry()));
        }
        if (t.getRiskScore() != null) {
            map.put(ATTR_RISK_SCORE, AttributeValue.fromN(String.valueOf(t.getRiskScore())));
        }
        if (t.getTriggeredSignals() != null) {
            map.put(ATTR_TRIGGERED_SIGNALS, AttributeValue.fromS(t.getTriggeredSignals()));
        }
        if (t.getAiExplanation() != null) {
            map.put(ATTR_AI_EXPLANATION, AttributeValue.fromS(t.getAiExplanation()));
        }
        if (t.getAiExplanationGeneratedAt() != null) {
            map.put(ATTR_AI_EXPLANATION_GENERATED_AT,
                    AttributeValue.fromN(String.valueOf(t.getAiExplanationGeneratedAt())));
        }
        return map;
    }

    private static String globalSortKey(long timestampEpochMs, String transactionId) {
        String id = transactionId != null ? transactionId : "";
        return String.format("%020d#%s", timestampEpochMs, id);
    }

    private Map<String, AttributeValue> toOutboxAttributeMap(OutboxEntry entry) {
        Map<String, AttributeValue> map = new HashMap<>();
        map.put("outbox_id",       AttributeValue.fromS(entry.getOutboxId()));
        map.put("created_at",      AttributeValue.fromS(entry.getCreatedAt()));
        map.put("transaction_id",  AttributeValue.fromS(entry.getTransactionId()));
        map.put("client_id",       AttributeValue.fromS(entry.getClientId()));
        if (entry.getAgentId() != null && !entry.getAgentId().isBlank()) {
            map.put("agent_id", AttributeValue.fromS(entry.getAgentId()));
        }
        map.put("payload",  AttributeValue.fromS(entry.getPayload()));
        map.put("status",   AttributeValue.fromS(entry.getStatus()));
        map.put("attempts", AttributeValue.fromN(String.valueOf(entry.getAttempts())));
        return map;
    }

    private Transaction fromAttributeMap(Map<String, AttributeValue> item) {
        return Transaction.builder()
                .transactionId(item.get(ATTR_ID).s())
                .clientId(item.get(ATTR_CLIENT_ID).s())
                .accountId(item.containsKey(ATTR_ACCOUNT_ID)
                        ? item.get(ATTR_ACCOUNT_ID).s() : null)
                .agentId(item.containsKey(ATTR_AGENT_ID)
                        ? item.get(ATTR_AGENT_ID).s() : null)
                .type(TransactionType.valueOf(item.get(ATTR_TYPE).s()))
                .amount(new BigDecimal(item.get(ATTR_AMOUNT).n()))
                .date(LocalDate.parse(item.get(ATTR_DATE).s()))
                .status(TransactionStatus.valueOf(item.get(ATTR_STATUS).s()))
                .timestamp(item.containsKey(ATTR_TIMESTAMP)
                        ? Long.parseLong(item.get(ATTR_TIMESTAMP).s()) : null)
                .country(item.containsKey(ATTR_COUNTRY)
                        ? item.get(ATTR_COUNTRY).s() : null)
                .riskScore(item.containsKey(ATTR_RISK_SCORE)
                        ? Integer.parseInt(item.get(ATTR_RISK_SCORE).n()) : null)
                .triggeredSignals(item.containsKey(ATTR_TRIGGERED_SIGNALS)
                        ? item.get(ATTR_TRIGGERED_SIGNALS).s() : null)
                .aiExplanation(item.containsKey(ATTR_AI_EXPLANATION)
                        ? item.get(ATTR_AI_EXPLANATION).s() : null)
                .aiExplanationGeneratedAt(item.containsKey(ATTR_AI_EXPLANATION_GENERATED_AT)
                        ? Long.parseLong(item.get(ATTR_AI_EXPLANATION_GENERATED_AT).n()) : null)
                .build();
    }
}
