package com.scrooge.clientservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.GdprProperties;
import com.scrooge.clientservice.entity.ClientEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Orchestrates GDPR Article 17 (Right to be Forgotten) cascade deletes
 * and Article 20 (Right to Data Portability) exports.
 *
 * Calls account-service and transaction-service via REST (forwarding the user JWT).
 * Deletes audit logs directly from DynamoDB using the ClientIndex GSI.
 * DynamoDB log deletion is skipped if DYNAMODB_TABLE_LOGS is not configured
 * (safe for local dev where the logs table is remote).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GdprService {

    private final GdprProperties gdprProperties;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    // ── Article 17 — cascade delete ──────────────────────────────────────────

    public void deleteAllClientData(Long clientId, String jwtToken) {
        String clientIdStr = String.valueOf(clientId);
        deleteAccounts(clientIdStr, jwtToken);
        deleteTransactions(clientIdStr, jwtToken);
        deleteAuditLogs(clientIdStr);
    }

    private void deleteAccounts(String clientId, String jwtToken) {
        String url = gdprProperties.getAccountServiceUrl() + "/api/v1/accounts/client/" + clientId;
        try {
            restTemplate.exchange(url, HttpMethod.DELETE, bearerEntity(jwtToken), Void.class);
            log.info("GDPR: deleted accounts for clientId={}", clientId);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
                log.info("GDPR: no accounts found for clientId={}, skipping", clientId);
            } else {
                log.error("GDPR: failed to delete accounts for clientId={}: {}", clientId, e.getMessage());
                throw new RuntimeException("Failed to delete accounts for client " + clientId, e);
            }
        } catch (Exception e) {
            log.error("GDPR: failed to delete accounts for clientId={}: {}", clientId, e.getMessage());
            throw new RuntimeException("Failed to delete accounts for client " + clientId, e);
        }
    }

    private void deleteTransactions(String clientId, String jwtToken) {
        String url = gdprProperties.getTransactionServiceUrl() + "/api/v1/transactions/client/" + clientId;
        try {
            restTemplate.exchange(url, HttpMethod.DELETE, bearerEntity(jwtToken), Void.class);
            log.info("GDPR: deleted transactions for clientId={}", clientId);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
                log.info("GDPR: no transactions found for clientId={}, skipping", clientId);
            } else {
                log.error("GDPR: failed to delete transactions for clientId={}: {}", clientId, e.getMessage());
                throw new RuntimeException("Failed to delete transactions for client " + clientId, e);
            }
        } catch (Exception e) {
            log.error("GDPR: failed to delete transactions for clientId={}: {}", clientId, e.getMessage());
            throw new RuntimeException("Failed to delete transactions for client " + clientId, e);
        }
    }

    private void deleteAuditLogs(String clientId) {
        String table = gdprProperties.getDynamodbLogsTable();
        if (!StringUtils.hasText(table)) {
            log.warn("GDPR: DYNAMODB_TABLE_LOGS not configured — skipping audit log deletion for clientId={}", clientId);
            return;
        }
        try (DynamoDbClient ddb = buildDynamoDbClient()) {
            QueryResponse response = ddb.query(QueryRequest.builder()
                    .tableName(table)
                    .indexName("ClientIndex")
                    .keyConditionExpression("client_id = :cid")
                    .expressionAttributeValues(Map.of(":cid", AttributeValue.fromS(clientId)))
                    .projectionExpression("log_id, #dt")
                    .expressionAttributeNames(Map.of("#dt", "datetime"))
                    .build());

            for (Map<String, AttributeValue> item : response.items()) {
                ddb.deleteItem(DeleteItemRequest.builder()
                        .tableName(table)
                        .key(Map.of(
                                "log_id",   item.get("log_id"),
                                "datetime", item.get("datetime")
                        ))
                        .build());
            }
            log.info("GDPR: deleted {} audit logs for clientId={}", response.count(), clientId);
        } catch (Exception e) {
            log.error("GDPR: failed to delete audit logs for clientId={}: {}", clientId, e.getMessage());
            throw new RuntimeException("Failed to delete audit logs for client " + clientId, e);
        }
    }

    // ── Article 20 — data export ──────────────────────────────────────────────

    public byte[] exportClientData(ClientEntity client, String jwtToken) {
        try {
            String clientIdStr = String.valueOf(client.getClientId());

            String profileJson  = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(toProfileMap(client));
            String accountsJson = fetchJson(gdprProperties.getAccountServiceUrl()
                    + "/api/v1/accounts/" + clientIdStr, jwtToken);
            String transactionsJson = fetchJson(gdprProperties.getTransactionServiceUrl()
                    + "/api/v1/transactions?clientId=" + clientIdStr, jwtToken);
            String transactionsCsv = jsonArrayToCsv(transactionsJson);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(baos)) {
                addZipEntry(zip, "profile.json", profileJson);
                addZipEntry(zip, "accounts.json", accountsJson);
                addZipEntry(zip, "transactions.csv", transactionsCsv);
            }
            log.info("GDPR export: built ZIP for clientId={}", client.getClientId());
            return baos.toByteArray();
        } catch (Exception e) {
            log.error("GDPR export failed for clientId={}: [{}] {}", client.getClientId(), e.getClass().getSimpleName(), e.getMessage(), e);
            throw new RuntimeException("Export failed for client " + client.getClientId(), e);
        }
    }

    private String fetchJson(String url, String jwtToken) {
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, bearerEntity(jwtToken), String.class);
            return response.getBody() != null ? response.getBody() : "[]";
        } catch (Exception e) {
            log.warn("GDPR export: failed to fetch {}: {}", url, e.getMessage());
            return "[]";
        }
    }

    private String jsonArrayToCsv(String json) {
        try {
            JsonNode arr = objectMapper.readTree(json);
            if (!arr.isArray() || arr.isEmpty()) {
                return "id,clientId,accountId,agentId,type,amount,date,status,country,createdAt\n";
            }
            StringBuilder sb = new StringBuilder();
            List<String> fields = List.of("id", "clientId", "accountId", "agentId", "type",
                    "amount", "date", "status", "country", "createdAt");
            sb.append(String.join(",", fields)).append("\n");
            for (JsonNode row : arr) {
                for (int i = 0; i < fields.size(); i++) {
                    if (i > 0) sb.append(",");
                    JsonNode val = row.get(fields.get(i));
                    sb.append(val != null && !val.isNull() ? csvEscape(val.asText()) : "");
                }
                sb.append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("GDPR export: failed to convert transactions to CSV: {}", e.getMessage());
            return "id,clientId,accountId,agentId,type,amount,date,status,country,createdAt\n";
        }
    }

    private static String csvEscape(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static String str(String value) {
        return value != null ? value : "";
    }

    private static Map<String, Object> toProfileMap(ClientEntity c) {
        return Map.ofEntries(
                Map.entry("clientId",           c.getClientId()),
                Map.entry("firstName",          str(c.getFirstName())),
                Map.entry("lastName",           str(c.getLastName())),
                Map.entry("dateOfBirth",        String.valueOf(c.getDateOfBirth())),
                Map.entry("gender",             str(c.getGender())),
                Map.entry("email",              str(c.getEmail())),
                Map.entry("phone",              str(c.getPhone())),
                Map.entry("address",            str(c.getAddress())),
                Map.entry("city",               str(c.getCity())),
                Map.entry("state",              str(c.getState())),
                Map.entry("country",            str(c.getCountry())),
                Map.entry("postalCode",         str(c.getPostalCode())),
                Map.entry("verificationStatus", c.getVerificationStatus() != null ? c.getVerificationStatus().name() : "")
        );
    }

    private static void addZipEntry(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static HttpEntity<Void> bearerEntity(String jwtToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + jwtToken);
        return new HttpEntity<>(headers);
    }

    private DynamoDbClient buildDynamoDbClient() {
        var builder = DynamoDbClient.builder()
                .credentialsProvider(DefaultCredentialsProvider.create())
                .region(Region.of(gdprProperties.getDynamodbRegion()));
        if (StringUtils.hasText(gdprProperties.getDynamodbEndpoint())) {
            builder.endpointOverride(URI.create(gdprProperties.getDynamodbEndpoint()));
        }
        return builder.build();
    }
}
