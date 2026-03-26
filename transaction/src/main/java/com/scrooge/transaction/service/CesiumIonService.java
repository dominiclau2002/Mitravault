package com.scrooge.transaction.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class CesiumIonService {

    private final ObjectMapper objectMapper;

    @Value("${cesium.ion.enabled:false}")
    private boolean cesiumEnabled;

    @Value("${cesium.ion.api-base-url:https://api.cesium.com}")
    private String apiBaseUrl;

    @Value("${cesium.ion.asset-id:1}")
    private long assetId;

    @Value("${cesium.ion.access-token:}")
    private String accessToken;

    @Value("${cesium.ion.timeout-ms:4000}")
    private int timeoutMs;

    public Optional<TerrainEndpoint> fetchTerrainEndpoint() {
        if (!cesiumEnabled || !StringUtils.hasText(accessToken)) {
            return Optional.empty();
        }

        String baseUrl = apiBaseUrl.endsWith("/") ? apiBaseUrl.substring(0, apiBaseUrl.length() - 1) : apiBaseUrl;
        String endpoint = String.format("%s/v1/assets/%d/endpoint", baseUrl, assetId);

        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(timeoutMs))
                    .build();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + accessToken)
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("Cesium endpoint lookup failed. status={} assetId={}", response.statusCode(), assetId);
                return Optional.empty();
            }

            JsonNode json = objectMapper.readTree(response.body());
            String terrainUrl = json.path("url").asText(null);
            String terrainToken = json.path("accessToken").asText(null);
            String terrainType = json.path("type").asText(null);

            if (!StringUtils.hasText(terrainUrl) || !StringUtils.hasText(terrainToken)) {
                log.warn("Cesium endpoint lookup returned incomplete payload for assetId={}", assetId);
                return Optional.empty();
            }

            return Optional.of(TerrainEndpoint.builder()
                    .assetId(assetId)
                    .type(terrainType)
                    .url(terrainUrl)
                    .accessToken(terrainToken)
                    .build());
        } catch (Exception ex) {
            log.warn("Cesium endpoint lookup failed for assetId={}: {}", assetId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TerrainEndpoint {
        private long assetId;
        private String type;
        private String url;
        private String accessToken;
    }
}
