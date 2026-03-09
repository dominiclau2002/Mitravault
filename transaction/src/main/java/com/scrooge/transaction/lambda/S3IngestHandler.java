package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.S3Event;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class S3IngestHandler implements RequestHandler<S3Event, Void> {

    @Override
    public Void handleRequest(S3Event event, Context context) {
        log.info("S3IngestHandler invoked — {} record(s)", event.getRecords().size());

        event.getRecords().forEach(record -> {
            String bucket = record.getS3().getBucket().getName();
            String key    = record.getS3().getObject().getUrlDecodedKey();
            log.info("Processing S3 object — bucket={} key={}", bucket, key);
            // TODO:
            // 1. Use S3Client to fetch the object at bucket/key
            // 2. Parse the file (CSV or JSON) into Transaction records
            // 3. Save each record to DynamoDB
        });

        return null;
    }
}
