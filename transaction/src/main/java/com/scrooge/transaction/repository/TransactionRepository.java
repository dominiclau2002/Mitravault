package com.scrooge.transaction.repository;

import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Repository
@RequiredArgsConstructor
public class TransactionRepository {

    private final DynamoDbClient dynamoDbClient;

    @Value("${aws.dynamodb.table-name}")
    private String tableName;

    private static final String ATTR_ID        = "id";
    private static final String ATTR_CLIENT_ID = "clientId";
    private static final String ATTR_TYPE      = "type";
    private static final String ATTR_AMOUNT    = "amount";
    private static final String ATTR_DATE      = "date";
    private static final String ATTR_STATUS    = "status";
    private static final String GSI_CLIENT_ID  = "clientId-index";

    public void save(Transaction transaction) {
        log.debug("Saving transaction id={}", transaction.getId());
        dynamoDbClient.putItem(PutItemRequest.builder()
                .tableName(tableName)
                .item(toAttributeMap(transaction))
                .build());
    }

    public Optional<Transaction> findById(String id) {
        log.debug("Finding transaction id={}", id);
        var response = dynamoDbClient.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(ATTR_ID, AttributeValue.fromS(id)))
                .build());
        return response.hasItem() ? Optional.of(fromAttributeMap(response.item())) : Optional.empty();
    }

    public List<Transaction> findByClientId(String clientId) {
        log.debug("Querying transactions for clientId={}", clientId);
        var response = dynamoDbClient.query(QueryRequest.builder()
                .tableName(tableName)
                .indexName(GSI_CLIENT_ID)
                .keyConditionExpression("clientId = :clientId")
                .expressionAttributeValues(Map.of(
                        ":clientId", AttributeValue.fromS(clientId)
                ))
                .build());
        return response.items().stream()
                .map(this::fromAttributeMap)
                .toList();
    }

    public boolean deleteById(String id) {
        log.debug("Deleting transaction id={}", id);
        if (findById(id).isEmpty()) return false;
        dynamoDbClient.deleteItem(DeleteItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(ATTR_ID, AttributeValue.fromS(id)))
                .build());
        return true;
    }

    private Map<String, AttributeValue> toAttributeMap(Transaction t) {
        return Map.of(
                ATTR_ID,        AttributeValue.fromS(t.getId()),
                ATTR_CLIENT_ID, AttributeValue.fromS(t.getClientId()),
                ATTR_TYPE,      AttributeValue.fromS(t.getType().name()),
                ATTR_AMOUNT,    AttributeValue.fromN(t.getAmount().toPlainString()),
                ATTR_DATE,      AttributeValue.fromS(t.getDate().toString()),
                ATTR_STATUS,    AttributeValue.fromS(t.getStatus().name())
        );
    }

    private Transaction fromAttributeMap(Map<String, AttributeValue> item) {
        return Transaction.builder()
                .id(item.get(ATTR_ID).s())
                .clientId(item.get(ATTR_CLIENT_ID).s())
                .type(TransactionType.valueOf(item.get(ATTR_TYPE).s()))
                .amount(new BigDecimal(item.get(ATTR_AMOUNT).n()))
                .date(LocalDate.parse(item.get(ATTR_DATE).s()))
                .status(TransactionStatus.valueOf(item.get(ATTR_STATUS).s()))
                .build();
    }
}
