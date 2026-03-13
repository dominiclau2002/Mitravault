package com.example.account.integration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "account-service.test")
public class TestProperties {

    private String jwtIssueUrl;

    public String getJwtIssueUrl() { return jwtIssueUrl; }
    public void setJwtIssueUrl(String jwtIssueUrl) { this.jwtIssueUrl = jwtIssueUrl; }
    
}
