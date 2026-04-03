package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.api.GdprErasureJobResponse;
import com.scrooge.clientservice.config.GdprErasureProperties;
import com.scrooge.clientservice.entity.GdprErasureJobEntity;
import com.scrooge.clientservice.entity.GdprErasureStatus;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.repository.GdprErasureJobRepository;
import com.scrooge.clientservice.service.ClientWriteService;
import com.scrooge.clientservice.service.GdprErasureOrchestrator;
import com.scrooge.clientservice.service.GdprService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class GdprErasureOrchestratorTest {

    @Mock
    private GdprErasureJobRepository jobRepository;
    @Mock
    private ClientRepository clientRepository;
    @Mock
    private GdprService gdprService;
    @Mock
    private ClientWriteService clientWriteService;

    private GdprErasureOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        GdprErasureProperties properties = new GdprErasureProperties();
        properties.setBatchSize(25);
        properties.setMaxRetries(2);
        properties.setBackoffBaseMs(10);
        properties.setBackoffMaxMs(100);
        properties.setBackoffJitterRatio(0);
        orchestrator = new GdprErasureOrchestrator(
                jobRepository,
                clientRepository,
                clientWriteService,
                gdprService,
                properties);
    }

    @Test
    void enqueueReturnsExistingActiveJob() {
        GdprErasureJobEntity existing = new GdprErasureJobEntity();
        existing.setErasureRequestId("req-1");
        existing.setClientId(10L);
        existing.setAgentId("agent-1");
        existing.setStatus(GdprErasureStatus.PENDING);
        existing.setCreatedAt(Instant.now());
        existing.setUpdatedAt(Instant.now());
        when(jobRepository.findFirstByClientIdAndAgentIdAndStatusInOrderByCreatedAtDesc(
                10L, "agent-1", List.of(GdprErasureStatus.PENDING, GdprErasureStatus.FAILED, GdprErasureStatus.IN_PROGRESS)))
                .thenReturn(Optional.of(existing));

        GdprErasureJobResponse response = orchestrator.enqueue(10L, "agent-1", "jwt");

        assertEquals("req-1", response.erasureRequestId());
        assertEquals("PENDING", response.status());
    }

    @Test
    void processDueJobsMarksDeadLetterAfterRetryExhaustion() {
        GdprErasureJobEntity job = new GdprErasureJobEntity();
        job.setErasureRequestId("req-dead");
        job.setClientId(77L);
        job.setAgentId("agent-77");
        job.setStatus(GdprErasureStatus.FAILED);
        job.setAttemptCount(1); // maxRetries=2, so next failure dead-letters
        job.setJwtToken("jwt");
        job.setCreatedAt(Instant.now());
        job.setUpdatedAt(Instant.now());
        when(jobRepository.findNextDueBatch(25)).thenReturn(List.of(job));
        when(jobRepository.save(any(GdprErasureJobEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        org.mockito.Mockito.doThrow(new RuntimeException("downstream failed"))
                .when(gdprService).deleteAccounts(77L, "jwt", "req-dead");

        orchestrator.processDueJobs();

        ArgumentCaptor<GdprErasureJobEntity> captor = ArgumentCaptor.forClass(GdprErasureJobEntity.class);
        verify(jobRepository, times(1)).save(captor.capture());
        GdprErasureJobEntity finalSaved = captor.getValue();
        assertEquals(GdprErasureStatus.DEAD_LETTER, finalSaved.getStatus());
        assertEquals(true, finalSaved.isDeadLettered());
        assertEquals(2, finalSaved.getAttemptCount());
    }

    @Test
    void processDueJobsEvictsCachesWhenClientRowStepRuns() {
        GdprErasureJobEntity job = new GdprErasureJobEntity();
        job.setErasureRequestId("req-ok");
        job.setClientId(88L);
        job.setAgentId("agent-88");
        job.setStatus(GdprErasureStatus.PENDING);
        job.setAttemptCount(0);
        job.setJwtToken("jwt");
        job.setCreatedAt(Instant.now());
        job.setUpdatedAt(Instant.now());

        when(jobRepository.findNextDueBatch(25)).thenReturn(List.of(job));
        when(jobRepository.save(any(GdprErasureJobEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orchestrator.processDueJobs();

        verify(clientWriteService, times(1)).deleteWithAssignmentHistory(88L, "agent-88");
    }
}
