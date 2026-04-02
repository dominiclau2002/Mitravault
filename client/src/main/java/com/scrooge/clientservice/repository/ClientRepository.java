package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.ClientEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ClientRepository extends JpaRepository<ClientEntity, Long> {
    Optional<ClientEntity> findByClientIdAndAgentId(Long clientId, String agentId);
    List<ClientEntity> findByAgentId(String agentId);
    List<ClientEntity> findByAgentIdOrderByClientIdAsc(String agentId);
    List<ClientEntity> findAllByOrderByClientIdAsc();
    long countByAgentId(String agentId);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCaseAndClientIdNot(String email, Long clientId);
    boolean existsByPhone(String phone);
    boolean existsByPhoneAndClientIdNot(String phone, Long clientId);

    @Modifying
    @Query(value = "DELETE FROM client_agent_assignment_history WHERE client_id = :clientId", nativeQuery = true)
    void deleteAssignmentHistoryByClientId(Long clientId);
}
