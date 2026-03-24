package com.example.account.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "account-service.dynamodb")
public class DynamoDbProperties{

    private String endpoint;
    private String accessKeyId;
    private String secretAccessKey;
    public int port;
    boolean testing;

    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }

    public String getAccessKeyId() { return accessKeyId; }
    public void setAccessKeyId(String accessKeyId) { this.accessKeyId = accessKeyId; }

    public String getSecretAccessKey() { return secretAccessKey; }
    public void setSecretAccessKey(String secretAccessKey) { this.secretAccessKey = secretAccessKey; }

    public int getPort() { return port;}
    public void setPort(int port) { this.port = port; }

    public boolean isTesting() { return testing; }
    public void setTesting(boolean testing) { this.testing = testing; }

    private String region;
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
}
