package com.scrooge.transaction.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.transaction.exception.TransactionAccessException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentClientLookupService {

    private final ObjectMapper objectMapper;

    @Value("${transaction-service.client-service.base-url:http://localhost:8080}")
    private String clientServiceBaseUrl;

    @Value("${transaction-service.client-service.clients-path:/api/v1/clients}")
    private String clientServiceClientsPath;

    @Value("${transaction-service.client-service.timeout-ms:5000}")
    private int timeoutMs;

    public List<String> resolveClientIds(String agentId, String bearerToken) {
        if (!StringUtils.hasText(agentId)) {
            throw new TransactionAccessException(HttpStatus.UNAUTHORIZED, "Missing subject claim");
        }
        if (!StringUtils.hasText(bearerToken)) {
            throw new TransactionAccessException(HttpStatus.UNAUTHORIZED, "Missing bearer token");
        }

        String endpoint = buildClientServiceEndpoint();

        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(timeoutMs))
                    .build();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + bearerToken)
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();

            if (status == HttpStatus.OK.value()) {
                return extractClientIds(response.body());
            }
            if (status == HttpStatus.UNAUTHORIZED.value()) {
                throw new TransactionAccessException(HttpStatus.UNAUTHORIZED, "Invalid authentication token");
            }
            if (status == HttpStatus.FORBIDDEN.value()) {
                throw new TransactionAccessException(HttpStatus.FORBIDDEN, "Role not permitted");
            }

            log.warn("Client lookup failed with status={} for agentId={} endpoint={}", status, agentId, endpoint);
            throw new TransactionAccessException(HttpStatus.BAD_GATEWAY, "Failed to resolve agent clients");
        } catch (TransactionAccessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Client lookup request failed for agentId={} endpoint={}", agentId, endpoint, ex);
            throw new TransactionAccessException(HttpStatus.BAD_GATEWAY, "Failed to resolve agent clients");
        }
    }

    private String buildClientServiceEndpoint() {
        String normalizedBase = clientServiceBaseUrl != null && clientServiceBaseUrl.endsWith("/")
                ? clientServiceBaseUrl.substring(0, clientServiceBaseUrl.length() - 1)
                : clientServiceBaseUrl;
        String normalizedPath = clientServiceClientsPath != null && clientServiceClientsPath.startsWith("/")
                ? clientServiceClientsPath
                : "/" + clientServiceClientsPath;
        return normalizedBase + normalizedPath;
    }

    private List<String> extractClientIds(String responseBody) throws Exception {
        JsonNode payload = objectMapper.readTree(responseBody);
        if (!payload.isArray()) {
            return List.of();
        }

        Set<String> clientIds = new LinkedHashSet<>();
        for (JsonNode item : payload) {
            JsonNode clientIdNode = item.get("clientId");
            if (clientIdNode == null || clientIdNode.isNull()) {
                continue;
            }

            String clientId = clientIdNode.asText("").trim();
            if (!clientId.isEmpty()) {
                clientIds.add(clientId);
            }
        }

        return List.copyOf(clientIds);
    }
}
