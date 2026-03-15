package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.ClientAgentAssignmentHistoryEntity;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClientAgentAssignmentHistoryRepository extends JpaRepository<ClientAgentAssignmentHistoryEntity, Long> {

    @Modifying
    @Query("update ClientAgentAssignmentHistoryEntity h set h.endAt = :endAt where h.clientId = :clientId and h.endAt is null")
    int closeOpenAssignment(@Param("clientId") Long clientId, @Param("endAt") Instant endAt);
}

