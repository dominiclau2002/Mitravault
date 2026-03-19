package com.scrooge.transaction.lambda;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;

/**
 * Builds AWS SDK clients for Lambda handlers (no Spring context).
 * Configuration is read from environment variables so the same JAR works
 * locally (DynamoDB Local / LocalStack) and on real AWS.
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code AWS_REGION} — AWS region (default: ap-southeast-1)</li>
 *   <li>{@code DYNAMODB_ENDPOINT} — override for local dev (e.g. http://localhost:8000)</li>
 * </ul>
 */
final class LambdaClientFactory {

    private LambdaClientFactory() {}

    static DynamoDbClient dynamoDbClient() {
        String region   = env("AWS_REGION", "ap-southeast-1");
        String endpoint = env("DYNAMODB_ENDPOINT", "");

        var builder = DynamoDbClient.builder().region(Region.of(region));

        if (!endpoint.isBlank()) {
            builder.endpointOverride(URI.create(endpoint))
                   .credentialsProvider(StaticCredentialsProvider.create(
                           AwsBasicCredentials.create("local", "local")));
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }

        return builder.build();
    }

    static S3Client s3Client() {
        String region = env("AWS_REGION", "ap-southeast-1");

        return S3Client.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }

    static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return (value != null && !value.isBlank()) ? value : defaultValue;
    }
}
