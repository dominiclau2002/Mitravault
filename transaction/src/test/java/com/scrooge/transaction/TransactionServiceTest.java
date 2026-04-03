package com.scrooge.transaction;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.exception.TransactionNotFoundException;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import com.scrooge.transaction.outbox.OutboxEntry;
import com.scrooge.transaction.repository.TransactionRepository;
import com.scrooge.transaction.service.AgentClientLookupService;
import com.scrooge.transaction.service.CesiumIonService;
import com.scrooge.transaction.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private CesiumIonService cesiumIonService;

    @Mock
    private AgentClientLookupService agentClientLookupService;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private TransactionService transactionService;

    @Test
    void createTransaction_shouldSaveAndReturnResponse() throws Exception {
        var request = CreateRequest.builder()
                .clientId("client-001")
                .accountId("acct-001")
                .type(TransactionType.D)
                .amount(new BigDecimal("500.00"))
                .date(LocalDate.now())
                .status(TransactionStatus.COMPLETED)
                .build();

        doNothing().when(transactionRepository).saveWithOutbox(any(Transaction.class), any(OutboxEntry.class));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");

        Response response = transactionService.createTransaction(request);

        assertThat(response.getId()).isNotBlank();
        assertThat(response.getClientId()).isEqualTo("client-001");
        assertThat(response.getAccountId()).isEqualTo("acct-001");
        assertThat(response.getType()).isEqualTo(TransactionType.D);
        assertThat(response.getAmount()).isEqualByComparingTo("500.00");
        verify(transactionRepository).saveWithOutbox(any(Transaction.class), any(OutboxEntry.class));
    }

    @Test
    void getTransactionById_shouldReturnResponse_whenFound() {
        var transaction = Transaction.builder()
                .transactionId("txn-001").clientId("client-001").accountId("acct-001")
                .type(TransactionType.W).amount(new BigDecimal("100.00"))
                .date(LocalDate.now()).status(TransactionStatus.PENDING)
                .build();

        when(transactionRepository.findById("txn-001")).thenReturn(Optional.of(transaction));

        Response response = transactionService.getTransactionById("txn-001");
        assertThat(response.getId()).isEqualTo("txn-001");
        assertThat(response.getAccountId()).isEqualTo("acct-001");
        assertThat(response.getStatus()).isEqualTo(TransactionStatus.PENDING);
    }

    @Test
    void getTransactionById_shouldThrow_whenNotFound() {
        when(transactionRepository.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> transactionService.getTransactionById("missing"))
                .isInstanceOf(TransactionNotFoundException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void getTransactionsByClientId_shouldReturnList() {
        var transaction = Transaction.builder()
                .transactionId("txn-001").clientId("client-001").accountId("acct-001")
                .type(TransactionType.D).amount(new BigDecimal("250.00"))
                .date(LocalDate.now()).status(TransactionStatus.COMPLETED)
                .build();

        when(transactionRepository.findByClientId("client-001")).thenReturn(List.of(transaction));

        List<Response> results = transactionService.getTransactionsByClientId("client-001");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getClientId()).isEqualTo("client-001");
        assertThat(results.get(0).getAccountId()).isEqualTo("acct-001");
    }

    @Test
    void deleteTransaction_shouldThrow_whenNotFound() {
        when(transactionRepository.deleteById("missing")).thenReturn(false);
        assertThatThrownBy(() -> transactionService.deleteTransaction("missing"))
                .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void getTransactionsByAgentId_shouldAggregateAcrossOwnedClients() {
        var newer = Transaction.builder()
                .transactionId("txn-200")
                .clientId("client-200")
                .type(TransactionType.D)
                .amount(new BigDecimal("100.00"))
                .date(LocalDate.of(2026, 3, 12))
                .timestamp(200L)
                .status(TransactionStatus.COMPLETED)
                .build();

        var older = Transaction.builder()
                .transactionId("txn-100")
                .clientId("client-100")
                .type(TransactionType.W)
                .amount(new BigDecimal("40.00"))
                .date(LocalDate.of(2026, 3, 10))
                .timestamp(100L)
                .status(TransactionStatus.COMPLETED)
                .build();

        when(agentClientLookupService.resolveClientIds("agent-1", "token-abc"))
                .thenReturn(List.of("client-100", "client-200"));
        when(transactionRepository.findByClientId("client-100")).thenReturn(List.of(older));
        when(transactionRepository.findByClientId("client-200")).thenReturn(List.of(newer));

        List<Response> results = transactionService.getTransactionsByAgentId("agent-1", "token-abc");

        assertThat(results).hasSize(2);
        assertThat(results).extracting(Response::getId).containsExactly("txn-200", "txn-100");
    }

    @Test
    void getTransactionsByAgentId_shouldReturnEmpty_whenAgentHasNoClients() {
        when(agentClientLookupService.resolveClientIds("agent-1", "token-abc"))
                .thenReturn(List.of());

        List<Response> results = transactionService.getTransactionsByAgentId("agent-1", "token-abc");

        assertThat(results).isEmpty();
        verify(transactionRepository, never()).findByClientId(anyString());
    }

    @Test
    void getGlobalViewData_shouldBuildInboundAndOutboundFlows() {
        var inbound = Transaction.builder()
                .transactionId("txn-in")
                .clientId("client-001")
                .type(TransactionType.D)
                .amount(new BigDecimal("250.00"))
                .date(LocalDate.of(2026, 3, 10))
                .timestamp(200L)
                .status(TransactionStatus.COMPLETED)
                .country("US")
                .build();

        var outbound = Transaction.builder()
                .transactionId("txn-out")
                .clientId("client-001")
                .type(TransactionType.W)
                .amount(new BigDecimal("120.00"))
                .date(LocalDate.of(2026, 3, 9))
                .timestamp(100L)
                .status(TransactionStatus.COMPLETED)
                .country("JP")
                .build();

        when(transactionRepository.findByClientId("client-001")).thenReturn(List.of(inbound, outbound));
        when(cesiumIonService.fetchTerrainEndpoint()).thenReturn(Optional.empty());

        var result = transactionService.getGlobalViewData(
                List.of("client-001"),
                "all",
                null,
                null,
                null,
                null,
                100
        );

        assertThat(result.getTotal()).isEqualTo(2);
        assertThat(result.getSummary().getInboundCount()).isEqualTo(1);
        assertThat(result.getSummary().getOutboundCount()).isEqualTo(1);
        assertThat(result.getSummary().getInboundAmount()).isEqualByComparingTo("250.00");
        assertThat(result.getSummary().getOutboundAmount()).isEqualByComparingTo("120.00");

        assertThat(result.getItems())
                .extracting("transactionId")
                .containsExactly("txn-in", "txn-out");
    }

    @Test
    void getGlobalViewData_shouldApplyTypeAndAmountFilters() {
        var deposit = Transaction.builder()
                .transactionId("txn-1")
                .clientId("client-001")
                .type(TransactionType.D)
                .amount(new BigDecimal("80.00"))
                .date(LocalDate.of(2026, 3, 11))
                .timestamp(300L)
                .status(TransactionStatus.COMPLETED)
                .country("MY")
                .build();

        var withdrawal = Transaction.builder()
                .transactionId("txn-2")
                .clientId("client-001")
                .type(TransactionType.W)
                .amount(new BigDecimal("400.00"))
                .date(LocalDate.of(2026, 3, 12))
                .timestamp(400L)
                .status(TransactionStatus.COMPLETED)
                .country("MY")
                .build();

        when(transactionRepository.findByClientId("client-001")).thenReturn(List.of(deposit, withdrawal));
        when(cesiumIonService.fetchTerrainEndpoint()).thenReturn(Optional.empty());

        var result = transactionService.getGlobalViewData(
                List.of("client-001"),
                "W",
                null,
                null,
                new BigDecimal("100.00"),
                null,
                100
        );

        assertThat(result.getTotal()).isEqualTo(1);
        assertThat(result.getItems().get(0).getTransactionId()).isEqualTo("txn-2");
        assertThat(result.getSummary().getInboundCount()).isEqualTo(0);
        assertThat(result.getSummary().getOutboundCount()).isEqualTo(1);
    }
}
