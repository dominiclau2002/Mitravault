package com.scrooge.clientservice.repository;

import com.scrooge.clientservice.entity.ClientEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClientRepository extends JpaRepository<ClientEntity, Long> {
    Optional<ClientEntity> findByClientIdAndAgentId(Long clientId, String agentId);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCaseAndClientIdNot(String email, Long clientId);
    boolean existsByPhone(String phone);
    boolean existsByPhoneAndClientIdNot(String phone, Long clientId);
}
