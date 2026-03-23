package com.scrooge.transaction;

import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.exception.TransactionNotFoundException;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import com.scrooge.transaction.repository.TransactionRepository;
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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private TransactionService transactionService;

    @Test
    void createTransaction_shouldSaveAndReturnResponse() {
        var request = CreateRequest.builder()
                .clientId("client-001")
                .type(TransactionType.D)
                .amount(new BigDecimal("500.00"))
                .date(LocalDate.now())
                .status(TransactionStatus.COMPLETED)
                .build();

        doNothing().when(transactionRepository).save(any());

        Response response = transactionService.createTransaction(request);

        assertThat(response.getId()).isNotBlank();
        assertThat(response.getClientId()).isEqualTo("client-001");
        assertThat(response.getType()).isEqualTo(TransactionType.D);
        assertThat(response.getAmount()).isEqualByComparingTo("500.00");
        verify(transactionRepository).save(any(Transaction.class));
    }

    @Test
    void getTransactionById_shouldReturnResponse_whenFound() {
        var transaction = Transaction.builder()
                .transactionId("txn-001").clientId("client-001")
                .type(TransactionType.W).amount(new BigDecimal("100.00"))
                .date(LocalDate.now()).status(TransactionStatus.PENDING)
                .build();

        when(transactionRepository.findById("txn-001")).thenReturn(Optional.of(transaction));

        Response response = transactionService.getTransactionById("txn-001");
        assertThat(response.getId()).isEqualTo("txn-001");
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
                .transactionId("txn-001").clientId("client-001")
                .type(TransactionType.D).amount(new BigDecimal("250.00"))
                .date(LocalDate.now()).status(TransactionStatus.COMPLETED)
                .build();

        when(transactionRepository.findByClientId("client-001")).thenReturn(List.of(transaction));

        List<Response> results = transactionService.getTransactionsByClientId("client-001");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getClientId()).isEqualTo("client-001");
    }

    @Test
    void deleteTransaction_shouldThrow_whenNotFound() {
        when(transactionRepository.deleteById("missing")).thenReturn(false);
        assertThatThrownBy(() -> transactionService.deleteTransaction("missing"))
                .isInstanceOf(TransactionNotFoundException.class);
    }
}
