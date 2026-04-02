package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.EmailOutboxEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface EmailOutboxRepository extends JpaRepository<EmailOutboxEntity, Long> {

    @Query(value = "SELECT * FROM email_outbox " +
            "WHERE dead_lettered = FALSE AND next_attempt_at <= NOW() " +
            "ORDER BY next_attempt_at ASC, created_at ASC " +
            "LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    @Transactional(readOnly = false)
    List<EmailOutboxEntity> findNextPendingBatch(@Param("limit") int limit);
}
