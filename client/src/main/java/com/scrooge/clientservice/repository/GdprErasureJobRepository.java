package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.GdprErasureJobEntity;
import com.scrooge.clientservice.entity.GdprErasureStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GdprErasureJobRepository extends JpaRepository<GdprErasureJobEntity, String> {

    @Query(
            value = "SELECT * FROM gdpr_erasure_job " +
                    "WHERE status IN ('PENDING','FAILED') AND next_attempt_at <= NOW() " +
                    "ORDER BY next_attempt_at ASC, created_at ASC " +
                    "LIMIT :limit FOR UPDATE SKIP LOCKED",
            nativeQuery = true)
    List<GdprErasureJobEntity> findNextDueBatch(@Param("limit") int limit);

    Optional<GdprErasureJobEntity> findByErasureRequestIdAndClientIdAndAgentId(
            String erasureRequestId, Long clientId, String agentId);

    Optional<GdprErasureJobEntity> findFirstByClientIdAndAgentIdAndStatusInOrderByCreatedAtDesc(
            Long clientId, String agentId, List<GdprErasureStatus> statuses);

    long countByDeadLetteredTrue();
}
