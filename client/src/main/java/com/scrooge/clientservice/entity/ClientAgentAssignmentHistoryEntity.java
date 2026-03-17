package com.scrooge.clientservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "client_agent_assignment_history")
@Getter
@Setter
@NoArgsConstructor
public class ClientAgentAssignmentHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false)
    private Long clientId;

    @Column(name = "agent_id", nullable = false)
    private String agentId;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at")
    private Instant endAt;

    @Column(name = "change_reason", nullable = false)
    private String changeReason;

    @Column(name = "changed_by", nullable = false)
    private String changedBy;

    @Column(name = "note")
    private String note;

    @Column(name = "source_event_id", nullable = false)
    private String sourceEventId;
}

