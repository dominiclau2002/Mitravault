package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.scrooge.transaction.fraud.AnomalyDetector;
import com.scrooge.transaction.fraud.FraudAnalysisResult;
import com.scrooge.transaction.fraud.FraudAnalysisResult.RiskLevel;
import com.scrooge.transaction.fraud.SqsFraudQueue;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.repository.TransactionRepository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lambda handler triggered by EventBridge when SftpIngestHandler publishes a
 * {@code transaction-for-review} event.
 *
 * <p>Flow:
 * <ol>
 *   <li>Deserialise the transaction from the EventBridge event detail.</li>
 *   <li>Query ClientTimeIndex GSI for client's last 100 transactions (baseline).</li>
 *   <li>Run {@link AnomalyDetector} — z-score, velocity, geo-shift.</li>
 *   <li>Write transaction to DynamoDB with status APPROVED or PENDING_REVIEW.</li>
 *   <li>If PENDING_REVIEW → enqueue to SQS FraudReviewQueue.</li>
 * </ol>
 *
 * <p>Environment variables (in addition to those in LambdaClientFactory):
 * <ul>
 *   <li>{@code TABLE_NAME}      — DynamoDB table name (default: transactions)</li>
 *   <li>{@code SQS_QUEUE_URL}   — FraudReviewQueue URL (blank = stub mode)</li>
 * </ul>
 */
public class FraudDetectionHandler implements RequestHandler<ScheduledEvent, String> {

    private static final Logger LOG = Logger.getLogger(FraudDetectionHandler.class.getName());
    private static final int    BASELINE_SIZE = 100;

    private final TransactionRepository repository;
    private final SqsFraudQueue         sqsQueue;
    private final ObjectMapper          mapper;

    public FraudDetectionHandler() {
        DynamoDbClient dynamo = LambdaClientFactory.dynamoDbClient();
        // TransactionRepository needs a Spring @Value — we wire table name manually here
        this.repository = buildRepository(dynamo);
        this.sqsQueue   = new SqsFraudQueue();
        this.mapper     = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    /** Package-private constructor for testing. */
    FraudDetectionHandler(TransactionRepository repository, SqsFraudQueue sqsQueue) {
        this.repository = repository;
        this.sqsQueue   = sqsQueue;
        this.mapper     = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Override
    public String handleRequest(ScheduledEvent event, Context context) {
        if (event == null || event.getDetail() == null) {
            LOG.warning("FraudDetectionHandler received null event");
            return "ERROR: null event";
        }

        try {
            // EventBridge stores the detail as Map<String, Object>
            Transaction incoming = parseTransaction(event.getDetail());
            mergePreservedFieldsFromExistingRow(incoming);
            LOG.info(() -> String.format("FraudDetectionHandler — txId=%s clientId=%s amount=%s",
                    incoming.getTransactionId(), incoming.getClientId(), incoming.getAmount()));

            // 1. Fetch baseline — request one extra to account for the incoming
            // transaction already being in DynamoDB (ingest writes before publishing
            // the EventBridge event), then exclude it so it does not skew its own
            // anomaly evaluation.
            List<Transaction> baseline = repository.findRecentByClientId(
                    incoming.getClientId(), BASELINE_SIZE + 1)
                    .stream()
                    .filter(t -> !t.getTransactionId().equals(incoming.getTransactionId()))
                    .limit(BASELINE_SIZE)
                    .collect(java.util.stream.Collectors.toList());

            // 2. Run anomaly detection
            FraudAnalysisResult result = AnomalyDetector.analyse(incoming, baseline);
            LOG.info(() -> String.format("Risk score=%d level=%s signals=%s for txId=%s",
                    result.getRiskScore(), result.riskLevel(),
                    result.triggeredSignalsAsString(), incoming.getTransactionId()));

            // 3. Determine status
            TransactionStatus status = result.riskLevel() == RiskLevel.LOW
                    ? TransactionStatus.APPROVED
                    : TransactionStatus.PENDING_REVIEW;

            // 4. Save transaction with fraud fields
            incoming.setStatus(status);
            incoming.setRiskScore(result.getRiskScore());
            incoming.setTriggeredSignals(result.triggeredSignalsAsString());
            repository.save(incoming);

            // 5. Enqueue if flagged
            if (status == TransactionStatus.PENDING_REVIEW) {
                sqsQueue.enqueue(incoming, result.getRiskScore(), result.triggeredSignalsAsString());
            }

            return String.format("txId=%s status=%s riskScore=%d",
                    incoming.getTransactionId(), status, result.getRiskScore());

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "FraudDetectionHandler failed: " + ex.getMessage());
            return "ERROR: " + ex.getMessage();
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Deserialises the EventBridge event detail map into a {@link Transaction}.
     * SftpIngestHandler serialises using the same ObjectMapper, so field names match.
     */
    @SuppressWarnings("unchecked")
    private Transaction parseTransaction(Map<String, Object> detail) {
        return mapper.convertValue(detail, Transaction.class);
    }

    /**
     * S3 ingest writes {@code account_id} / {@code agent_id}, then this Lambda does a full
     * {@code PutItem}. {@code toAttributeMap} omits null optional fields, which would erase
     * those attributes if EventBridge {@code detail} did not round-trip every property.
     * Reload the row by composite key and copy over any missing values.
     */
    private void mergePreservedFieldsFromExistingRow(Transaction incoming) {
        if (incoming.getTransactionId() == null || incoming.getTimestamp() == null) {
            return;
        }
        Optional<Transaction> existing = repository.findByTransactionIdAndTimestamp(
                incoming.getTransactionId(), incoming.getTimestamp());
        existing.ifPresent(e -> {
            if (isBlank(incoming.getAccountId()) && !isBlank(e.getAccountId())) {
                incoming.setAccountId(e.getAccountId());
            }
            if (isBlank(incoming.getAgentId()) && !isBlank(e.getAgentId())) {
                incoming.setAgentId(e.getAgentId());
            }
        });
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Constructs a {@link TransactionRepository} without Spring context.
     * The table name is read from the TABLE_NAME environment variable.
     */
    private static TransactionRepository buildRepository(DynamoDbClient dynamo) {
        String tableName = LambdaClientFactory.env("DYNAMODB_TABLE_TRANSACTIONS", "transactions");
        TransactionRepository repo = new TransactionRepository(dynamo);
        // Inject @Value field manually (Spring is not running in Lambda)
        try {
            var field = TransactionRepository.class.getDeclaredField("tableName");
            field.setAccessible(true);
            field.set(repo, tableName);
        } catch (Exception e) {
            throw new RuntimeException("Failed to set tableName on TransactionRepository", e);
        }
        return repo;
    }
}
