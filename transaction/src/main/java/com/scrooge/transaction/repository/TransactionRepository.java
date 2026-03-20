package com.scrooge.transaction.repository;

import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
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

    private static final String ATTR_ID               = "id";
    private static final String ATTR_CLIENT_ID        = "clientId";
    private static final String ATTR_TYPE             = "type";
    private static final String ATTR_AMOUNT           = "amount";
    private static final String ATTR_DATE             = "date";
    private static final String ATTR_STATUS           = "status";
    private static final String ATTR_CREATED_AT       = "createdAt";
    private static final String ATTR_COUNTRY          = "country";
    private static final String ATTR_RISK_SCORE       = "riskScore";
    private static final String ATTR_TRIGGERED_SIGNALS = "triggeredSignals";

    private static final String GSI_CLIENT_ID         = "clientId-index";
    private static final String GSI_CLIENT_TIME       = "ClientTimeIndex";

    // ── Write ────────────────────────────────────────────────────────────────

    public void save(Transaction transaction) {
        log.debug("Saving transaction id={}", transaction.getId());
        dynamoDbClient.putItem(PutItemRequest.builder()
                .tableName(tableName)
                .item(toAttributeMap(transaction))
                .build());
    }

    // ── Read ─────────────────────────────────────────────────────────────────

    public Optional<Transaction> findById(String id) {
        log.debug("Finding transaction id={}", id);
        var response = dynamoDbClient.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(ATTR_ID, AttributeValue.fromS(id)))
                .build());
        return response.hasItem() ? Optional.of(fromAttributeMap(response.item())) : Optional.empty();
    }

    public List<Transaction> findByClientId(String clientId) {
        log.debug("Querying transactions for clientId={}", clientId);
        var response = dynamoDbClient.query(QueryRequest.builder()
                .tableName(tableName)
                .indexName(GSI_CLIENT_ID)
                .keyConditionExpression("clientId = :clientId")
                .expressionAttributeValues(Map.of(
                        ":clientId", AttributeValue.fromS(clientId)
                ))
                .build());
        return response.items().stream().map(this::fromAttributeMap).toList();
    }

    /**
     * Returns the last {@code limit} transactions for a client ordered by
     * createdAt DESC. Uses the ClientTimeIndex GSI (partition=clientId, sort=createdAt).
     * Used by FraudDetectionHandler to build the anomaly-detection baseline.
     */
    public List<Transaction> findRecentByClientId(String clientId, int limit) {
        log.debug("Querying last {} transactions for clientId={} via ClientTimeIndex", limit, clientId);
        var response = dynamoDbClient.query(QueryRequest.builder()
                .tableName(tableName)
                .indexName(GSI_CLIENT_TIME)
                .keyConditionExpression("clientId = :clientId")
                .expressionAttributeValues(Map.of(
                        ":clientId", AttributeValue.fromS(clientId)
                ))
                .scanIndexForward(false)   // DESC — newest first
                .limit(limit)
                .build());
        return response.items().stream().map(this::fromAttributeMap).toList();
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
     * Called by FraudDetectionHandler and FraudReviewService.
     */
    public void updateFraudFields(String id, TransactionStatus status,
                                   Integer riskScore, String triggeredSignals) {
        log.debug("Updating fraud fields for id={} status={}", id, status);
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(ATTR_ID, AttributeValue.fromS(id)))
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

    public boolean deleteById(String id) {
        log.debug("Deleting transaction id={}", id);
        if (findById(id).isEmpty()) return false;
        dynamoDbClient.deleteItem(DeleteItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(ATTR_ID, AttributeValue.fromS(id)))
                .build());
        return true;
    }

    // ── Mapping ──────────────────────────────────────────────────────────────

    private Map<String, AttributeValue> toAttributeMap(Transaction t) {
        Map<String, AttributeValue> map = new HashMap<>();
        map.put(ATTR_ID,        AttributeValue.fromS(t.getId()));
        map.put(ATTR_CLIENT_ID, AttributeValue.fromS(t.getClientId()));
        map.put(ATTR_TYPE,      AttributeValue.fromS(t.getType().name()));
        map.put(ATTR_AMOUNT,    AttributeValue.fromN(t.getAmount().toPlainString()));
        map.put(ATTR_DATE,      AttributeValue.fromS(t.getDate().toString()));
        map.put(ATTR_STATUS,    AttributeValue.fromS(t.getStatus().name()));

        if (t.getCreatedAt() != null) {
            map.put(ATTR_CREATED_AT, AttributeValue.fromN(String.valueOf(t.getCreatedAt())));
        }
        if (t.getCountry() != null) {
            map.put(ATTR_COUNTRY, AttributeValue.fromS(t.getCountry()));
        }
        if (t.getRiskScore() != null) {
            map.put(ATTR_RISK_SCORE, AttributeValue.fromN(String.valueOf(t.getRiskScore())));
        }
        if (t.getTriggeredSignals() != null) {
            map.put(ATTR_TRIGGERED_SIGNALS, AttributeValue.fromS(t.getTriggeredSignals()));
        }
        return map;
    }

    private Transaction fromAttributeMap(Map<String, AttributeValue> item) {
        return Transaction.builder()
                .id(item.get(ATTR_ID).s())
                .clientId(item.get(ATTR_CLIENT_ID).s())
                .type(TransactionType.valueOf(item.get(ATTR_TYPE).s()))
                .amount(new BigDecimal(item.get(ATTR_AMOUNT).n()))
                .date(LocalDate.parse(item.get(ATTR_DATE).s()))
                .status(TransactionStatus.valueOf(item.get(ATTR_STATUS).s()))
                .createdAt(item.containsKey(ATTR_CREATED_AT)
                        ? Long.parseLong(item.get(ATTR_CREATED_AT).n()) : null)
                .country(item.containsKey(ATTR_COUNTRY)
                        ? item.get(ATTR_COUNTRY).s() : null)
                .riskScore(item.containsKey(ATTR_RISK_SCORE)
                        ? Integer.parseInt(item.get(ATTR_RISK_SCORE).n()) : null)
                .triggeredSignals(item.containsKey(ATTR_TRIGGERED_SIGNALS)
                        ? item.get(ATTR_TRIGGERED_SIGNALS).s() : null)
                .build();
    }
}