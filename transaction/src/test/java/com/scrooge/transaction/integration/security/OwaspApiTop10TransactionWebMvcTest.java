package com.scrooge.transaction.integration.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.scrooge.transaction.controller.FraudReviewController;
import com.scrooge.transaction.controller.TransactionController;
import com.scrooge.transaction.dto.TransactionDto;
import com.scrooge.transaction.exception.GlobalExceptionHandler;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import com.scrooge.transaction.service.FraudReviewService;
import com.scrooge.transaction.service.TransactionService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {TransactionController.class, FraudReviewController.class})
@Import({
        GlobalExceptionHandler.class,
        com.scrooge.transaction.config.HttpSecurityConfig.class
})
class OwaspApiTop10TransactionWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private TransactionService transactionService;

    @MockBean
    private FraudReviewService fraudReviewService;

    @MockBean
    private JwtDecoder jwtDecoder;

    @Test
    void api1_bola_transactionByIdRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/transactions/tx-1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void api2_brokenAuthentication_adminEndpointRejectsMissingToken() throws Exception {
        mockMvc.perform(get("/api/v1/transactions/admin?limit=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void api3_bopla_createIgnoresUndeclaredRiskFields() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(transactionService.createTransaction(any())).thenReturn(sampleResponse("tx-created"));

        mockMvc.perform(post("/api/v1/transactions")
                        .header("Authorization", "Bearer agent-token")
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "clientId": "client-1",
                                  "accountId": "acct-1",
                                  "agentId": "agent-1",
                                  "type": "D",
                                  "amount": 123.45,
                                  "date": "2026-04-05",
                                  "status": "COMPLETED",
                                  "country": "SG",
                                  "riskScore": 100,
                                  "triggeredSignals": "FORCED",
                                  "aiExplanation": "inject"
                                }
                                """))
                .andExpect(status().isCreated());

        ArgumentCaptor<TransactionDto.CreateRequest> captor = ArgumentCaptor.forClass(TransactionDto.CreateRequest.class);
        verify(transactionService).createTransaction(captor.capture());
        TransactionDto.CreateRequest request = captor.getValue();
        org.junit.jupiter.api.Assertions.assertEquals("client-1", request.getClientId());
        org.junit.jupiter.api.Assertions.assertEquals(TransactionType.D, request.getType());
    }

    @Test
    void api5_functionLevelAuthz_agentCannotCallAdminList() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());

        mockMvc.perform(get("/api/v1/transactions/admin?limit=1")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCannotPerformAnyTransactionAction() throws Exception {
        when(jwtDecoder.decode("admin-token")).thenReturn(adminJwt());

        mockMvc.perform(get("/api/v1/transactions?clientId=client-1")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(transactionService);
    }

    @Test
    void adminCannotPerformAnyFraudAction() throws Exception {
        when(jwtDecoder.decode("admin-token")).thenReturn(adminJwt());

        mockMvc.perform(get("/api/v1/fraud/pending")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(fraudReviewService);
    }

    @Test
    void rootAdminCannotPerformAnyTransactionAction() throws Exception {
        when(jwtDecoder.decode("root-admin-token")).thenReturn(rootAdminJwt());

        mockMvc.perform(get("/api/v1/transactions?clientId=client-1")
                        .header("Authorization", "Bearer root-admin-token"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(transactionService);
    }

    @Test
    void api8_securityMisconfiguration_genericErrorsDoNotExposeStackTrace() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(transactionService.getTransactionsByClientId("client-x"))
                .thenThrow(new RuntimeException("db password is secret"));

        mockMvc.perform(get("/api/v1/transactions?clientId=client-x")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @Test
    void api9_inventoryManagement_unknownAdminRouteIsNotReachableAsBusinessEndpoint() throws Exception {
        when(jwtDecoder.decode("admin-token")).thenReturn(adminJwt());

        mockMvc.perform(get("/api/v1/transactions/admin/legacy")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void api10_unsafeApiConsumption_agentRouteUsesJwtSubjectNotRequestParam() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(transactionService.getTransactionsByAgentId(eq("agent-42"), eq("agent-token")))
                .thenReturn(List.of(sampleResponse("tx-42")));

        mockMvc.perform(get("/api/v1/transactions/agent?agentId=evil-agent")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("tx-42"));
    }

    private static Jwt adminJwt() {
        return Jwt.withTokenValue("admin-token")
                .header("alg", "none")
                .subject("admin-1")
                .claim("cognito:groups", List.of("ADMIN"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private static Jwt agentJwt() {
        return Jwt.withTokenValue("agent-token")
                .header("alg", "none")
                .subject("agent-42")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private static Jwt rootAdminJwt() {
        return Jwt.withTokenValue("root-admin-token")
                .header("alg", "none")
                .subject("root-admin-1")
                .claim("cognito:groups", List.of("ROOT_ADMIN"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private static TransactionDto.Response sampleResponse(String id) {
        return TransactionDto.Response.builder()
                .id(id)
                .clientId("client-1")
                .accountId("acct-1")
                .agentId("agent-42")
                .type(TransactionType.D)
                .amount(new BigDecimal("123.45"))
                .date(LocalDate.of(2026, 4, 5))
                .status(TransactionStatus.COMPLETED)
                .country("SG")
                .createdAt(Instant.now().toEpochMilli())
                .build();
    }
}
