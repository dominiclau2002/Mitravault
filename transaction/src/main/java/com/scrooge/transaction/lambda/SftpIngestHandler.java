package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.SFTPClient;
import net.schmizz.sshj.transport.verification.PromiscuousVerifier;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.io.InputStream;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * <strong>LOCAL TESTING UTILITY — NOT THE AWS LAMBDA HANDLER.</strong>
use  *
 * <p>This class is for local development only. It connects directly to a
 * Docker SFTP server (e.g. {@code atmoz/sftp} on {@code localhost:2222})
 * and is invoked via {@link LocalIngestRunner}.
 *
 * <p>The production Lambda handler deployed to AWS is {@link S3IngestHandler},
 * which reads CSV files from S3 (placed there by AWS Transfer Family) rather
 * than connecting to SFTP directly.
 *
 * <p>Environment variables — see {@link LambdaClientFactory} for DynamoDB
 * variables; SFTP-specific ones:
 * <ul>
 *   <li>{@code SFTP_HOST} — SFTP server hostname (required)</li>
 *   <li>{@code SFTP_PORT} — default 22</li>
 *   <li>{@code SFTP_USERNAME} — login user (required)</li>
 *   <li>{@code SFTP_PASSWORD} — login password (required)</li>
 *   <li>{@code SFTP_BASE_DIR} — directory to scan (required, e.g. /incoming)</li>
 *   <li>{@code SFTP_PROCESSED_DIR} — move files here after ingest (optional)</li>
 *   <li>{@code TABLE_NAME} — DynamoDB table (default: transactions)</li>
 * </ul>
 */
public class SftpIngestHandler implements RequestHandler<ScheduledEvent, String> {

    private static final Logger LOG = Logger.getLogger(SftpIngestHandler.class.getName());

    private final DynamoDbClient dynamo;
    private final String sftpHost;
    private final int sftpPort;
    private final String sftpUsername;
    private final String sftpPassword;
    private final String baseDir;
    private final String processedDir;
    private final String tableName;

    public SftpIngestHandler() {
        this.dynamo       = LambdaClientFactory.dynamoDbClient();
        this.sftpHost     = LambdaClientFactory.env("SFTP_HOST", "");
        this.sftpPort     = Integer.parseInt(LambdaClientFactory.env("SFTP_PORT", "22"));
        this.sftpUsername = LambdaClientFactory.env("SFTP_USERNAME", "");
        this.sftpPassword = LambdaClientFactory.env("SFTP_PASSWORD", "");
        this.baseDir      = LambdaClientFactory.env("SFTP_BASE_DIR", "/incoming");
        this.processedDir = LambdaClientFactory.env("SFTP_PROCESSED_DIR", "");
        this.tableName    = LambdaClientFactory.env("TABLE_NAME", "transactions");
    }

    SftpIngestHandler(DynamoDbClient dynamo, String sftpHost, int sftpPort,
                      String sftpUsername, String sftpPassword,
                      String baseDir, String processedDir, String tableName) {
        this.dynamo       = dynamo;
        this.sftpHost     = sftpHost;
        this.sftpPort     = sftpPort;
        this.sftpUsername = sftpUsername;
        this.sftpPassword = sftpPassword;
        this.baseDir      = baseDir;
        this.processedDir = processedDir;
        this.tableName    = tableName;
    }

    @Override
    public String handleRequest(ScheduledEvent event, Context context) {
        if (sftpHost.isBlank() || sftpUsername.isBlank()) {
            LOG.severe("SFTP_HOST and SFTP_USERNAME env vars must be set");
            return "ERROR: SFTP config missing";
        }

        LOG.info(() -> String.format("SFTP ingest — host=%s:%d dir=%s table=%s",
                sftpHost, sftpPort, baseDir, tableName));

        try (SSHClient ssh = new SSHClient()) {
            ssh.addHostKeyVerifier(new PromiscuousVerifier());
            ssh.connect(sftpHost, sftpPort);
            ssh.authPassword(sftpUsername, sftpPassword);

            try (SFTPClient sftp = ssh.newSFTPClient()) {
                List<RemoteResourceInfo> csvFiles = sftp.ls(baseDir).stream()
                        .filter(f -> f.isRegularFile() && f.getName().endsWith(".csv"))
                        .toList();

                if (csvFiles.isEmpty()) {
                    LOG.info("No CSV files found in " + baseDir);
                    return "No files to process";
                }

                int totalRows = 0;
                int filesProcessed = 0;

                for (RemoteResourceInfo file : csvFiles) {
                    String remotePath = baseDir + "/" + file.getName();
                    try (InputStream in = sftp.open(remotePath).new ReadAheadRemoteFileInputStream(16)) {
                        int rows = TransactionIngestHelper.ingestStream(
                                in, dynamo, tableName, file.getName());
                        totalRows += rows;
                        filesProcessed++;

                        if (!processedDir.isBlank()) {
                            String destPath = processedDir + "/" + file.getName();
                            sftp.rename(remotePath, destPath);
                            LOG.info(() -> "Moved " + remotePath + " → " + destPath);
                        }
                    } catch (Exception ex) {
                        LOG.log(Level.WARNING, ex,
                                () -> "Failed to process " + remotePath + ": " + ex.getMessage());
                    }
                }

                int finalRows = totalRows;
                int finalFiles = filesProcessed;
                LOG.info(() -> String.format("SFTP ingest complete — %d files, %d rows", finalFiles, finalRows));
                return String.format("Processed %d files, %d rows", filesProcessed, totalRows);
            }

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "SFTP connection failed: " + ex.getMessage());
            return "ERROR: " + ex.getMessage();
        }
    }
}
