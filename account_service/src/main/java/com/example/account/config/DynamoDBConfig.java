package com.example.account.config;

import java.net.URI;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

@Configuration
@Profile("!test")
public class DynamoDBConfig {

    private final DynamoDbProperties props;

    public DynamoDBConfig(DynamoDbProperties props) {
        this.props = props;
    }

    @Bean
    public DynamoDbClient dynamoDbClient() {
        String endpoint = props.getEndpoint();
        
        return DynamoDbClient.builder()
                .region(Region.US_EAST_1)
                .endpointOverride(URI.create(endpoint + ':' + props.getPort()))
                .credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(props.getAccessKeyId(), props.getSecretAccessKey()) // local doesn't validate these, but they can't be blank
                ))
                .build();
    }
}