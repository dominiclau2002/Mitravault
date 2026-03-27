package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.scrooge.transaction.model.Transaction;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Production AWS Lambda handler invoked by EventBridge on a schedule.
 *
 * <p>Polls the S3 SFTP bucket under a configurable incoming prefix, downloads
 * each CSV file, parses rows via {@link TransactionIngestHelper}, writes them
 * to the DynamoDB {@code transactions} table, and moves processed files to
 * a separate prefix for idempotency.
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code S3_BUCKET_SFTP} — S3 bucket name (required)</li>
 *   <li>{@code S3_INCOMING_PREFIX} — prefix to poll (default: transactions/incoming/)</li>
 *   <li>{@code S3_PROCESSED_PREFIX} — prefix for processed files (default: transactions/processed/)</li>
 *   <li>{@code DYNAMODB_TABLE_TRANSACTIONS} — DynamoDB table name (default: transactions)</li>
 * </ul>
 *
 * <p>For local SFTP-based testing, see {@link SftpIngestHandler} instead.
 */
public class S3IngestHandler implements RequestHandler<ScheduledEvent, String> {

    private static final Logger LOG = Logger.getLogger(S3IngestHandler.class.getName());

    private static final String EVENT_SOURCE      = "crm.sftp-fetch";
    private static final String EVENT_DETAIL_TYPE = "transaction-for-review";

    private final S3Client s3;
    private final DynamoDbClient dynamo;
    private final EventBridgeClient eventBridge;
    private final String bucket;
    private final String incomingPrefix;
    private final String processedPrefix;
    private final String tableName;
    private final String eventBusName;
    private final int maxFilesPerRun;
    private final ObjectMapper mapper;

    public S3IngestHandler() {
        this.s3              = LambdaClientFactory.s3Client();
        this.dynamo          = LambdaClientFactory.dynamoDbClient();
        this.eventBridge     = LambdaClientFactory.eventBridgeClient();
        this.bucket          = LambdaClientFactory.env("S3_BUCKET_SFTP", "");
        this.incomingPrefix  = LambdaClientFactory.env("S3_INCOMING_PREFIX", "transactions/incoming/");
        this.processedPrefix = LambdaClientFactory.env("S3_PROCESSED_PREFIX", "transactions/processed/");
        this.tableName       = LambdaClientFactory.env("DYNAMODB_TABLE_TRANSACTIONS", "transactions");
        this.eventBusName    = LambdaClientFactory.env("EVENT_BUS_NAME", "default");
        this.maxFilesPerRun  = Integer.parseInt(LambdaClientFactory.env("MAX_FILES_PER_RUN", "2"));
        this.mapper          = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Override
    public String handleRequest(ScheduledEvent event, Context context) {
        if (bucket.isBlank()) {
            LOG.severe("S3_BUCKET_SFTP env var must be set");
            return "ERROR: S3 bucket not configured";
        }

        LOG.info(() -> String.format("S3 ingest — bucket=%s prefix=%s table=%s",
                bucket, incomingPrefix, tableName));

        int totalRows = 0;
        int totalEvents = 0;
        int filesProcessed = 0;
        String continuationToken = null;

        do {
            ListObjectsV2Request.Builder reqBuilder = ListObjectsV2Request.builder()
                    .bucket(bucket)
                    .prefix(incomingPrefix);
            if (continuationToken != null) {
                reqBuilder.continuationToken(continuationToken);
            }

            ListObjectsV2Response response = s3.listObjectsV2(reqBuilder.build());

            for (S3Object obj : response.contents()) {
                if (filesProcessed >= maxFilesPerRun) {
                    LOG.info(() -> String.format("Reached max files per run limit (%d), stopping", maxFilesPerRun));
                    break;
                }

                String key = obj.key();

                if (obj.size() == 0 || !key.endsWith(".csv")) {
                    continue;
                }

                try {
                    ResponseInputStream<GetObjectResponse> objStream = s3.getObject(
                            GetObjectRequest.builder().bucket(bucket).key(key).build());

                    String fileName = key.substring(key.lastIndexOf('/') + 1);

                    List<Transaction> written;
                    try (InputStream in = objStream) {
                        written = TransactionIngestHelper.ingestStream(in, dynamo, tableName, fileName);
                        totalRows += written.size();
                        filesProcessed++;
                    }

                    moveToProcessed(key);

                    int published = publishToEventBridge(written);
                    totalEvents += published;

                } catch (Exception ex) {
                    String failedKey = key;
                    LOG.log(Level.WARNING, ex,
                            () -> "Failed to process " + failedKey + ": " + ex.getMessage());
                }
            }

            if (filesProcessed >= maxFilesPerRun) break;
            continuationToken = response.isTruncated() ? response.nextContinuationToken() : null;
        } while (continuationToken != null);

        int finalRows = totalRows;
        int finalFiles = filesProcessed;
        int finalEvents = totalEvents;
        LOG.info(() -> String.format("S3 ingest complete — %d files, %d rows, %d events published",
                finalFiles, finalRows, finalEvents));
        return String.format("Processed %d files, %d rows, %d events published",
                filesProcessed, totalRows, totalEvents);
    }

    private int publishToEventBridge(List<Transaction> transactions) {
        if (transactions.isEmpty()) return 0;

        int published = 0;
        List<PutEventsRequestEntry> batch = new ArrayList<>();

        for (Transaction tx : transactions) {
            try {
                String detail = mapper.writeValueAsString(tx);
                batch.add(PutEventsRequestEntry.builder()
                        .eventBusName(eventBusName)
                        .source(EVENT_SOURCE)
                        .detailType(EVENT_DETAIL_TYPE)
                        .detail(detail)
                        .build());

                if (batch.size() == 10) {
                    published += flushBatch(batch);
                    batch.clear();
                }
            } catch (Exception ex) {
                LOG.log(Level.WARNING, ex,
                        () -> "Failed to serialize txId=" + tx.getTransactionId() + " for EventBridge");
            }
        }

        if (!batch.isEmpty()) {
            published += flushBatch(batch);
        }

        return published;
    }

    private int flushBatch(List<PutEventsRequestEntry> entries) {
        try {
            var response = eventBridge.putEvents(PutEventsRequest.builder()
                    .entries(entries)
                    .build());
            int failed = response.failedEntryCount();
            if (failed > 0) {
                LOG.warning(() -> failed + " EventBridge entries failed in batch");
            }
            return entries.size() - failed;
        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "EventBridge PutEvents batch failed: " + ex.getMessage());
            return 0;
        }
    }

    private void moveToProcessed(String sourceKey) {
        String fileName = sourceKey.substring(sourceKey.lastIndexOf('/') + 1);
        String destKey = processedPrefix + fileName;

        s3.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucket)
                .sourceKey(sourceKey)
                .destinationBucket(bucket)
                .destinationKey(destKey)
                .build());

        s3.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(sourceKey)
                .build());

        LOG.info(() -> "Moved " + sourceKey + " → " + destKey);
    }
}
