package com.scrooge.transaction.lambda;

import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Shared CSV → DynamoDB ingestion logic.
 *
 * <p>Expected CSV columns: transactionId (optional), clientId, type, amount, date, status,
 * country (optional), accountId (optional), agentId (optional)
 * <p>Attribute names match the live DynamoDB table schema exactly.
 */
final class TransactionIngestHelper {

    private static final Logger LOG = Logger.getLogger(TransactionIngestHelper.class.getName());

    private static final String ATTR_ID               = "transaction_id";
    private static final String ATTR_CLIENT_ID        = "client_id";
    private static final String ATTR_TYPE             = "type";
    private static final String ATTR_AMOUNT           = "amount";
    private static final String ATTR_DATE             = "date";
    private static final String ATTR_STATUS           = "status";
    private static final String ATTR_TIMESTAMP        = "timestamp";
    private static final String ATTR_COUNTRY          = "country";
    private static final String ATTR_ACCOUNT_ID       = "account_id";
    private static final String ATTR_AGENT_ID         = "agent_id";
    private static final String ATTR_GLOBAL_PARTITION = "global_partition";
    private static final String ATTR_GLOBAL_SORT      = "global_sort";
    private static final String GLOBAL_PARTITION_ALL  = "ALL";

    private TransactionIngestHelper() {}

    /**
     * Parses CSV from {@code in}, writes each row to DynamoDB, and returns the
     * successfully written transactions for downstream EventBridge publishing.
     *
     * @return list of transactions successfully written to DynamoDB
     */
    static List<Transaction> ingestStream(InputStream in, DynamoDbClient dynamo,
                                          String tableName, String fileName) {

        LOG.info(() -> String.format("Ingesting %s → table %s", fileName, tableName));

        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));

            String headerLine = reader.readLine();
            if (headerLine == null) {
                LOG.warning(() -> "Empty file: " + fileName);
                return List.of();
            }

            String[] headers = headerLine.split(",");
            int colTransactionId = indexOf(headers, "transactionId");
            int colClientId      = indexOf(headers, "clientId");
            int colType          = indexOf(headers, "type");
            int colAmount        = indexOf(headers, "amount");
            int colDate          = indexOf(headers, "date");
            int colStatus        = indexOf(headers, "status");
            int colCountry       = indexOf(headers, "country");   // optional
            int colAccountId     = indexOf(headers, "accountId"); // optional
            int colAgentId       = indexOf(headers, "agentId");   // optional

            if (colClientId < 0 || colType < 0 || colAmount < 0 || colDate < 0 || colStatus < 0) {
                LOG.severe(() -> "CSV header missing required columns in " + fileName
                        + ". Expected: clientId,type,amount,date,status. Got: " + headerLine);
                return List.of();
            }

            List<Transaction> written = new ArrayList<>();
            String line;
            int lineNum = 1;

            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (line.isBlank()) continue;

                try {
                    String[] cols = line.split(",", -1);

                    String id = (colTransactionId >= 0 && colTransactionId < cols.length
                            && !cols[colTransactionId].isBlank())
                            ? cols[colTransactionId].trim()
                            : UUID.randomUUID().toString();

                    String country = (colCountry >= 0 && colCountry < cols.length
                            && !cols[colCountry].isBlank())
                            ? cols[colCountry].trim()
                            : "SG";  // default to Singapore

                    String accountId = optionalCell(cols, colAccountId);
                    String agentId   = optionalCell(cols, colAgentId);

                    long timestamp = Instant.now().toEpochMilli();

                    Map<String, AttributeValue> item = new HashMap<>();
                    item.put(ATTR_ID,        AttributeValue.fromS(id));
                    item.put(ATTR_CLIENT_ID, AttributeValue.fromS(cols[colClientId].trim()));
                    item.put(ATTR_TYPE,      AttributeValue.fromS(normalizeType(cols[colType].trim()).name()));
                    item.put(ATTR_AMOUNT,    AttributeValue.fromN(new BigDecimal(cols[colAmount].trim()).toPlainString()));
                    item.put(ATTR_DATE,      AttributeValue.fromS(LocalDate.parse(cols[colDate].trim()).toString()));
                    item.put(ATTR_STATUS,    AttributeValue.fromS(normalizeStatus(cols[colStatus].trim()).name()));
                    item.put(ATTR_TIMESTAMP, AttributeValue.fromS(String.valueOf(timestamp)));
                    item.put(ATTR_GLOBAL_PARTITION, AttributeValue.fromS(GLOBAL_PARTITION_ALL));
                    item.put(ATTR_GLOBAL_SORT, AttributeValue.fromS(
                            String.format("%020d#%s", timestamp, id)));
                    item.put(ATTR_COUNTRY,   AttributeValue.fromS(country));
                    if (accountId != null) {
                        item.put(ATTR_ACCOUNT_ID, AttributeValue.fromS(accountId));
                    }
                    if (agentId != null) {
                        item.put(ATTR_AGENT_ID, AttributeValue.fromS(agentId));
                    }

                    dynamo.putItem(PutItemRequest.builder().tableName(tableName).item(item).build());

                    written.add(Transaction.builder()
                            .transactionId(id)
                            .clientId(cols[colClientId].trim())
                            .accountId(accountId)
                            .agentId(agentId)
                            .type(normalizeType(cols[colType].trim()))
                            .amount(new BigDecimal(cols[colAmount].trim()))
                            .date(LocalDate.parse(cols[colDate].trim()))
                            .status(normalizeStatus(cols[colStatus].trim()))
                            .timestamp(timestamp)
                            .country(country)
                            .build());

                } catch (Exception ex) {
                    int num = lineNum;
                    LOG.log(Level.WARNING, ex,
                            () -> String.format("Skipping line %d in %s: %s", num, fileName, ex.getMessage()));
                }
            }

            int total = written.size();
            LOG.info(() -> String.format("Ingested %d rows from %s", total, fileName));
            return written;

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "Failed to ingest " + fileName + ": " + ex.getMessage());
            return List.of();
        }
    }

    /**
     * Parses a single CSV line into a {@link Transaction} object (without writing to DynamoDB).
     * Used by SftpIngestHandler when publishing to EventBridge instead of writing directly.
     */
    static Transaction parseLine(String[] headers, String[] cols) {
        int colTransactionId = indexOf(headers, "transactionId");
        int colClientId      = indexOf(headers, "clientId");
        int colType          = indexOf(headers, "type");
        int colAmount        = indexOf(headers, "amount");
        int colDate          = indexOf(headers, "date");
        int colStatus        = indexOf(headers, "status");
        int colCountry       = indexOf(headers, "country");
        int colAccountId     = indexOf(headers, "accountId");
        int colAgentId       = indexOf(headers, "agentId");

        String id = (colTransactionId >= 0 && colTransactionId < cols.length
                && !cols[colTransactionId].isBlank())
                ? cols[colTransactionId].trim()
                : UUID.randomUUID().toString();

        String country = (colCountry >= 0 && colCountry < cols.length
                && !cols[colCountry].isBlank())
                ? cols[colCountry].trim()
                : "SG";

        String accountId = optionalCell(cols, colAccountId);
        String agentId   = optionalCell(cols, colAgentId);

        return Transaction.builder()
                .transactionId(id)
                .clientId(cols[colClientId].trim())
                .accountId(accountId)
                .agentId(agentId)
                .type(normalizeType(cols[colType].trim()))
                .amount(new BigDecimal(cols[colAmount].trim()))
                .date(LocalDate.parse(cols[colDate].trim()))
                .status(normalizeStatus(cols[colStatus].trim()))
                .timestamp(Instant.now().toEpochMilli())
                .country(country)
                .build();
    }

    static TransactionType normalizeType(String raw) {
        String upper = raw.toUpperCase();
        return switch (upper) {
            case "D", "DEPOSIT"    -> TransactionType.D;
            case "W", "WITHDRAWAL" -> TransactionType.W;
            default -> TransactionType.valueOf(upper);
        };
    }

    static TransactionStatus normalizeStatus(String raw) {
        String upper = raw.toUpperCase();
        return switch (upper) {
            case "COMPLETED", "COMPLETE" -> TransactionStatus.COMPLETED;
            case "PENDING"               -> TransactionStatus.PENDING;
            case "FAILED", "FAIL"        -> TransactionStatus.FAILED;
            default -> TransactionStatus.valueOf(upper);
        };
    }

    static int indexOf(String[] headers, String name) {
        for (int i = 0; i < headers.length; i++) {
            if (headers[i].trim().equalsIgnoreCase(name)) return i;
        }
        return -1;
    }

    /** Trimmed non-empty cell, or null if column missing / blank. */
    static String optionalCell(String[] cols, int colIdx) {
        if (colIdx < 0 || colIdx >= cols.length) {
            return null;
        }
        String v = cols[colIdx].trim();
        return v.isEmpty() ? null : v;
    }
}
