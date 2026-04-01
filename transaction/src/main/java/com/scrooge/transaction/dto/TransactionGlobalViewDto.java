package com.scrooge.transaction.dto;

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
    public static class Response {
        private Bank bank;
        private Terrain terrain;
        private Summary summary;
        private List<Flow> items;
        private int total;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Bank {
        private String name;
        private String countryCode;
        private double latitude;
        private double longitude;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Terrain {
        private Long assetId;
        private String type;
        private String url;
        private String accessToken;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Summary {
        private int inboundCount;
        private int outboundCount;
        private BigDecimal inboundAmount;
        private BigDecimal outboundAmount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Flow {
        private String id;
        private String transactionId;
        private String clientId;
        private String accountId;
        private String agentId;
        private String type;
        private BigDecimal amount;
        private LocalDate date;
        private String status;
        private String countryCode;
        private Long timestamp;
        private String direction;
        private double fromLatitude;
        private double fromLongitude;
        private double toLatitude;
        private double toLongitude;
        private Integer riskScore;
        private String triggeredSignals;
    }
}
