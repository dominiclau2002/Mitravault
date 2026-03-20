package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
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

    private final S3Client s3;
    private final DynamoDbClient dynamo;
    private final String bucket;
    private final String incomingPrefix;
    private final String processedPrefix;
    private final String tableName;

    public S3IngestHandler() {
        this.s3              = LambdaClientFactory.s3Client();
        this.dynamo          = LambdaClientFactory.dynamoDbClient();
        this.bucket          = LambdaClientFactory.env("S3_BUCKET_SFTP", "");
        this.incomingPrefix  = LambdaClientFactory.env("S3_INCOMING_PREFIX", "transactions/incoming/");
        this.processedPrefix = LambdaClientFactory.env("S3_PROCESSED_PREFIX", "transactions/processed/");
        this.tableName       = LambdaClientFactory.env("DYNAMODB_TABLE_TRANSACTIONS", "transactions");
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
                String key = obj.key();

                if (obj.size() == 0 || !key.endsWith(".csv")) {
                    continue;
                }

                try {
                    ResponseInputStream<GetObjectResponse> objStream = s3.getObject(
                            GetObjectRequest.builder().bucket(bucket).key(key).build());

                    String fileName = key.substring(key.lastIndexOf('/') + 1);

                    try (InputStream in = objStream) {
                        int rows = TransactionIngestHelper.ingestStream(in, dynamo, tableName, fileName);
                        totalRows += rows;
                        filesProcessed++;
                    }

                    moveToProcessed(key);

                } catch (Exception ex) {
                    String failedKey = key;
                    LOG.log(Level.WARNING, ex,
                            () -> "Failed to process " + failedKey + ": " + ex.getMessage());
                }
            }

            continuationToken = response.isTruncated() ? response.nextContinuationToken() : null;
        } while (continuationToken != null);

        int finalRows = totalRows;
        int finalFiles = filesProcessed;
        LOG.info(() -> String.format("S3 ingest complete — %d files, %d rows", finalFiles, finalRows));
        return String.format("Processed %d files, %d rows", filesProcessed, totalRows);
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
