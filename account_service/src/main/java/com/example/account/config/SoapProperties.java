package com.example.account.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "account-service.soap")
public class SoapProperties {
    private String basePath;
    private String namespace;
}
