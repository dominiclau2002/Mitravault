package com.scrooge.transaction.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "transaction-service.security")
public class SecurityProperties {
    private Cognito cognito = new Cognito();

    @Data
    public static class Cognito {
        private String issuerUri;
        private String audience;
        private String jwksUri;
    }
}
