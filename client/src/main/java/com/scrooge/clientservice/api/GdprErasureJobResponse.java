package com.scrooge.clientservice.api;

public record GdprErasureJobResponse(
        String erasureRequestId,
        Long clientId,
        String status,
        String accountsStatus,
        String transactionsStatus,
        String auditLogsStatus,
        String clientStatus,
        int attemptCount,
        String lastError,
        boolean deadLettered,
        String createdAt,
        String updatedAt,
        String completedAt
) {
}
