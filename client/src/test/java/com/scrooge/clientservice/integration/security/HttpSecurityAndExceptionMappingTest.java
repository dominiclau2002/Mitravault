package com.scrooge.clientservice.integration.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.scrooge.clientservice.controller.ClientController;
import com.scrooge.clientservice.controller.RestExceptionHandler;
import com.scrooge.clientservice.api.GdprErasureJobResponse;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.service.ClientApplicationService;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ClientController.class)
@Import({
        RestExceptionHandler.class,
        com.scrooge.clientservice.config.HttpSecurityConfig.class
})
class HttpSecurityAndExceptionMappingTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ClientApplicationService service;

    @MockBean
    private JwtDecoder jwtDecoder;

    @Test
    void apiEndpointWithoutTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/clients/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listEndpointWithoutTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/clients"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiEndpointWithInvalidBearerTokenReturnsUnauthorized() throws Exception {
        when(jwtDecoder.decode("bad-token")).thenThrow(new BadJwtException("bad token"));

        mockMvc.perform(get("/api/v1/clients/1")
                        .header("Authorization", "Bearer bad-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void endpointWithMissingGroupsClaimReturnsUnauthorized() throws Exception {
        when(jwtDecoder.decode("token-no-groups")).thenReturn(jwtWithoutGroups());

        mockMvc.perform(patch("/api/v1/clients/1")
                        .contentType(APPLICATION_JSON)
                        .content("{\"firstName\":\"Amy\"}")
                        .header("Authorization", "Bearer token-no-groups"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void endpointWithMissingSubjectClaimReturnsUnauthorized() throws Exception {
        when(jwtDecoder.decode("token-no-sub")).thenReturn(jwtWithoutSub());

        mockMvc.perform(delete("/api/v1/clients/1")
                        .header("Authorization", "Bearer token-no-sub"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void forbiddenFromServiceIsMappedTo403() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.getClient(eq(1L), any())).thenThrow(new ForbiddenException("Role not permitted"));

        mockMvc.perform(get("/api/v1/clients/1")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void listForbiddenFromServiceIsMappedTo403() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.getClients(any())).thenThrow(new ForbiddenException("Role not permitted"));

        mockMvc.perform(get("/api/v1/clients")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void notFoundFromServiceIsMappedTo404() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.getClient(eq(1L), any())).thenThrow(new NotFoundException("Client not found"));

        mockMvc.perform(get("/api/v1/clients/1")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isNotFound());
    }

    @Test
    void gdprDeleteEnqueueReturnsAccepted() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.gdprDeleteClient(eq(1L), any(), any()))
                .thenReturn(new GdprErasureJobResponse(
                        "req-1",
                        1L,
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

        mockMvc.perform(delete("/api/v1/clients/1/gdpr")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isAccepted());
    }

    @Test
    void validTokenCanAccessProtectedEndpoint() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.getClient(eq(1L), any())).thenReturn(sampleEntity(1L));

        mockMvc.perform(get("/api/v1/clients/1")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isOk());
    }

    @Test
    void validTokenCanAccessOwnedListEndpoint() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.getClients(any())).thenReturn(List.of(sampleEntity(1L), sampleEntity(2L)));

        mockMvc.perform(get("/api/v1/clients")
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isOk());
    }

    @Test
    void validTokenCreateEndpointRespondsCreated() throws Exception {
        when(jwtDecoder.decode("agent-token")).thenReturn(agentJwt());
        when(service.createClient(any(), any())).thenReturn(99L);

        mockMvc.perform(post("/api/v1/clients")
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName":"Amy",
                                  "lastName":"Ng"
                                }
                                """)
                        .header("Authorization", "Bearer agent-token"))
                .andExpect(status().isCreated());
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

    private static Jwt jwtWithoutGroups() {
        return Jwt.withTokenValue("token-no-groups")
                .header("alg", "none")
                .subject("agent-1")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private static Jwt jwtWithoutSub() {
        return Jwt.withTokenValue("token-no-sub")
                .header("alg", "none")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private static ClientEntity sampleEntity(Long id) {
        ClientEntity entity = new ClientEntity();
        entity.setClientId(id);
        entity.setAgentId("agent-1");
        entity.setFirstName("Jane");
        entity.setLastName("Doe");
        entity.setDateOfBirth(LocalDate.of(1995, 2, 10));
        entity.setGender("Female");
        entity.setEmail("jane.doe@example.com");
        entity.setPhone("6591234567");
        entity.setAddress("1 Market Street");
        entity.setCity("Singapore");
        entity.setState("Central");
        entity.setCountry("Singapore");
        entity.setPostalCode("048946");
        entity.setVerificationStatus(VerificationStatus.PENDING);
        return entity;
    }

}
