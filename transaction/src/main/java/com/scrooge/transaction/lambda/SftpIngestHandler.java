package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.scrooge.transaction.model.Transaction;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.SFTPClient;
import net.schmizz.sshj.transport.verification.PromiscuousVerifier;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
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
 * <p>Environment variables (SFTP):
 * <ul>
 *   <li>{@code SFTP_HOST}          — required</li>
 *   <li>{@code SFTP_PORT}          — default 22</li>
 *   <li>{@code SFTP_USERNAME}      — required</li>
 *   <li>{@code SFTP_PASSWORD}      — required</li>
 *   <li>{@code SFTP_BASE_DIR}      — directory to scan (default: /incoming)</li>
 *   <li>{@code SFTP_PROCESSED_DIR} — move files here after publish (optional)</li>
 * </ul>
 *
 * <p>Environment variables (EventBridge):
 * <ul>
 *   <li>{@code EVENT_BUS_NAME}     — custom bus name (default: scrooge-transactions)</li>
 *   <li>{@code EVENTBRIDGE_ENDPOINT} — override for LocalStack (e.g. http://localhost:4566)</li>
 * </ul>
 */
public class SftpIngestHandler implements RequestHandler<ScheduledEvent, String> {

    private static final Logger LOG = Logger.getLogger(SftpIngestHandler.class.getName());

    private static final String EVENT_SOURCE      = "scrooge.transaction";
    private static final String EVENT_DETAIL_TYPE = "transaction-for-review";

    private final EventBridgeClient eventBridge;
    private final String            eventBusName;
    private final String            sftpHost;
    private final int               sftpPort;
    private final String            sftpUsername;
    private final String            sftpPassword;
    private final String            baseDir;
    private final String            processedDir;
    private final ObjectMapper      mapper;

    public SftpIngestHandler() {
        this.eventBridge  = LambdaClientFactory.eventBridgeClient();
        this.eventBusName = LambdaClientFactory.env("EVENT_BUS_NAME", "scrooge-transactions");
        this.sftpHost     = LambdaClientFactory.env("SFTP_HOST", "");
        this.sftpPort     = Integer.parseInt(LambdaClientFactory.env("SFTP_PORT", "22"));
        this.sftpUsername = LambdaClientFactory.env("SFTP_USERNAME", "");
        this.sftpPassword = LambdaClientFactory.env("SFTP_PASSWORD", "");
        this.baseDir      = LambdaClientFactory.env("SFTP_BASE_DIR", "/incoming");
        this.processedDir = LambdaClientFactory.env("SFTP_PROCESSED_DIR", "");
        this.mapper       = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    /** Package-private constructor for testing. */
    SftpIngestHandler(EventBridgeClient eventBridge, String eventBusName,
                      String sftpHost, int sftpPort,
                      String sftpUsername, String sftpPassword,
                      String baseDir, String processedDir) {
        this.eventBridge  = eventBridge;
        this.eventBusName = eventBusName;
        this.sftpHost     = sftpHost;
        this.sftpPort     = sftpPort;
        this.sftpUsername = sftpUsername;
        this.sftpPassword = sftpPassword;
        this.baseDir      = baseDir;
        this.processedDir = processedDir;
        this.mapper       = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Override
    public String handleRequest(ScheduledEvent event, Context context) {
        if (sftpHost.isBlank() || sftpUsername.isBlank()) {
            LOG.severe("SFTP_HOST and SFTP_USERNAME env vars must be set");
            return "ERROR: SFTP config missing";
        }

        LOG.info(() -> String.format("SFTP ingest → EventBridge — host=%s:%d dir=%s bus=%s",
                sftpHost, sftpPort, baseDir, eventBusName));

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

                int totalEvents  = 0;
                int filesHandled = 0;

                for (RemoteResourceInfo file : csvFiles) {
                    String remotePath = baseDir + "/" + file.getName();
                    try (InputStream in = sftp.open(remotePath).new ReadAheadRemoteFileInputStream(16)) {
                        int published = publishFileToEventBridge(in, file.getName());
                        totalEvents += published;
                        filesHandled++;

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

                int fTotal  = totalEvents;
                int fFiles  = filesHandled;
                LOG.info(() -> String.format("SFTP ingest complete — %d files, %d events published",
                        fFiles, fTotal));
                return String.format("Published %d events from %d files", totalEvents, filesHandled);
            }

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "SFTP connection failed: " + ex.getMessage());
            return "ERROR: " + ex.getMessage();
        }
    }

    // ── EventBridge publishing ────────────────────────────────────────────────

    /**
     * Parses a CSV file line-by-line and publishes each valid row as a
     * {@code transaction-for-review} event. EventBridge accepts up to 10 events
     * per PutEvents call, so rows are batched accordingly.
     *
     * @return number of events successfully published
     */
    private int publishFileToEventBridge(InputStream in, String fileName) throws Exception {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8));

        String headerLine = reader.readLine();
        if (headerLine == null) {
            LOG.warning("Empty file: " + fileName);
            return 0;
        }

        String[] headers = headerLine.split(",");
        int published    = 0;
        int lineNum      = 1;
        String line;

        // EventBridge PutEvents accepts max 10 entries per call
        List<PutEventsRequestEntry> batch = new java.util.ArrayList<>();

        while ((line = reader.readLine()) != null) {
            lineNum++;
            if (line.isBlank()) continue;

            try {
                String[] cols  = line.split(",", -1);
                Transaction tx = TransactionIngestHelper.parseLine(headers, cols);
                String detail  = mapper.writeValueAsString(tx);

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
                int num = lineNum;
                LOG.log(Level.WARNING, ex,
                        () -> String.format("Skipping line %d in %s: %s", num, fileName, ex.getMessage()));
            }
        }

        // Flush remaining
        if (!batch.isEmpty()) {
            published += flushBatch(batch);
        }

        int totalPublished = published;
        LOG.info(() -> String.format("Published %d events from %s", totalPublished, fileName));
        return totalPublished;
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
}