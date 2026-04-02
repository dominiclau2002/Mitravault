package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.LogOutboxEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LogOutboxRepository extends JpaRepository<LogOutboxEntity, Long> {

    @Query(value = "SELECT * FROM log_outbox WHERE next_attempt_at <= NOW() ORDER BY next_attempt_at ASC, created_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    @Transactional(readOnly = false)
    List<LogOutboxEntity> findNextPendingBatch(@Param("limit") int limit);
}
