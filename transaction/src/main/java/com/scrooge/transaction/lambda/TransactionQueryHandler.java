package com.scrooge.transaction.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.ApplicationLoadBalancerRequestEvent;
import com.amazonaws.services.lambda.runtime.events.ApplicationLoadBalancerResponseEvent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.scrooge.transaction.model.Transaction;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.math.BigDecimal;
import java.util.Base64;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;

/**
 * ALB-facing Lambda handler that exposes the transaction query endpoints to the frontend.
 *
 * <p>Routes:
 * <ul>
 *   <li>{@code GET /api/v1/transactions?clientId=...}      — list transactions for a client</li>
 *   <li>{@code GET /api/v1/transactions/agent}             — list transactions for the authenticated agent's clients</li>
 *   <li>{@code GET /api/v1/transactions/admin?limit=&cursor=} — cursor-paged all transactions (ADMIN / ROOT_ADMIN JWT)</li>
 *   <li>{@code GET /api/v1/transactions/admin/global-view?...} — globe aggregate without client-service (ADMIN / ROOT_ADMIN)</li>
 *   <li>{@code GET /api/v1/transactions/global-view?...}   — aggregated flow data for the globe view</li>
 *   <li>{@code GET /api/v1/transactions/{id}}              — fetch a single transaction</li>
 *   <li>{@code GET /api/v1/fraud/pending}                  — list transactions in PENDING_REVIEW</li>
 * </ul>
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code DYNAMODB_TABLE_TRANSACTIONS} — DynamoDB table name (default: transactions)</li>
 *   <li>{@code CLIENT_SERVICE_URL}          — full URL of the client service list endpoint,
 *       e.g. {@code http://<alb-dns>/api/v1/clients}. Required for the /agent route.</li>
 *   <li>{@code AWS_REGION}                 — AWS region (default: ap-southeast-1)</li>
 *   <li>{@code DYNAMODB_ENDPOINT}          — override for local DynamoDB (optional)</li>
 * </ul>
 */
public class TransactionQueryHandler
        implements RequestHandler<ApplicationLoadBalancerRequestEvent, ApplicationLoadBalancerResponseEvent> {

    private static final String TABLE =
            LambdaClientFactory.env("DYNAMODB_TABLE_TRANSACTIONS", "transactions");
    private static final String CLIENT_SERVICE_URL =
            LambdaClientFactory.env("CLIENT_SERVICE_URL", "");
    private static final String GSI_CLIENT_TIME = "ClientTimeIndex";
    private static final String GSI_GLOBAL_TIME = "GlobalTimeIndex";
    private static final String GLOBAL_PARTITION_ALL = "ALL";

    private static final String SQS_EMAIL_QUEUE_URL =
            LambdaClientFactory.env("SQS_QUEUE_EMAIL_NOTIFICATIONS_URL", "");

    private static final DynamoDbClient DYNAMO = LambdaClientFactory.dynamoDbClient();
    private static final SqsClient      SQS    = LambdaClientFactory.sqsClient();
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private record AuthContext(String token, String subject, boolean admin, boolean agent) {
    }

    @Override
    public ApplicationLoadBalancerResponseEvent handleRequest(
            ApplicationLoadBalancerRequestEvent event, Context context) {

        String path   = normalizePath(event.getPath());
        String method = event.getHttpMethod() != null ? event.getHttpMethod().toUpperCase() : "GET";

        try {
            // POST /api/v1/fraud/{id}/resolve — must be checked before the GET-only guard
            if ("POST".equals(method) && path.startsWith("/api/v1/fraud/") && path.endsWith("/resolve")) {
                String txId = path.substring("/api/v1/fraud/".length(), path.length() - "/resolve".length());
                if (!txId.isBlank()) {
                    AuthContext auth = authenticate(event);
                    if (auth == null) {
                        return response(401, "{\"error\":\"Missing authorization token\"}");
                    }
                    return handleResolve(event, txId, auth);
                }
            }

            if (!"GET".equals(method)) {
                return response(405, "{\"error\":\"Method not allowed\"}");
            }

            // Must evaluate specific sub-paths before the generic /{id} catch-all
            if (path.equals("/api/v1/transactions/agent")) {
                AuthContext auth = authenticate(event);
                if (auth == null) {
                    return response(401, "{\"error\":\"Missing authorization token\"}");
                }
                return handleAgent(auth);
            }

            if (path.equals("/api/v1/transactions/admin/global-view")) {
                AuthContext auth = authenticate(event);
                if (auth == null) {
                    return response(401, "{\"error\":\"Missing authorization token\"}");
                }
                return handleAdminGlobalView(event, auth);
            }

            if (path.equals("/api/v1/transactions/admin")) {
                AuthContext auth = authenticate(event);
                if (auth == null) {
                    return response(401, "{\"error\":\"Missing authorization token\"}");
                }
                return handleAdminList(event, auth);
            }

            if (path.equals("/api/v1/transactions/global-view")) {
                AuthContext auth = authenticate(event);
                if (auth == null) {
                    return response(401, "{\"error\":\"Missing authorization token\"}");
                }
                return handleGlobalView(event, auth);
            }

            if (path.equals("/api/v1/fraud/pending")) {
                AuthContext auth = authenticate(event);
                if (auth == null) {
                    return response(401, "{\"error\":\"Missing authorization token\"}");
                }
                return handlePendingFraudReviews(auth);
            }

            if (path.startsWith("/api/v1/transactions/")) {
                String rest = path.substring("/api/v1/transactions/".length());
                // Reserve words: never treat these as transaction IDs (avoids "admin" → 404 from Dynamo).
                if ("admin".equals(rest)) {
                    AuthContext auth = authenticate(event);
                    if (auth == null) {
                        return response(401, "{\"error\":\"Missing authorization token\"}");
                    }
                    return handleAdminList(event, auth);
                }
                if ("admin/global-view".equals(rest)) {
                    AuthContext auth = authenticate(event);
                    if (auth == null) {
                        return response(401, "{\"error\":\"Missing authorization token\"}");
                    }
                    return handleAdminGlobalView(event, auth);
                }
                if (!rest.isBlank()) {
                    AuthContext auth = authenticate(event);
                    if (auth == null) {
                        return response(401, "{\"error\":\"Missing authorization token\"}");
                    }
                    return handleGetById(rest, auth);
                }
            }

            // Only the base collection endpoint accepts clientId query filter.
            if (!path.equals("/api/v1/transactions")) {
                return response(404, "{\"error\":\"Not found\"}");
            }

            // GET /api/v1/transactions?clientId=...
            String clientId = queryParam(event, "clientId");
            if (clientId == null || clientId.isBlank()) {
                return response(400, "{\"error\":\"clientId is required\"}");
            }
            AuthContext auth = authenticate(event);
            if (auth == null) {
                return response(401, "{\"error\":\"Missing authorization token\"}");
            }
            return handleGetByClientId(clientId, auth);

        } catch (Exception e) {
            return response(500, "{\"error\":\"Internal server error\"}");
        }
    }

    // ── Route handlers ────────────────────────────────────────────────────────

    private ApplicationLoadBalancerResponseEvent handleGetByClientId(String clientId, AuthContext auth) throws Exception {
        if (!isClientAccessible(auth, clientId)) {
            return response(403, "{\"error\":\"Forbidden\"}");
        }
        List<Map<String, Object>> results = queryByClientId(clientId).stream()
                .map(this::toResponse)
                .toList();
        return response(200, MAPPER.writeValueAsString(results));
    }

    private ApplicationLoadBalancerResponseEvent handleGetById(String id, AuthContext auth) throws Exception {
        var result = DYNAMO.query(QueryRequest.builder()
                .tableName(TABLE)
                .keyConditionExpression("transaction_id = :id")
                .expressionAttributeValues(Map.of(":id", AttributeValue.fromS(id)))
                .limit(1)
                .build());
        if (result.items().isEmpty()) {
            return response(404, "{\"error\":\"Transaction not found\"}");
        }
        Transaction tx = fromAttributeMap(result.items().get(0));
        if (!isTransactionAccessible(auth, tx)) {
            return response(403, "{\"error\":\"Forbidden\"}");
        }
        return response(200, MAPPER.writeValueAsString(toResponse(tx)));
    }

    private ApplicationLoadBalancerResponseEvent handlePendingFraudReviews(AuthContext auth) throws Exception {
        List<Transaction> visible = findAllPendingReview();
        if (!auth.admin()) {
            if (!auth.agent()) {
                return response(403, "{\"error\":\"Role not permitted\"}");
            }
            Set<String> allowedClientIds = new HashSet<>(fetchClientIds(auth.token()));
            visible = visible.stream()
                    .filter(t -> t.getClientId() != null && allowedClientIds.contains(t.getClientId()))
                    .toList();
        }
        List<Map<String, Object>> results = visible.stream()
                .sorted((a, b) -> {
                    int ra = a.getRiskScore() != null ? a.getRiskScore() : 0;
                    int rb = b.getRiskScore() != null ? b.getRiskScore() : 0;
                    return Integer.compare(rb, ra);
                })
                .map(this::toPendingResponse)
                .toList();
        return response(200, MAPPER.writeValueAsString(results));
    }

    private ApplicationLoadBalancerResponseEvent handleResolve(
            ApplicationLoadBalancerRequestEvent event, String transactionId, AuthContext auth) throws Exception {

        if (!auth.admin() && !auth.agent()) {
            return response(403, "{\"error\":\"Role not permitted\"}");
        }

        JsonNode reqNode = MAPPER.readTree(event.getBody() != null ? event.getBody() : "{}");
        String action = reqNode.has("action") ? reqNode.get("action").asText("").toUpperCase() : "";

        if (!action.equals("APPROVE") && !action.equals("BLOCK") && !action.equals("EMAIL_NOTIFY")) {
            return response(400, "{\"error\":\"action must be APPROVE, BLOCK, or EMAIL_NOTIFY\"}");
        }

        // Fetch transaction
        var queryResult = DYNAMO.query(QueryRequest.builder()
                .tableName(TABLE)
                .keyConditionExpression("transaction_id = :id")
                .expressionAttributeValues(Map.of(":id", AttributeValue.fromS(transactionId)))
                .limit(1)
                .build());

        if (queryResult.items().isEmpty()) {
            return response(404, "{\"error\":\"Transaction not found\"}");
        }

        Map<String, AttributeValue> item = queryResult.items().get(0);
        Transaction tx = fromAttributeMap(item);
        if (!isTransactionAccessible(auth, tx)) {
            return response(403, "{\"error\":\"Forbidden\"}");
        }

        if (tx.getStatus() != Transaction.TransactionStatus.PENDING_REVIEW) {
            return response(409, "{\"error\":\"Transaction is not in PENDING_REVIEW state (current: "
                    + tx.getStatus() + ")\"}");
        }

        String newStatus = switch (action) {
            case "APPROVE"      -> "APPROVED";
            case "BLOCK"        -> "REJECTED";
            case "EMAIL_NOTIFY" -> "PENDING";
            default             -> "PENDING";
        };

        if ("EMAIL_NOTIFY".equals(action)) {
            String authHeader = header(event, "authorization");
            sendClientEmail(tx.getClientId(), transactionId, tx.getAmount(), authHeader);
        }

        // Update status in DynamoDB (hash key = transaction_id, range key = timestamp)
        String timestamp = item.get("timestamp").s();
        DYNAMO.updateItem(UpdateItemRequest.builder()
                .tableName(TABLE)
                .key(Map.of(
                        "transaction_id", AttributeValue.fromS(transactionId),
                        "timestamp",      AttributeValue.fromS(timestamp)
                ))
                .updateExpression("SET #s = :status")
                .expressionAttributeNames(Map.of("#s", "status"))
                .expressionAttributeValues(Map.of(":status", AttributeValue.fromS(newStatus)))
                .build());

        tx.setStatus(Transaction.TransactionStatus.valueOf(newStatus));
        return response(200, MAPPER.writeValueAsString(toPendingResponse(tx)));
    }

    private void sendClientEmail(String clientId, String transactionId, java.math.BigDecimal amount, String auth) {
        try {
            HttpClient http = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(CLIENT_SERVICE_URL + "/" + clientId))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json");

            if (auth != null && !auth.isBlank()) {
                reqBuilder.header("Authorization", auth);
            }

            HttpResponse<String> resp = http.send(reqBuilder.GET().build(),
                    HttpResponse.BodyHandlers.ofString());

            if (resp.statusCode() != 200) return;

            JsonNode clientNode = MAPPER.readTree(resp.body());
            String email = clientNode.has("email") ? clientNode.get("email").asText("") : "";
            if (email.isBlank()) return;

            String subject = "Suspicious transaction alert — action required";
            String body = String.format(
                    "Dear valued customer,%n%n" +
                    "Our fraud detection system has flagged a transaction of SGD %.2f " +
                    "(ID: %s) on your account as potentially suspicious.%n%n" +
                    "If you did not authorise this transaction, please contact us immediately.%n%n" +
                    "Scrooge Bank Security Team",
                    amount, transactionId);

            Map<String, String> payload = Map.of("to", email, "subject", subject, "body", body);
            SQS.sendMessage(SendMessageRequest.builder()
                    .queueUrl(SQS_EMAIL_QUEUE_URL)
                    .messageBody(MAPPER.writeValueAsString(payload))
                    .build());
        } catch (Exception ignored) {
            // Email is best-effort — do not fail the resolve action if email fails
        }
    }

    private ApplicationLoadBalancerResponseEvent handleAgent(AuthContext auth) throws Exception {
        if (!auth.agent()) {
            return response(403, "{\"error\":\"Role not permitted\"}");
        }

        if (CLIENT_SERVICE_URL.isBlank()) {
            return response(503, "{\"error\":\"Client service URL not configured\"}");
        }

        List<String> clientIds = fetchClientIds(auth.token());
        if (clientIds.isEmpty()) {
            return response(200, "[]");
        }

        List<Map<String, Object>> all = clientIds.stream()
                .flatMap(cid -> queryByClientId(cid).stream())
                .sorted(Comparator.comparingLong(t -> -(t.getTimestamp() != null ? t.getTimestamp() : 0L)))
                .map(this::toResponse)
                .toList();

        return response(200, MAPPER.writeValueAsString(all));
    }

    private ApplicationLoadBalancerResponseEvent handleGlobalView(
            ApplicationLoadBalancerRequestEvent event, AuthContext auth) throws Exception {

        Map<String, String> params = event.getQueryStringParameters() != null
                ? event.getQueryStringParameters() : Map.of();

        List<String> clientIds = parseClientIdsFromAlbQuery(event);

        if (clientIds.isEmpty()) {
            return response(400, "{\"error\":\"clientId is required\"}");
        }
        if (clientIds.size() > 200) {
            return response(400, "{\"error\":\"Too many clientIds (max 200)\"}");
        }
        if (!auth.admin()) {
            if (!auth.agent()) {
                return response(403, "{\"error\":\"Role not permitted\"}");
            }
            Set<String> allowedClientIds = new HashSet<>(fetchClientIds(auth.token()));
            boolean hasForbiddenClient = clientIds.stream().anyMatch(cid -> !allowedClientIds.contains(cid));
            if (hasForbiddenClient) {
                return response(403, "{\"error\":\"Forbidden\"}");
            }
        }

        String typeFilter = normalizeType(params.get("type"));
        LocalDate dateFrom  = params.containsKey("dateFrom")  ? LocalDate.parse(params.get("dateFrom"))       : null;
        LocalDate dateTo    = params.containsKey("dateTo")    ? LocalDate.parse(params.get("dateTo"))         : null;
        BigDecimal minAmt   = params.containsKey("minAmount") ? new BigDecimal(params.get("minAmount"))       : null;
        BigDecimal maxAmt   = params.containsKey("maxAmount") ? new BigDecimal(params.get("maxAmount"))       : null;
        int limit           = params.containsKey("limit")     ? Math.min(Integer.parseInt(params.get("limit")), 1500) : 500;

        List<Transaction> filtered = clientIds.stream()
                .flatMap(cid -> queryByClientId(cid).stream())
                .filter(t -> matchesType(t, typeFilter))
                .filter(t -> matchesDateRange(t, dateFrom, dateTo))
                .filter(t -> matchesAmountRange(t, minAmt, maxAmt))
                .sorted(Comparator.comparingLong(t -> -(t.getTimestamp() != null ? t.getTimestamp() : 0L)))
                .limit(limit)
                .toList();

        return response(200, MAPPER.writeValueAsString(buildGlobalViewPayloadMap(filtered, false)));
    }

    private ApplicationLoadBalancerResponseEvent handleAdminList(
            ApplicationLoadBalancerRequestEvent event,
            AuthContext auth)
            throws Exception {
        if (!auth.admin()) {
            return response(403, "{\"error\":\"Role not permitted\"}");
        }

        Map<String, String> params = event.getQueryStringParameters() != null
                ? event.getQueryStringParameters() : Map.of();

        int limit;
        try {
            limit = Math.min(100, Math.max(1, Integer.parseInt(params.getOrDefault("limit", "50"))));
        } catch (NumberFormatException e) {
            return response(400, "{\"error\":\"Invalid limit\"}");
        }

        Map<String, AttributeValue> start;
        try {
            start = decodeCursor(params.get("cursor"));
        } catch (Exception e) {
            return response(400, "{\"error\":\"Invalid cursor\"}");
        }

        var qb = QueryRequest.builder()
                .tableName(TABLE)
                .indexName(GSI_GLOBAL_TIME)
                .keyConditionExpression("global_partition = :gp")
                .expressionAttributeValues(Map.of(":gp", AttributeValue.fromS(GLOBAL_PARTITION_ALL)))
                .scanIndexForward(false)
                .limit(limit);
        if (start != null && !start.isEmpty()) {
            qb = qb.exclusiveStartKey(start);
        }

        var resp = DYNAMO.query(qb.build());

        List<Map<String, Object>> items = resp.items().stream()
                .map(i -> toResponse(fromAttributeMap(i)))
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        Map<String, AttributeValue> outLek = resp.lastEvaluatedKey();
        if (outLek != null && !outLek.isEmpty()) {
            body.put("nextCursor", encodeCursor(outLek));
        } else {
            body.put("nextCursor", null);
        }
        return response(200, MAPPER.writeValueAsString(body));
    }

    private ApplicationLoadBalancerResponseEvent handleAdminGlobalView(
            ApplicationLoadBalancerRequestEvent event,
            AuthContext auth)
            throws Exception {
        if (!auth.admin()) {
            return response(403, "{\"error\":\"Role not permitted\"}");
        }

        Map<String, String> params = event.getQueryStringParameters() != null
                ? event.getQueryStringParameters() : Map.of();

        String typeFilter = normalizeType(params.get("type"));
        LocalDate dateFrom  = params.containsKey("dateFrom")  ? LocalDate.parse(params.get("dateFrom"))       : null;
        LocalDate dateTo    = params.containsKey("dateTo")    ? LocalDate.parse(params.get("dateTo"))         : null;
        BigDecimal minAmt   = params.containsKey("minAmount") ? new BigDecimal(params.get("minAmount"))       : null;
        BigDecimal maxAmt   = params.containsKey("maxAmount") ? new BigDecimal(params.get("maxAmount"))       : null;
        int limit           = params.containsKey("limit")     ? Math.min(Integer.parseInt(params.get("limit")), 1500) : 500;

        List<Transaction> acc = new ArrayList<>();
        Map<String, AttributeValue> lek = null;
        int safety = 0;
        while (acc.size() < limit && safety++ < 80) {
            int pageSize = Math.min(500, limit - acc.size() + 200);
            var qb = QueryRequest.builder()
                    .tableName(TABLE)
                    .indexName(GSI_GLOBAL_TIME)
                    .keyConditionExpression("global_partition = :gp")
                    .expressionAttributeValues(Map.of(":gp", AttributeValue.fromS(GLOBAL_PARTITION_ALL)))
                    .scanIndexForward(false)
                    .limit(Math.max(1, pageSize));
            if (lek != null && !lek.isEmpty()) {
                qb = qb.exclusiveStartKey(lek);
            }
            var resp = DYNAMO.query(qb.build());
            for (var item : resp.items()) {
                Transaction t = fromAttributeMap(item);
                if (!matchesType(t, typeFilter)) {
                    continue;
                }
                if (!matchesDateRange(t, dateFrom, dateTo)) {
                    continue;
                }
                if (!matchesAmountRange(t, minAmt, maxAmt)) {
                    continue;
                }
                acc.add(t);
                if (acc.size() >= limit) {
                    break;
                }
            }
            lek = resp.lastEvaluatedKey();
            if (lek == null || lek.isEmpty()) {
                break;
            }
        }

        return response(200, MAPPER.writeValueAsString(buildGlobalViewPayloadMap(acc, true)));
    }

    private Map<String, Object> buildGlobalViewPayloadMap(List<Transaction> filtered, boolean includeCandidateIds) {
        BigDecimal inboundAmt  = BigDecimal.ZERO;
        BigDecimal outboundAmt = BigDecimal.ZERO;
        int inCount = 0;
        int outCount = 0;
        List<Map<String, Object>> flows = new ArrayList<>(filtered.size());

        for (Transaction t : filtered) {
            boolean inbound = t.getType() == Transaction.TransactionType.D;
            String cc = normalizeCountry(t.getCountry());
            double[] dest = countryCoord(cc);

            if (inbound) {
                inCount++;
                inboundAmt = inboundAmt.add(t.getAmount() != null ? t.getAmount() : BigDecimal.ZERO);
            } else {
                outCount++;
                outboundAmt = outboundAmt.add(t.getAmount() != null ? t.getAmount() : BigDecimal.ZERO);
            }

            Map<String, Object> flow = new LinkedHashMap<>();
            flow.put("id",            t.getTransactionId());
            flow.put("transactionId", t.getTransactionId());
            flow.put("clientId",      t.getClientId());
            flow.put("accountId",     t.getAccountId());
            flow.put("agentId",       t.getAgentId());
            flow.put("type",          t.getType() != null ? t.getType().name() : "");
            flow.put("amount",        t.getAmount());
            flow.put("date",          t.getDate() != null ? t.getDate().toString() : null);
            flow.put("status",        t.getStatus() != null ? t.getStatus().name() : "");
            flow.put("countryCode",   cc);
            flow.put("timestamp",     t.getTimestamp());
            flow.put("direction",     inbound ? "INBOUND" : "OUTBOUND");
            flow.put("fromLatitude",  inbound ? dest[0] : 1.3521);
            flow.put("fromLongitude", inbound ? dest[1] : 103.8198);
            flow.put("toLatitude",    inbound ? 1.3521  : dest[0]);
            flow.put("toLongitude",   inbound ? 103.8198 : dest[1]);
            flow.put("riskScore",     t.getRiskScore());
            flow.put("triggeredSignals", t.getTriggeredSignals());
            flows.add(flow);
        }

        Map<String, Object> bank = new LinkedHashMap<>();
        bank.put("name", "Scrooge Global Bank, Singapore");
        bank.put("countryCode", "SG");
        bank.put("latitude", 1.3521);
        bank.put("longitude", 103.8198);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("inboundCount",   inCount);
        summary.put("outboundCount",  outCount);
        summary.put("inboundAmount",  inboundAmt);
        summary.put("outboundAmount", outboundAmt);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bank",    bank);
        result.put("terrain", null);
        result.put("summary", summary);
        result.put("items",   flows);
        result.put("total",   flows.size());

        if (includeCandidateIds) {
            List<String> cand = filtered.stream()
                    .map(Transaction::getClientId)
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .sorted()
                    .toList();
            result.put("candidateClientIds", cand);
        }

        return result;
    }

    private String encodeCursor(Map<String, AttributeValue> lek) throws Exception {
        Map<String, Map<String, String>> simple = new LinkedHashMap<>();
        for (var e : lek.entrySet()) {
            AttributeValue v = e.getValue();
            if (v.s() != null) {
                simple.put(e.getKey(), Map.of("S", v.s()));
            } else if (v.n() != null) {
                simple.put(e.getKey(), Map.of("N", v.n()));
            }
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MAPPER.writeValueAsBytes(simple));
    }

    private Map<String, AttributeValue> decodeCursor(String cursor) throws Exception {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        byte[] raw = Base64.getUrlDecoder().decode(cursor);
        Map<String, Map<String, String>> simple =
                MAPPER.readValue(raw, new TypeReference<>() {
                });
        Map<String, AttributeValue> out = new HashMap<>();
        for (var e : simple.entrySet()) {
            Map<String, String> typed = e.getValue();
            if (typed == null) {
                continue;
            }
            if (typed.get("S") != null) {
                out.put(e.getKey(), AttributeValue.fromS(typed.get("S")));
            } else if (typed.get("N") != null) {
                out.put(e.getKey(), AttributeValue.fromN(typed.get("N")));
            }
        }
        return out.isEmpty() ? null : out;
    }

    private boolean hasAdminOrRootRole(Object groups) {
        if (groups instanceof List<?> list) {
            return list.stream().anyMatch(g -> {
                if (g == null) {
                    return false;
                }
                String s = String.valueOf(g).trim().toUpperCase();
                return "ADMIN".equals(s) || "ROOT_ADMIN".equals(s);
            });
        }
        if (groups instanceof String text) {
            return Arrays.stream(text.split(",")).anyMatch(token -> {
                String s = token.trim().toUpperCase();
                return "ADMIN".equals(s) || "ROOT_ADMIN".equals(s);
            });
        }
        return false;
    }

    // ── DynamoDB ──────────────────────────────────────────────────────────────

    private List<Transaction> queryByClientId(String clientId) {
        try {
            var resp = DYNAMO.query(QueryRequest.builder()
                    .tableName(TABLE)
                    .indexName(GSI_CLIENT_TIME)
                    .keyConditionExpression("client_id = :cid")
                    .expressionAttributeValues(Map.of(":cid", AttributeValue.fromS(clientId)))
                    .build());
            return resp.items().stream().map(this::fromAttributeMap).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<Transaction> findAllPendingReview() {
        List<Transaction> results = new ArrayList<>();
        Map<String, AttributeValue> lastEvaluatedKey = null;

        do {
            ScanRequest.Builder request = ScanRequest.builder()
                    .tableName(TABLE)
                    .filterExpression("#s = :status")
                    .expressionAttributeNames(Map.of("#s", "status"))
                    .expressionAttributeValues(Map.of(
                            ":status", AttributeValue.fromS("PENDING_REVIEW")
                    ));

            if (lastEvaluatedKey != null && !lastEvaluatedKey.isEmpty()) {
                request = request.exclusiveStartKey(lastEvaluatedKey);
            }

            var response = DYNAMO.scan(request.build());
            results.addAll(response.items().stream().map(this::fromAttributeMap).toList());
            lastEvaluatedKey = response.lastEvaluatedKey();
        } while (lastEvaluatedKey != null && !lastEvaluatedKey.isEmpty());

        return results;
    }

    private Transaction fromAttributeMap(Map<String, AttributeValue> item) {
        return Transaction.builder()
                .transactionId(item.get("transaction_id").s())
                .clientId(item.get("client_id").s())
                .accountId(item.containsKey("account_id") ? item.get("account_id").s() : null)
                .agentId(item.containsKey("agent_id") ? item.get("agent_id").s() : null)
                .type(Transaction.TransactionType.valueOf(item.get("type").s()))
                .amount(new BigDecimal(item.get("amount").n()))
                .date(LocalDate.parse(item.get("date").s()))
                .status(Transaction.TransactionStatus.valueOf(item.get("status").s()))
                .timestamp(item.containsKey("timestamp") ? Long.parseLong(item.get("timestamp").s()) : null)
                .country(item.containsKey("country") ? item.get("country").s() : null)
                .riskScore(item.containsKey("riskScore") ? Integer.parseInt(item.get("riskScore").n()) : null)
                .triggeredSignals(item.containsKey("triggeredSignals") ? item.get("triggeredSignals").s() : null)
                .aiExplanation(item.containsKey("aiExplanation") ? item.get("aiExplanation").s() : null)
                .aiExplanationGeneratedAt(item.containsKey("aiExplanationGeneratedAt")
                        ? Long.parseLong(item.get("aiExplanationGeneratedAt").n()) : null)
                .build();
    }

    private Map<String, Object> toResponse(Transaction t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id",               t.getTransactionId());
        m.put("clientId",         t.getClientId());
        m.put("accountId",        t.getAccountId());
        m.put("agentId",          t.getAgentId());
        m.put("type",             t.getType()   != null ? t.getType().name()   : null);
        m.put("amount",           t.getAmount());
        m.put("date",             t.getDate()   != null ? t.getDate().toString() : null);
        m.put("status",           t.getStatus() != null ? t.getStatus().name() : null);
        m.put("country",          t.getCountry());
        m.put("createdAt",        t.getTimestamp());
        m.put("riskScore",        t.getRiskScore());
        m.put("triggeredSignals", t.getTriggeredSignals());
        m.put("aiExplanation", t.getAiExplanation());
        m.put("aiExplanationGeneratedAt", t.getAiExplanationGeneratedAt());
        return m;
    }

    private Map<String, Object> toPendingResponse(Transaction t) {
        Map<String, Object> response = new LinkedHashMap<>(toResponse(t));
        response.put("transactionId", t.getTransactionId());
        response.put("countryCode", t.getCountry());

        Integer riskScore = t.getRiskScore();
        if (riskScore != null) {
            response.put("riskLevel", computeRiskLevel(riskScore));
        }
        return response;
    }

    private String computeRiskLevel(int score) {
        if (score <= 33) return "LOW";
        if (score <= 66) return "MEDIUM";
        return "HIGH";
    }

    private AuthContext authenticate(ApplicationLoadBalancerRequestEvent event) {
        String authHeader = header(event, "authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }

        String token = authHeader.substring(7).trim();
        if (token.isBlank()) {
            return null;
        }

        Map<String, Object> claims = decodeJwtPayload(token);
        String subject = claims.get("sub") != null ? String.valueOf(claims.get("sub")) : null;
        if (subject == null || subject.isBlank()) {
            return null;
        }

        boolean admin = hasAdminOrRootRole(claims.get("cognito:groups"));
        boolean agent = hasAgentRole(claims.get("cognito:groups"));
        return new AuthContext(token, subject, admin, agent);
    }

    private boolean isClientAccessible(AuthContext auth, String clientId) {
        if (auth.admin()) {
            return true;
        }
        if (!auth.agent()) {
            return false;
        }
        List<String> ownedClientIds = fetchClientIds(auth.token());
        return ownedClientIds.contains(clientId);
    }

    private boolean isTransactionAccessible(AuthContext auth, Transaction tx) {
        if (auth.admin()) {
            return true;
        }
        if (!auth.agent()) {
            return false;
        }
        String clientId = tx.getClientId();
        if (clientId == null || clientId.isBlank()) {
            return false;
        }
        List<String> ownedClientIds = fetchClientIds(auth.token());
        return ownedClientIds.contains(clientId);
    }

    // ── JWT ───────────────────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private Map<String, Object> decodeJwtPayload(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) return Map.of();
            byte[] decoded = Base64.getUrlDecoder().decode(parts[1]);
            return MAPPER.readValue(decoded, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private boolean hasAgentRole(Object groups) {
        if (groups instanceof List<?> list) {
            return list.stream().anyMatch(g -> "AGENT".equalsIgnoreCase(String.valueOf(g).trim()));
        }
        if (groups instanceof String text) {
            return Arrays.stream(text.split(",")).anyMatch(g -> "AGENT".equalsIgnoreCase(g.trim()));
        }
        return false;
    }

    // ── Client service call ───────────────────────────────────────────────────

    private List<String> fetchClientIds(String bearerToken) {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(CLIENT_SERVICE_URL))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + bearerToken)
                    .GET()
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) return List.of();

            JsonNode payload = MAPPER.readTree(resp.body());
            if (!payload.isArray()) return List.of();

            List<String> ids = new ArrayList<>();
            for (JsonNode item : payload) {
                JsonNode n = item.get("clientId");
                if (n != null && !n.isNull()) {
                    String id = n.asText("").trim();
                    if (!id.isEmpty()) ids.add(id);
                }
            }
            return ids;
        } catch (Exception e) {
            return List.of();
        }
    }

    // ── Filtering ─────────────────────────────────────────────────────────────

    private String normalizeType(String type) {
        if (type == null || type.isBlank()) return "";
        return switch (type.trim().toUpperCase()) {
            case "ALL"                                         -> "";
            case "D", "C", "DEPOSIT", "CREDIT"                -> "D";
            case "W", "T", "WITHDRAWAL", "DEBIT", "TRANSFER"  -> "W";
            default -> type.trim().toUpperCase();
        };
    }

    private boolean matchesType(Transaction t, String type) {
        if (type.isBlank()) return true;
        return t.getType() != null && t.getType().name().equals(type);
    }

    private boolean matchesDateRange(Transaction t, LocalDate from, LocalDate to) {
        if (t.getDate() == null) return from == null && to == null;
        if (from != null && t.getDate().isBefore(from)) return false;
        if (to   != null && t.getDate().isAfter(to))    return false;
        return true;
    }

    private boolean matchesAmountRange(Transaction t, BigDecimal min, BigDecimal max) {
        BigDecimal amt = t.getAmount() != null ? t.getAmount() : BigDecimal.ZERO;
        if (min != null && amt.compareTo(min) < 0) return false;
        if (max != null && amt.compareTo(max) > 0) return false;
        return true;
    }

    // ── Country coordinates (mirrors TransactionService) ──────────────────────

    private static final Map<String, double[]> COORDS = Map.ofEntries(
            Map.entry("SG", new double[]{1.3521,   103.8198}),
            Map.entry("MY", new double[]{4.2105,   101.9758}),
            Map.entry("ID", new double[]{-0.7893,  113.9213}),
            Map.entry("TH", new double[]{15.8700,  100.9925}),
            Map.entry("VN", new double[]{14.0583,  108.2772}),
            Map.entry("PH", new double[]{12.8797,  121.7740}),
            Map.entry("JP", new double[]{36.2048,  138.2529}),
            Map.entry("KR", new double[]{35.9078,  127.7669}),
            Map.entry("CN", new double[]{35.8617,  104.1954}),
            Map.entry("IN", new double[]{20.5937,   78.9629}),
            Map.entry("AU", new double[]{-25.2744, 133.7751}),
            Map.entry("NZ", new double[]{-40.9006, 174.8860}),
            Map.entry("US", new double[]{37.0902,  -95.7129}),
            Map.entry("CA", new double[]{56.1304, -106.3468}),
            Map.entry("GB", new double[]{55.3781,   -3.4360}),
            Map.entry("DE", new double[]{51.1657,   10.4515}),
            Map.entry("FR", new double[]{46.2276,    2.2137}),
            Map.entry("AE", new double[]{23.4241,   53.8478}),
            Map.entry("HK", new double[]{22.3193,  114.1694})
    );

    private String normalizeCountry(String code) {
        if (code == null || code.isBlank()) return "SG";
        String n = code.trim().toUpperCase();
        return n.length() == 2 ? n : "SG";
    }

    private double[] countryCoord(String code) {
        return COORDS.getOrDefault(code, COORDS.get("SG"));
    }

    // ── ALB response / request helpers ────────────────────────────────────────

    private ApplicationLoadBalancerResponseEvent response(int statusCode, String body) {
        var r = new ApplicationLoadBalancerResponseEvent();
        r.setStatusCode(statusCode);
        r.setBody(body);
        r.setIsBase64Encoded(false);
        r.setHeaders(Map.of(
                "Content-Type",                "application/json",
                "Access-Control-Allow-Origin", "*"
        ));
        return r;
    }

    /**
     * Resolves all {@code clientId} values from an ALB Lambda event. Repeated {@code ?clientId=a&clientId=b}
     * often appear only in {@code multiValueQueryStringParameters}; the flat map may keep a single value.
     */
    private List<String> parseClientIdsFromAlbQuery(ApplicationLoadBalancerRequestEvent event) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        Map<String, List<String>> multi = event.getMultiValueQueryStringParameters();
        if (multi != null) {
            List<String> values = multi.get("clientId");
            if (values != null) {
                for (String value : values) {
                    if (value == null || value.isBlank()) {
                        continue;
                    }
                    for (String token : value.split(",")) {
                        String t = token.trim();
                        if (!t.isBlank()) {
                            ids.add(t);
                        }
                    }
                }
            }
        }
        if (ids.isEmpty() && event.getQueryStringParameters() != null) {
            String clientIdParam = event.getQueryStringParameters().get("clientId");
            if (clientIdParam != null && !clientIdParam.isBlank()) {
                for (String token : clientIdParam.split(",")) {
                    String t = token.trim();
                    if (!t.isBlank()) {
                        ids.add(t);
                    }
                }
            }
        }
        return new ArrayList<>(ids);
    }

    private String queryParam(ApplicationLoadBalancerRequestEvent event, String key) {
        if (event.getQueryStringParameters() == null) return null;
        return event.getQueryStringParameters().get(key);
    }

    private String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) return "/";

        String path = rawPath.trim();
        int queryStart = path.indexOf('?');
        if (queryStart >= 0) {
            path = path.substring(0, queryStart);
        }

        if (!path.startsWith("/")) {
            path = "/" + path;
        }

        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }

        return path;
    }

    private String header(ApplicationLoadBalancerRequestEvent event, String key) {
        if (event.getHeaders() == null) return null;
        return event.getHeaders().get(key.toLowerCase()); // ALB lowercases all header names
    }
}
