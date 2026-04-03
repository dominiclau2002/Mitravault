package com.scrooge.clientservice.integration.security;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.scrooge.clientservice.api.InboxMetricsResponse;
import com.scrooge.clientservice.config.HttpSecurityConfig;
import com.scrooge.clientservice.controller.InboxMetricsController;
import com.scrooge.clientservice.controller.RestExceptionHandler;
import com.scrooge.clientservice.service.InboxMetricsService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = InboxMetricsController.class)
@Import({
        RestExceptionHandler.class,
        HttpSecurityConfig.class
})
class InboxMetricsEndpointSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InboxMetricsService metricsService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void monitoringEndpointWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/monitoring/inbox"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void monitoringEndpointWithValidTokenReturnsMetrics() throws Exception {
        when(metricsService.snapshot()).thenReturn(
                new InboxMetricsResponse(3L, 2L, 5L, 42L, 1L, "2026-03-15T10:00:00Z"));
        when(jwtDecoder.decode("service-token")).thenReturn(serviceJwt());

        mockMvc.perform(get("/api/v1/monitoring/inbox")
                        .header("Authorization", "Bearer service-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reassignmentDeadLetterCount").value(3))
                .andExpect(jsonPath("$.gdprDeadLetterCount").value(2))
                .andExpect(jsonPath("$.totalDeadLetterCount").value(5))
                .andExpect(jsonPath("$.oldestReassignmentDeadLetterAgeMinutes").value(42))
                .andExpect(jsonPath("$.reassignmentFailedDueCount").value(1))
                .andExpect(jsonPath("$.observedAt").value("2026-03-15T10:00:00Z"));
    }

    private static Jwt serviceJwt() {
        return Jwt.withTokenValue("service-token")
                .header("alg", "none")
                .subject("service-monitor")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }
}
