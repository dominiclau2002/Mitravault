package com.scrooge.clientservice.integration.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.isOneOf;

import com.scrooge.clientservice.api.GdprErasureJobResponse;
import com.scrooge.clientservice.controller.ClientController;
import com.scrooge.clientservice.controller.RestExceptionHandler;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.service.ClientCommand;
import java.time.Instant;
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

@WebMvcTest(controllers = ClientController.class)
@Import({
        RestExceptionHandler.class,
        com.scrooge.clientservice.config.HttpSecurityConfig.class
})
class OwaspApiTop10ClientWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ClientApplicationService service;

    @MockBean
    private JwtDecoder jwtDecoder;

    @Test
    void api2_brokenAuthentication_missingTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/clients"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void api3_bopla_hiddenFieldsInPatchPayloadAreIgnoredByBinding() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.updateClient(any(), any())).thenReturn(7L);

        mockMvc.perform(patch("/api/v1/clients/7")
                        .header("Authorization", "Bearer agent-token")
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "Janet",
                                  "verificationStatus": "VERIFIED",
                                  "agentId": "admin-hijack",
                                  "clientId": 999
                                }
                                """))
                .andExpect(status().isOk());

        ArgumentCaptor<ClientCommand> commandCaptor = ArgumentCaptor.forClass(ClientCommand.class);
        verify(service).updateClient(commandCaptor.capture(), any());
        ClientCommand command = commandCaptor.getValue();
        // Path variable must win over payload for object-level targeting.
        org.junit.jupiter.api.Assertions.assertEquals(7L, command.getClientId());
        // Known mapped field still binds.
        org.junit.jupiter.api.Assertions.assertEquals("Janet", command.getFirstName());
    }

    @Test
    void api8_securityMisconfiguration_nosniffHeaderIsPresent() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.getClients(any())).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/clients")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void api9_inventoryManagement_docsEndpointNotPublicByDefault() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().is(isOneOf(401, 404)));
    }

    @Test
    void api10_unsafeApiConsumption_forwardedBearerTokenUsedForGdprFlow() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.gdprDeleteClient(eq(7L), any(), eq("agent-token")))
                .thenReturn(new GdprErasureJobResponse(
                        "req-7",
                        7L,
                        "PENDING",
                        "PENDING",
                        "PENDING",
                        "PENDING",
                        "PENDING",
                        0,
                        null,
                        false,
                        "2026-04-03T10:00:00Z",
                        "2026-04-03T10:00:00Z",
                        null));

        mockMvc.perform(delete("/api/v1/clients/7/gdpr")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isAccepted());
    }

    private static Jwt agentJwt() {
        return Jwt.withTokenValue("agent-token")
                .header("alg", "none")
                .subject("agent-1")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }
}
