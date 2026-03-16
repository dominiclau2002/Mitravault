package com.scrooge.clientservice.service;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Message contract for disabled-agent reassignment events from User Service.
 *
 * Supports alias mappings so producers can send either snake_case or camelCase fields.
 */
public record AgentDisabledReassignmentEvent(
        @JsonAlias({"source_event_id", "sourceEventId"})
        String eventId,
        @JsonAlias({"disabled_agent_id", "disabledAgentId"})
        String disabledAgentId,
        @JsonAlias({"replacement_agent_ids", "replacementAgentIds", "targetAgentIds"})
        List<String> replacementAgentIds,
        @JsonAlias({"agent_emails", "agentEmails"})
        Map<String, String> agentEmails,
        @JsonAlias({"changed_by", "changedBy", "adminId", "disabledByAdminId"})
        String changedBy,
        @JsonAlias({"change_reason", "changeReason", "reason"})
        String changeReason,
        @JsonAlias({"occurred_at", "occurredAt"})
        Instant occurredAt
) {
}
