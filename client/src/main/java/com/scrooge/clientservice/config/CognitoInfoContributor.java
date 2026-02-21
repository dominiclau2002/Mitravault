package com.scrooge.clientservice.config;

import java.util.Map;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

/**
 * Adds Cognito issuer and JWKS URI to /actuator/info for debugging.
 */
@Component
public class CognitoInfoContributor implements InfoContributor {

    private final SecurityProperties securityProperties;

    public CognitoInfoContributor(SecurityProperties securityProperties) {
        this.securityProperties = securityProperties;
    }

    @Override
    public void contribute(Info.Builder builder) {
        SecurityProperties.Cognito cognito = securityProperties.getCognito();
        builder.withDetail("cognito", Map.of(
                "issuer", cognito.getIssuerUri(),
                "jwksUri", cognito.getJwksUri(),
                "audience", cognito.getAudience()));
    }
}
