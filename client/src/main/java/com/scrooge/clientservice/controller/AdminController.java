package com.scrooge.clientservice.controller;

import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.RequestActorResolver;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.EmailOutboxService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin-only operations for platform management and diagnostics.
 */
@RestController
@RequestMapping("/api/v1/monitoring")
@RequiredArgsConstructor
public class AdminController {

    private static final String TEST_EMAIL_RECIPIENT = "lauweibin77@gmail.com";

    private final EmailOutboxService emailOutboxService;

    /**
     * Sends a test email through the full pipeline (outbox → SQS → email-worker → SES)
     * to verify the email integration is correctly configured.
     * Admin role required.
     */
    @PostMapping("/test-email")
    public ResponseEntity<Map<String, String>> sendTestEmail(JwtAuthenticationToken authentication) {
        RequestActor actor = RequestActorResolver.fromJwt(
                authentication != null ? authentication.getToken() : null);
        if (!actor.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("Admin role required");
        }
        emailOutboxService.enqueueClientLifecycleEmail(
                null,
                TEST_EMAIL_RECIPIENT,
                "Scrooge Bank CRM – Email Integration Test",
                "This is an automated test email sent from the Scrooge Global Bank CRM admin panel.\n\n"
                        + "If you received this, the SES email pipeline is working correctly.\n\n"
                        + "Regards,\nScrooge Global Bank CRM"
        );
        return ResponseEntity.ok(Map.of("message", "Test email queued for " + TEST_EMAIL_RECIPIENT));
    }
}
