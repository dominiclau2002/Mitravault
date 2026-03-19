package com.scrooge.transaction.lambda;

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
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Shared CSV → DynamoDB ingestion logic. Works on a generic {@link InputStream}
 * so callers can supply data from SFTP, S3, or a local file — zero duplication.
 *
 * <p>Attribute names match the DynamoDB {@code transactions} table schema:
 * transaction_id (PK), timestamp (SK), client_id (GSI), type, amount, status.
 */
final class TransactionIngestHelper {

    private static final Logger LOG = Logger.getLogger(TransactionIngestHelper.class.getName());

    private static final String ATTR_ID        = "transaction_id";
    private static final String ATTR_CLIENT_ID = "client_id";
    private static final String ATTR_TYPE      = "type";
    private static final String ATTR_AMOUNT    = "amount";
    private static final String ATTR_DATE      = "timestamp";
    private static final String ATTR_STATUS    = "status";

    private TransactionIngestHelper() {}

    /**
     * Parses CSV from {@code in} and writes each row to DynamoDB.
     *
     * @param in        CSV input stream (caller is responsible for closing it)
     * @param dynamo    DynamoDB client
     * @param tableName target table
     * @param fileName  used only in log messages
     * @return number of rows successfully written
     */
    static int ingestStream(InputStream in, DynamoDbClient dynamo,
                            String tableName, String fileName) {

        LOG.info(() -> String.format("Ingesting %s → table %s", fileName, tableName));

        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));

            String headerLine = reader.readLine();
            if (headerLine == null) {
                LOG.warning(() -> "Empty file: " + fileName);
                return 0;
            }

            String[] headers = headerLine.split(",");
            int colTransactionId = indexOf(headers, "transactionId");
            int colClientId      = indexOf(headers, "clientId");
            int colType          = indexOf(headers, "type");
            int colAmount        = indexOf(headers, "amount");
            int colDate          = indexOf(headers, "date");
            int colStatus        = indexOf(headers, "status");

            if (colClientId < 0 || colType < 0 || colAmount < 0 || colDate < 0 || colStatus < 0) {
                LOG.severe(() -> "CSV header missing required columns in " + fileName
                        + ". Expected: clientId,type,amount,date,status. Got: " + headerLine);
                return 0;
            }

            int written = 0;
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

                    Map<String, AttributeValue> item = Map.of(
                            ATTR_ID,        AttributeValue.fromS(id),
                            ATTR_CLIENT_ID, AttributeValue.fromS(cols[colClientId].trim()),
                            ATTR_TYPE,      AttributeValue.fromS(normalizeType(cols[colType].trim()).name()),
                            ATTR_AMOUNT,    AttributeValue.fromN(new BigDecimal(cols[colAmount].trim()).toPlainString()),
                            ATTR_DATE,      AttributeValue.fromS(LocalDate.parse(cols[colDate].trim()).toString()),
                            ATTR_STATUS,    AttributeValue.fromS(normalizeStatus(cols[colStatus].trim()).name())
                    );

                    dynamo.putItem(PutItemRequest.builder().tableName(tableName).item(item).build());
                    written++;
                } catch (Exception ex) {
                    int num = lineNum;
                    LOG.log(Level.WARNING, ex,
                            () -> String.format("Skipping line %d in %s: %s", num, fileName, ex.getMessage()));
                }
            }

            int total = written;
            LOG.info(() -> String.format("Ingested %d rows from %s", total, fileName));
            return written;

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "Failed to ingest " + fileName + ": " + ex.getMessage());
            return 0;
        }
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

    private static int indexOf(String[] headers, String name) {
        for (int i = 0; i < headers.length; i++) {
            if (headers[i].trim().equalsIgnoreCase(name)) return i;
        }
        return -1;
    }
}
