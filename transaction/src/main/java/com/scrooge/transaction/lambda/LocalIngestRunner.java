package com.scrooge.transaction.lambda;

import java.util.logging.Logger;

/**
 * Local test runner — invoke SftpIngestHandler without deploying to AWS Lambda.
 *
 * <p><b>Prerequisites:</b>
 * <ol>
 *   <li>DynamoDB Local running (docker-compose up -d dynamodb-local dynamodb-init)</li>
 *   <li>SFTP server running and reachable</li>
 *   <li>At least one CSV file in SFTP_BASE_DIR</li>
 * </ol>
 *
 * <p><b>Required environment variables (set before running):</b>
 * <pre>
 *   SFTP_HOST          e.g. localhost
 *   SFTP_PORT          e.g. 22
 *   SFTP_USERNAME      e.g. sftpuser
 *   SFTP_PASSWORD      e.g. secret
 *   SFTP_BASE_DIR      e.g. /upload
 *   DYNAMODB_ENDPOINT  e.g. http://localhost:8000
 *   TABLE_NAME         e.g. transactions  (optional, defaults to "transactions")
 *   AWS_REGION         e.g. ap-southeast-1 (optional)
 * </pre>
 *
 * <p><b>Run:</b> {@code mvn compile exec:java -Dexec.mainClass=com.scrooge.transaction.lambda.LocalIngestRunner}
 */
public class LocalIngestRunner {

    private static final Logger LOG = Logger.getLogger(LocalIngestRunner.class.getName());

    public static void main(String[] args) {
        LOG.info("=== Local SFTP Ingest Runner ===");

        SftpIngestHandler handler = new SftpIngestHandler();
        String result = handler.handleRequest(null, null);

        LOG.info("Result: " + result);
        LOG.info("=== Done. Scan DynamoDB to verify: ===");
        LOG.info("aws dynamodb scan --endpoint-url http://localhost:8000 --table-name transactions");
    }
}
