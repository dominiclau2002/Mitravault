package com.example.account.repository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import com.example.account.dto.AccountResponseDTO;
import com.example.account.helper.AccountHelpers;

import software.amazon.awssdk.core.waiters.WaiterResponse;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ListTablesRequest;
import software.amazon.awssdk.services.dynamodb.model.ListTablesResponse;
import software.amazon.awssdk.services.dynamodb.model.Projection;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanResponse;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.CreateTableResponse;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableResponse;
import software.amazon.awssdk.services.dynamodb.waiters.DynamoDbWaiter;

import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;

import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;
import java.lang.StringBuilder;

@Repository
public class AccountRepository {
    
    private final String TABLE_NAME = System.getenv().getOrDefault("DYNAMODB_TABLE_ACCOUNTS", "Account");
    private static final String PRIMARY_KEY = "accountID";

    List<AttributeDefinition> attributeDefinitions = List.of(
        AttributeDefinition.builder().attributeName(PRIMARY_KEY).attributeType(ScalarAttributeType.S).build(),
        AttributeDefinition.builder().attributeName("clientID").attributeType(ScalarAttributeType.S).build(),
        AttributeDefinition.builder().attributeName("accountType").attributeType(ScalarAttributeType.S).build(),
        AttributeDefinition.builder().attributeName("accountStatus").attributeType(ScalarAttributeType.S).build(),
        AttributeDefinition.builder().attributeName("branchID").attributeType(ScalarAttributeType.N).build(),
        AttributeDefinition.builder().attributeName("openingDate").attributeType(ScalarAttributeType.S).build(),
        AttributeDefinition.builder().attributeName("agentID").attributeType(ScalarAttributeType.S).build()
    );

    // Define your GSIs
    List<GlobalSecondaryIndex> gsiList = List.of(
        GlobalSecondaryIndex.builder()
            .indexName("clientID-index")
            .keySchema(
                KeySchemaElement.builder().attributeName("clientID").keyType(KeyType.HASH).build(),
                KeySchemaElement.builder().attributeName("openingDate").keyType(KeyType.RANGE).build()
            )
            .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
            .build(),
        GlobalSecondaryIndex.builder()
            .indexName("accountType-index")
            .keySchema(
                KeySchemaElement.builder().attributeName("accountType").keyType(KeyType.HASH).build(),
                KeySchemaElement.builder().attributeName("openingDate").keyType(KeyType.RANGE).build()
            )
            .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
            .build(),
        GlobalSecondaryIndex.builder()
            .indexName("accountStatus-index")
            .keySchema(
                KeySchemaElement.builder().attributeName("accountStatus").keyType(KeyType.HASH).build(),
                KeySchemaElement.builder().attributeName("openingDate").keyType(KeyType.RANGE).build()
            )
            .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
            .build(),
        GlobalSecondaryIndex.builder()
            .indexName("branchID-index")
            .keySchema(
                KeySchemaElement.builder().attributeName("branchID").keyType(KeyType.HASH).build(),
                KeySchemaElement.builder().attributeName("openingDate").keyType(KeyType.RANGE).build()
            )
            .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
            .build(),
        GlobalSecondaryIndex.builder()
            .indexName("agentID-index")
            .keySchema(
                KeySchemaElement.builder().attributeName("agentID").keyType(KeyType.HASH).build(),
                KeySchemaElement.builder().attributeName("openingDate").keyType(KeyType.RANGE).build()
            )
            .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
            .build()
    );

    private DynamoDbClient ddb;

    @Autowired
    public AccountRepository(DynamoDbClient ddb) {
        this.ddb = ddb;
    }

       public String createTable() {
        DynamoDbWaiter waiter = ddb.waiter();

        CreateTableRequest request = CreateTableRequest.builder()
            .attributeDefinitions(attributeDefinitions)
            .keySchema(
                KeySchemaElement.builder().attributeName(PRIMARY_KEY).keyType(KeyType.HASH).build()
            )
            .attributeDefinitions(
                attributeDefinitions
            )
            .globalSecondaryIndexes(gsiList)
            .billingMode(BillingMode.PAY_PER_REQUEST) //  DynamoDB automatically scales based on traffic.
            .tableName(TABLE_NAME)
            .build();

        String newTable;
            try {
            CreateTableResponse response = ddb.createTable(request);
            DescribeTableRequest tableRequest = DescribeTableRequest.builder()
                .tableName(TABLE_NAME)
                .build();

            // Wait until the Amazon DynamoDB table is created.
            WaiterResponse<DescribeTableResponse> waiterResponse = waiter.waitUntilTableExists(tableRequest);
            waiterResponse.matched().response().ifPresent(System.out::println);
            newTable = response.tableDescription().tableName();
            return newTable;

        } catch (DynamoDbException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } 
        
        return "";
    }
        
    public boolean checkUserTableExists() {
            try {
                ListTablesResponse response = null;
                ListTablesRequest request = ListTablesRequest.builder().build();
                response = ddb.listTables(request);

                List<String> tableNames = response.tableNames();
                if (tableNames.size() > 0) {
                    for (String curName : tableNames) {
                       if (curName.equals(TABLE_NAME)) {
                            return true;
                        }
                    }
                }
            } catch (DynamoDbException e) {
                System.err.println(e.getMessage());
                System.exit(1);
            }
        return false;
    }

    public AccountResponseDTO createAccount(String clientID, AccountType accountType,
        AccountStatus accountStatus, double initialDeposit, Currency currency, int branchID, String agentID) {
        HashMap<String, AttributeValue> itemVals = new HashMap<>();
        UUID uuid = UUID.randomUUID();
        itemVals.put("accountID", AttributeValue.builder().s(uuid.toString()).build());
        itemVals.put("clientID", AttributeValue.builder().s(clientID).build());
        itemVals.put("accountType", AttributeValue.builder().s(accountType.toString()).build());
        itemVals.put("accountStatus", AttributeValue.builder().s(accountStatus.toString()).build());
        itemVals.put("openingDate", AttributeValue.builder().s(LocalDate.now().toString()).build());
        itemVals.put("initialDeposit", AttributeValue.builder().n(String.valueOf(initialDeposit)).build());
        itemVals.put("currency", AttributeValue.builder().s(currency.toString()).build());
        itemVals.put("branchID", AttributeValue.builder().n(String.valueOf(branchID)).build());
        itemVals.put("agentID", AttributeValue.builder().s(agentID).build());

        PutItemRequest req = PutItemRequest.builder()
            .tableName(TABLE_NAME)
            .item(itemVals)
            .build();
        PutItemResponse response = ddb.putItem(req);
        System.out.println(TABLE_NAME + " was successfully updated. The request id is "
                + response.responseMetadata().requestId());

        AccountResponseDTO responseDTO = new AccountResponseDTO();
        responseDTO.setAccountID(uuid.toString());
        responseDTO.setClientID(clientID);
        responseDTO.setAgentID(agentID);
        responseDTO.setAccountType(accountType);
        responseDTO.setAccountStatus(accountStatus);
        responseDTO.setOpeningDate(LocalDate.now());
        responseDTO.setInitialDeposit(initialDeposit);
        responseDTO.setCurrency(currency);
        responseDTO.setBranchID(branchID);

        return responseDTO;
    }

    private GetItemResponse getItemByPrimaryKey(String primaryKeyVal) {
        Map<String, AttributeValue> key = Map.of(
            PRIMARY_KEY, AttributeValue.builder().s(primaryKeyVal).build()
        );

        GetItemRequest getItemReq = GetItemRequest.builder()
            .tableName(TABLE_NAME)
            .key(key)
            .build();

        try {
            return ddb.getItem(getItemReq);
        } catch (DynamoDbException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
        return null;
    }   


    /***
     * Helper method to query the DynamoDB table based on a partition key and its value.
     * @param partitionKeyName
     * @param partitionKeyVal
     * @param partitionAlias
     * @return
     */
    private QueryResponse queryTable(String partitionKeyName, String partitionKeyVal,
            String partitionAlias) {
                
        // Set up an alias for the partition key name in case it's a reserved word.
        HashMap<String, String> attrNameAlias = new HashMap<String, String>();
        attrNameAlias.put(partitionAlias, partitionKeyName);

        // Set up mapping of the partition name with the value.
        HashMap<String, AttributeValue> attrValues = new HashMap<>();
        attrValues.put(":" + partitionKeyName, AttributeValue.builder()
                .s(partitionKeyVal)
                .build());

        QueryRequest queryReq = QueryRequest.builder()
                .tableName(TABLE_NAME)
                .indexName(partitionKeyName + "-index") // Use the appropriate GSI based on the partition key
                .keyConditionExpression(partitionAlias + " = :" + partitionKeyName)
                .expressionAttributeNames(attrNameAlias)
                .expressionAttributeValues(attrValues)
                .build();

        try {
            QueryResponse response = ddb.query(queryReq);
            return response;

        } catch (DynamoDbException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
        return null;
    }

    public List<AccountResponseDTO> getAccountByClientID(String clientID) {
        QueryResponse response = queryTable("clientID", clientID, "#clientID");
        List<AccountResponseDTO> accounts = new ArrayList<>();
        if (response != null && response.count() > 0) {
            for (Map<String, AttributeValue> item : response.items()) {
                accounts.add(mapItem(item));
            }
        }
        return accounts;
    }

    // Returns only accounts matching both clientID and agentID — used by getAccountByClientID
    // so agents only see accounts they created for that client.
    public List<AccountResponseDTO> getAccountByClientIDAndAgentID(String clientID, String agentID) {
        HashMap<String, String> attrNames = new HashMap<>();
        attrNames.put("#clientID", "clientID");
        attrNames.put("#agentID", "agentID");

        HashMap<String, AttributeValue> attrValues = new HashMap<>();
        attrValues.put(":clientID", AttributeValue.builder().s(clientID).build());
        attrValues.put(":agentID",  AttributeValue.builder().s(agentID).build());

        QueryRequest queryReq = QueryRequest.builder()
                .tableName(TABLE_NAME)
                .indexName("clientID-index")
                .keyConditionExpression("#clientID = :clientID")
                .filterExpression("#agentID = :agentID")
                .expressionAttributeNames(attrNames)
                .expressionAttributeValues(attrValues)
                .build();

        List<AccountResponseDTO> accounts = new ArrayList<>();
        try {
            QueryResponse response = ddb.query(queryReq);
            if (response.count() > 0) {
                for (Map<String, AttributeValue> item : response.items()) {
                    accounts.add(mapItem(item));
                }
            }
        } catch (DynamoDbException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
        return accounts;
    }

    // Returns all accounts created by this agent across all clients — uses agentID-index.
    public List<AccountResponseDTO> getAccountsByAgentID(String agentID) {
        QueryResponse response = queryTable("agentID", agentID, "#agentID");
        List<AccountResponseDTO> accounts = new ArrayList<>();
        if (response != null && response.count() > 0) {
            for (Map<String, AttributeValue> item : response.items()) {
                accounts.add(mapItem(item));
            }
        }
        return accounts;
    }

    // Shared item → DTO mapping used by all query methods.
    private AccountResponseDTO mapItem(Map<String, AttributeValue> item) {
        AccountResponseDTO account = new AccountResponseDTO();
        account.setAccountID(item.get("accountID").s());
        account.setClientID(item.get("clientID").s());
        account.setAgentID(item.containsKey("agentID") ? item.get("agentID").s() : null);
        account.setAccountType(AccountHelpers.getAccountType(item.get("accountType").s()));
        account.setAccountStatus(AccountHelpers.getAccountStatus(item.get("accountStatus").s()));
        account.setOpeningDate(LocalDate.parse(new StringBuilder(item.get("openingDate").s())));
        account.setInitialDeposit(Double.parseDouble(item.get("initialDeposit").n()));
        account.setCurrency(AccountHelpers.getCurrency(item.get("currency").s()));
        account.setBranchID(Integer.parseInt(item.get("branchID").n()));
        return account;
    }

    public List<AccountResponseDTO> getAllAccounts() {
        ScanRequest scanReq = ScanRequest.builder()
                .tableName(TABLE_NAME)
                .build();
        List<AccountResponseDTO> accounts = new ArrayList<>();
        ScanResponse response;
        
            response = ddb.scan(scanReq);
            List<Map<String, AttributeValue>> items = response.items();
            if (items.size() >= 0) {
                for (Map<String, AttributeValue> item : items) {
                    AccountResponseDTO account = new AccountResponseDTO();
                    account.setAccountID(item.get("accountID").s());
                    account.setClientID(item.get("clientID").s());
                    account.setAgentID(item.containsKey("agentID") ? item.get("agentID").s() : null);
                    account.setAccountType(AccountHelpers.getAccountType(item.get("accountType").s()));
                    account.setAccountStatus(AccountHelpers.getAccountStatus(item.get("accountStatus").s()));
                    StringBuilder dateStringBuilder = new StringBuilder(item.get("openingDate").s());
                    account.setOpeningDate(LocalDate.parse(dateStringBuilder));
                    account.setInitialDeposit(Double.parseDouble(item.get("initialDeposit").n()));
                    account.setCurrency(AccountHelpers.getCurrency(item.get("currency").s()));
                    account.setBranchID(Integer.parseInt(item.get("branchID").n()));
                    accounts.add(account);
                }
            }   
            
        return accounts;
    }

    public AccountResponseDTO getAccountByAccountID(String accountID) {
        GetItemResponse response = getItemByPrimaryKey(accountID);
        AccountResponseDTO account = new AccountResponseDTO();
        if (response.hasItem()) {
                Map<String, AttributeValue> item = response.item();
                account.setAccountID(accountID);
                account.setClientID(item.get("clientID").s());
                account.setAgentID(item.containsKey("agentID") ? item.get("agentID").s() : null);
                account.setAccountType(AccountHelpers.getAccountType(item.get("accountType").s()));
                account.setAccountStatus(AccountHelpers.getAccountStatus(item.get("accountStatus").s()));
                StringBuilder dateStringBuilder = new StringBuilder(item.get("openingDate").s());
                account.setOpeningDate(LocalDate.parse(dateStringBuilder));
                account.setInitialDeposit(Double.parseDouble(item.get("initialDeposit").n()));
                account.setCurrency(AccountHelpers.getCurrency(item.get("currency").s()));
                account.setBranchID(Integer.parseInt(item.get("branchID").n()));
            }
        return account;
    }

    public AccountResponseDTO deleteAccount(String accountID) {
        // Query to get the account details
        AccountResponseDTO deletedAccount = getAccountByAccountID(accountID);
        DeleteItemRequest deleteReq = DeleteItemRequest.builder()
                .tableName(TABLE_NAME)
                .key(Map.of(PRIMARY_KEY, AttributeValue.builder().s(accountID).build()))
                .build();

        ddb.deleteItem(deleteReq);

        return deletedAccount;
    }

    public int deleteAllByClientID(String clientID) {
        List<AccountResponseDTO> accounts = getAccountByClientID(clientID);
        for (AccountResponseDTO account : accounts) {
            ddb.deleteItem(DeleteItemRequest.builder()
                    .tableName(TABLE_NAME)
                    .key(Map.of(PRIMARY_KEY, AttributeValue.builder().s(account.getAccountID()).build()))
                    .build());
        }
        return accounts.size();
    }

}

