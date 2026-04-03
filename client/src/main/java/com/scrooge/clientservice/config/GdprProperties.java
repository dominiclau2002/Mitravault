package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "client-service.gdpr")
public class GdprProperties {
    private String accountServiceUrl;
    private String transactionServiceUrl;
    private String dynamodbLogsTable;
    private String dynamodbRegion = "ap-southeast-1";
    private String dynamodbEndpoint;
    private String alertEmail;
}
