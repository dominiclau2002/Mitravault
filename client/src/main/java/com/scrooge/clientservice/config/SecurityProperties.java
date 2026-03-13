package com.scrooge.clientservice.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "client-service.security")
public class SecurityProperties {
    private Cognito cognito = new Cognito();

    @Data
    public static class Cognito {
        private String issuerUri;
        private String audience;
        private String jwksUri;
        private Duration jwksCacheTtl = Duration.ofMinutes(5);
    }

}
