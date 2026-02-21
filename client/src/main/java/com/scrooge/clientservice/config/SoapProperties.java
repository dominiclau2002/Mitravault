package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "client-service.soap")
public class SoapProperties {
    private String basePath;
    private String namespace;
}
