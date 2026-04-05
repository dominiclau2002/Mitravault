package com.scrooge.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.transaction.dto.FraudReviewDto.ResolveRequest;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import com.scrooge.transaction.repository.TransactionRepository;
import com.scrooge.transaction.service.AgentClientLookupService;
import com.scrooge.transaction.service.CesiumIonService;
import com.scrooge.transaction.service.FraudReviewService;
import com.scrooge.transaction.service.TransactionService;
import com.scrooge.transaction.fraud.SqsFraudQueue;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

@ExtendWith(MockitoExtension.class)
class OwaspApiTop10TransactionServiceTest {

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private CesiumIonService cesiumIonService;

    @Mock
    private AgentClientLookupService agentClientLookupService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private SqsFraudQueue sqsFraudQueue;

    @InjectMocks
    private TransactionService transactionService;

    @InjectMocks
    private FraudReviewService fraudReviewService;

    @Test
    void api4_resourceConsumption_globalListLimitIsCappedAt100() {
        when(transactionRepository.queryGlobalPartitionNewestFirst(anyInt(), any()))
                .thenReturn(new TransactionRepository.GlobalAdminQueryPage(List.of(), Map.of()));

        transactionService.listTransactionsForAdmin(1000, null);

        verify(transactionRepository).queryGlobalPartitionNewestFirst(100, null);
    }

    @Test
    void api6_sensitiveBusinessFlow_resolveRequiresPendingReviewState() {
        Transaction existing = Transaction.builder()
                .transactionId("tx-1")
                .status(TransactionStatus.COMPLETED)
                .build();
        when(transactionRepository.findById("tx-1")).thenReturn(Optional.of(existing));

        ResolveRequest req = new ResolveRequest();
        req.setAction(ResolveRequest.ResolutionAction.BLOCK);

        assertThatThrownBy(() -> fraudReviewService.resolve("tx-1", req))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not in PENDING_REVIEW");
    }

    @Test
    void api7_ssrf_urlLikeInputIsTreatedAsDataAndDoesNotTriggerExternalLookups() throws Exception {
        var request = com.scrooge.transaction.dto.TransactionDto.CreateRequest.builder()
                .clientId("http://169.254.169.254/latest/meta-data")
                .accountId("acct-ssrf-test")
                .agentId("agent-1")
                .type(TransactionType.D)
                .amount(new BigDecimal("10.00"))
                .date(LocalDate.now())
                .status(TransactionStatus.COMPLETED)
                .country("SG")
                .build();
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");

        transactionService.createTransaction(request);

        verify(agentClientLookupService, never()).resolveClientIds(anyString(), anyString());
        verify(cesiumIonService, never()).fetchTerrainEndpoint();
    }

    @Test
    void api10_unsafeApiConsumption_propagatesBearerTokenToOwnershipLookup() {
        when(agentClientLookupService.resolveClientIds("agent-7", "jwt-abc"))
                .thenReturn(List.of("client-a"));
        when(transactionRepository.findByClientId("client-a")).thenReturn(List.of());

        transactionService.getTransactionsByAgentId("agent-7", "jwt-abc");

        verify(agentClientLookupService).resolveClientIds("agent-7", "jwt-abc");
    }
}
