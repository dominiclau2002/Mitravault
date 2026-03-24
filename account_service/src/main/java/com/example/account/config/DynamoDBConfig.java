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
        var builder = DynamoDbClient.builder()
                .region(Region.of(props.getRegion()));

        if (props.isTesting()) {
            // Local dev: point at dynamodb-local with dummy credentials
            builder.endpointOverride(URI.create(props.getEndpoint() + ':' + props.getPort()))
                   .credentialsProvider(StaticCredentialsProvider.create(
                       AwsBasicCredentials.create(props.getAccessKeyId(), props.getSecretAccessKey())
                   ));
        }
        // else: real AWS DynamoDB — SDK resolves endpoint from region and uses ECS task role automatically

        return builder.build();
    }
}