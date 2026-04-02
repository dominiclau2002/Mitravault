package com.scrooge.transaction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class TransactionGlobalViewDto {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Global transaction view — geo-located flows, summary stats, and Cesium terrain config")
    public static class Response {
        @Schema(description = "Bank location used as the origin point on the 3D map")
        private Bank bank;

        @Schema(description = "Cesium Ion terrain asset config for the 3D globe renderer")
        private Terrain terrain;

        @Schema(description = "Aggregate inbound/outbound counts and amounts across all requested clients")
        private Summary summary;

        @Schema(description = "Individual geo-located transaction flows (capped by the limit parameter)")
        private List<Flow> items;

        @Schema(description = "Total number of transactions matched before the limit was applied", example = "1042")
        private int total;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Bank branch location used as the map origin")
    public static class Bank {
        @Schema(description = "Bank name", example = "Scrooge Global Bank — Singapore HQ")
        private String name;

        @Schema(description = "ISO 3166-1 alpha-2 country code", example = "SG")
        private String countryCode;

        @Schema(description = "Latitude of the bank branch", example = "1.3521")
        private double latitude;

        @Schema(description = "Longitude of the bank branch", example = "103.8198")
        private double longitude;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Cesium Ion terrain configuration for the 3D globe renderer")
    public static class Terrain {
        @Schema(description = "Cesium Ion asset ID", example = "1")
        private Long assetId;

        @Schema(description = "Terrain type", example = "CESIUM_WORLD_TERRAIN")
        private String type;

        @Schema(description = "Cesium Ion tileset URL")
        private String url;

        @Schema(description = "Cesium Ion access token (short-lived)")
        private String accessToken;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Aggregate transaction summary across all requested clients")
    public static class Summary {
        @Schema(description = "Number of inbound (deposit) transactions", example = "318")
        private int inboundCount;

        @Schema(description = "Number of outbound (withdrawal) transactions", example = "724")
        private int outboundCount;

        @Schema(description = "Total inbound amount", example = "485000.00")
        private BigDecimal inboundAmount;

        @Schema(description = "Total outbound amount", example = "962000.00")
        private BigDecimal outboundAmount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "A single geo-located transaction flow line on the 3D map")
    public static class Flow {
        @Schema(description = "Flow entry ID", example = "flow-001")
        private String id;

        @Schema(description = "Transaction ID (UUID)", example = "a1b2c3d4-e5f6-7890-abcd-ef1234567890")
        private String transactionId;

        @Schema(description = "Bank client ID", example = "client-123")
        private String clientId;

        @Schema(description = "Bank account ID", example = "acct-456")
        private String accountId;

        @Schema(description = "CRM agent ID", example = "agent-789")
        private String agentId;

        @Schema(description = "D = Deposit, W = Withdrawal", example = "W")
        private String type;

        @Schema(description = "Transaction amount", example = "9500.00")
        private BigDecimal amount;

        @Schema(description = "Transaction date (ISO 8601)", example = "2025-03-15")
        private LocalDate date;

        @Schema(description = "Transaction status", example = "COMPLETED")
        private String status;

        @Schema(description = "ISO 3166-1 alpha-2 country code of the transaction origin", example = "US")
        private String countryCode;

        @Schema(description = "Creation timestamp (epoch milliseconds)", example = "1741996800000")
        private Long timestamp;

        @Schema(description = "INBOUND or OUTBOUND relative to the bank", example = "OUTBOUND")
        private String direction;

        @Schema(description = "Latitude of the flow origin (bank location for deposits, client country for withdrawals)", example = "1.3521")
        private double fromLatitude;

        @Schema(description = "Longitude of the flow origin", example = "103.8198")
        private double fromLongitude;

        @Schema(description = "Latitude of the flow destination", example = "37.7749")
        private double toLatitude;

        @Schema(description = "Longitude of the flow destination", example = "-122.4194")
        private double toLongitude;

        @Schema(description = "Fraud risk score 0–100 (null until anomaly detection runs)", example = "42")
        private Integer riskScore;

        @Schema(description = "Comma-separated anomaly signals that fired", example = "GEO_SHIFT,Z_SCORE")
        private String triggeredSignals;
    }
}
