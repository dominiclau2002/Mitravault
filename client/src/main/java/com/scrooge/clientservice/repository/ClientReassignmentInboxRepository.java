package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.ClientReassignmentInboxEntity;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for idempotent reassignment inbox rows and scheduler queries. */
public interface ClientReassignmentInboxRepository extends JpaRepository<ClientReassignmentInboxEntity, String> {

    @Query(
            value = "SELECT * FROM client_reassignment_inbox " +
                    "WHERE status IN ('PENDING','FAILED') AND next_attempt_at <= NOW() " +
                    "ORDER BY next_attempt_at ASC, event_id ASC " +
                    "LIMIT :limit FOR UPDATE SKIP LOCKED",
            nativeQuery = true)
    List<ClientReassignmentInboxEntity> findNextDueBatch(@Param("limit") int limit);

    @Modifying
    @Query("delete from ClientReassignmentInboxEntity r where r.status = com.scrooge.clientservice.entity.ReassignmentInboxStatus.PROCESSED and r.processedAt < :cutoff")
    int deleteProcessedOlderThan(@Param("cutoff") Instant cutoff);

    long countByStatus(ReassignmentInboxStatus status);

    long countByStatusAndNextAttemptAtLessThanEqual(ReassignmentInboxStatus status, Instant now);

    @Query("select min(r.processedAt) from ClientReassignmentInboxEntity r where r.status = :status")
    Optional<Instant> findOldestProcessedAtByStatus(@Param("status") ReassignmentInboxStatus status);
}
