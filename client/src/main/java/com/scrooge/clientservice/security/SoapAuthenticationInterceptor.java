package com.scrooge.clientservice.security;

import com.scrooge.clientservice.fault.UnauthorizedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.soap.saaj.SaajSoapMessage;

/**
 * Authentication interceptor that validates JWT from SOAP header
 * and establishes authenticated RequestActor for downstream RBAC enforcement.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SoapAuthenticationInterceptor implements EndpointInterceptor {
    private final CognitoJwtValidator jwtValidator;

    /**
     * Intercepts incoming SOAP request to:
     * - Extract Bearer JWT from header
     * - Validate token using CognitoJwtValidator
     * - Build and store RequestActor for authorization checks
     * Throws UnauthorizedException if authentication fails.
     */
    @Override
    public boolean handleRequest(MessageContext messageContext, Object endpoint) {
        log.info("SOAP auth interceptor invoked");
        if (!(messageContext.getRequest() instanceof SaajSoapMessage soapRequest)) {
            log.warn("Rejected request: unexpected message type");
            throw new UnauthorizedException("Unexpected message type");
        }
        try {
            String token = SoapAuthorizationHeaderExtractor.extractBearerToken(soapRequest);
            log.info("[CHECKPOINT 1] SOAP auth: extracted token from header, length={}", token != null ? token.length() : 0);
            RequestActorHolder.set(jwtValidator.validateAndBuildActor(token));
            log.info("[CHECKPOINT 2] SOAP auth: validation succeeded");
            return true;
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            log.warn("SOAP auth failed: {} - {} (cause: {})",
                    ex.getClass().getSimpleName(), ex.getMessage(),
                    cause != ex ? cause.getMessage() : "-");
            throw ex instanceof UnauthorizedException ? (UnauthorizedException) ex : new UnauthorizedException(ex.getMessage());
        }
    }

    @Override
    public boolean handleResponse(MessageContext messageContext, Object endpoint) {
        RequestActorHolder.clear();
        return true;
    }

    @Override
    public boolean handleFault(MessageContext messageContext, Object endpoint) {
        RequestActorHolder.clear();
        return true;
    }

    @Override
    public void afterCompletion(MessageContext messageContext, Object endpoint, Exception ex) {
        try {
            RequestActorHolder.clear();
        } catch (Exception cleanupEx) {
            log.error("Failed to clear RequestActorHolder", cleanupEx);
        }
    }
}
