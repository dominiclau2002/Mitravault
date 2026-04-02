package com.scrooge.transaction.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
    info = @Info(
        title = "Transaction Service API",
        version = "1.0",
        description = "Scrooge Global Bank — transaction management and fraud review endpoints. "
            + "All endpoints except the global-view and per-client queries require a Bearer JWT "
            + "issued by AWS Cognito."
    ),
    security = @SecurityRequirement(name = "bearerAuth")
)
@SecurityScheme(
    name = "bearerAuth",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer",
    bearerFormat = "JWT",
    description = "Paste the Cognito access token (without the 'Bearer ' prefix)"
)
public class OpenApiConfig {
}
