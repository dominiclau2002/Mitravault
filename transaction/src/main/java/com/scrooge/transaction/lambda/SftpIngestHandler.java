package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.SFTPClient;
import net.schmizz.sshj.transport.verification.PromiscuousVerifier;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * AWS Lambda handler that transfers CSV files from an external SFTP server
 * into the S3 SFTP bucket under {@code transactions/incoming/}.
 *
 * <p>Triggered by an EventBridge schedule. Downloaded files are placed in S3
 * where the separate {@link S3IngestHandler} Lambda picks them up, parses
 * them into DynamoDB, and publishes events for fraud detection.
 *
 * <p>Environment variables (SFTP):
 * <ul>
 *   <li>{@code SFTP_HOST}          — required</li>
 *   <li>{@code SFTP_PORT}          — default 22</li>
 *   <li>{@code SFTP_USERNAME}      — required</li>
 *   <li>{@code SFTP_PASSWORD}      — required</li>
 *   <li>{@code SFTP_BASE_DIR}      — directory to scan (default: /incoming)</li>
 *   <li>{@code SFTP_PROCESSED_DIR} — move files here after upload (optional)</li>
 * </ul>
 *
 * <p>Environment variables (S3):
 * <ul>
 *   <li>{@code S3_BUCKET_SFTP}     — target S3 bucket (required)</li>
 *   <li>{@code S3_INCOMING_PREFIX} — S3 key prefix (default: transactions/incoming/)</li>
 * </ul>
 */
public class SftpIngestHandler implements RequestHandler<ScheduledEvent, String> {

    private static final Logger LOG = Logger.getLogger(SftpIngestHandler.class.getName());

    private final S3Client s3;
    private final String   s3Bucket;
    private final String   s3IncomingPrefix;
    private final String   sftpHost;
    private final int      sftpPort;
    private final String   sftpUsername;
    private final String   sftpPassword;
    private final String   baseDir;
    private final String   processedDir;
    private final int      maxFilesPerRun;

    public SftpIngestHandler() {
        this.s3               = LambdaClientFactory.s3Client();
        this.s3Bucket         = LambdaClientFactory.env("S3_BUCKET_SFTP", "");
        this.s3IncomingPrefix = LambdaClientFactory.env("S3_INCOMING_PREFIX", "transactions/incoming/");
        this.sftpHost         = LambdaClientFactory.env("SFTP_HOST", "");
        this.sftpPort         = Integer.parseInt(LambdaClientFactory.env("SFTP_PORT", "22"));
        this.sftpUsername     = LambdaClientFactory.env("SFTP_USERNAME", "");
        this.sftpPassword     = LambdaClientFactory.env("SFTP_PASSWORD", "");
        this.baseDir          = LambdaClientFactory.env("SFTP_BASE_DIR", "/incoming");
        this.processedDir     = LambdaClientFactory.env("SFTP_PROCESSED_DIR", "");
        this.maxFilesPerRun   = Integer.parseInt(LambdaClientFactory.env("MAX_FILES_PER_RUN", "2"));
    }

    /** Package-private constructor for testing. */
    SftpIngestHandler(S3Client s3, String s3Bucket, String s3IncomingPrefix,
                      String sftpHost, int sftpPort,
                      String sftpUsername, String sftpPassword,
                      String baseDir, String processedDir, int maxFilesPerRun) {
        this.s3               = s3;
        this.s3Bucket         = s3Bucket;
        this.s3IncomingPrefix = s3IncomingPrefix;
        this.sftpHost         = sftpHost;
        this.sftpPort         = sftpPort;
        this.sftpUsername     = sftpUsername;
        this.sftpPassword     = sftpPassword;
        this.baseDir          = baseDir;
        this.processedDir     = processedDir;
        this.maxFilesPerRun   = maxFilesPerRun;
    }

    @Override
    public String handleRequest(ScheduledEvent event, Context context) {
        if (sftpHost.isBlank() || sftpUsername.isBlank()) {
            LOG.severe("SFTP_HOST and SFTP_USERNAME env vars must be set");
            return "ERROR: SFTP config missing";
        }
        if (s3Bucket.isBlank()) {
            LOG.severe("S3_BUCKET_SFTP env var must be set");
            return "ERROR: S3 bucket not configured";
        }

        LOG.info(() -> String.format("SFTP fetch → S3 — host=%s:%d dir=%s bucket=%s prefix=%s",
                sftpHost, sftpPort, baseDir, s3Bucket, s3IncomingPrefix));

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

                int filesUploaded = 0;

                for (RemoteResourceInfo file : csvFiles) {
                    if (filesUploaded >= maxFilesPerRun) {
                        LOG.info(() -> String.format("Reached max files per run limit (%d), stopping", maxFilesPerRun));
                        break;
                    }
                    String remotePath = baseDir + "/" + file.getName();
                    try (InputStream in = sftp.open(remotePath).new ReadAheadRemoteFileInputStream(16)) {
                        byte[] content = readAllBytes(in);
                        String s3Key = s3IncomingPrefix + file.getName();

                        s3.putObject(
                                PutObjectRequest.builder()
                                        .bucket(s3Bucket)
                                        .key(s3Key)
                                        .build(),
                                RequestBody.fromBytes(content));

                        LOG.info(() -> "Uploaded " + remotePath + " → s3://" + s3Bucket + "/" + s3Key);
                        filesUploaded++;

                        if (!processedDir.isBlank()) {
                            String destPath = processedDir + "/" + file.getName();
                            sftp.rename(remotePath, destPath);
                            LOG.info(() -> "Moved SFTP " + remotePath + " → " + destPath);
                        }
                    } catch (Exception ex) {
                        LOG.log(Level.WARNING, ex,
                                () -> "Failed to process " + remotePath + ": " + ex.getMessage());
                    }
                }

                int finalFiles = filesUploaded;
                LOG.info(() -> String.format("SFTP fetch complete — %d files uploaded to S3", finalFiles));
                return String.format("Uploaded %d files to S3", filesUploaded);
            }

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "SFTP connection failed: " + ex.getMessage());
            return "ERROR: " + ex.getMessage();
        }
    }

    private static byte[] readAllBytes(InputStream in) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int bytesRead;
        while ((bytesRead = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, bytesRead);
        }
        return buffer.toByteArray();
    }
}
