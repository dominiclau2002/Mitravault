package com.scrooge.transaction.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.transaction.dto.TransactionDto.AdminListResponse;
import com.scrooge.transaction.dto.TransactionDto.CreateRequest;
import com.scrooge.transaction.dto.TransactionDto.Response;
import com.scrooge.transaction.dto.TransactionGlobalViewDto;
import com.scrooge.transaction.exception.TransactionNotFoundException;
import com.scrooge.transaction.model.Transaction;
import com.scrooge.transaction.model.Transaction.TransactionType;
import com.scrooge.transaction.outbox.OutboxEntry;
import com.scrooge.transaction.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {

    private final TransactionRepository transactionRepository;
    private final CesiumIonService cesiumIonService;
    private final AgentClientLookupService agentClientLookupService;
    private final ObjectMapper objectMapper;

    private static final int DEFAULT_GLOBAL_LIMIT = 500;
    private static final int MAX_GLOBAL_LIMIT = 1500;
    private static final String DIRECTION_INBOUND = "INBOUND";
    private static final String DIRECTION_OUTBOUND = "OUTBOUND";

    private static final TransactionGlobalViewDto.Bank SINGAPORE_BANK = TransactionGlobalViewDto.Bank.builder()
            .name("Scrooge Global Bank, Singapore")
            .countryCode("SG")
            .latitude(1.3521)
            .longitude(103.8198)
            .build();

    private static final Map<String, Coordinate> COUNTRY_COORDINATES = Map.ofEntries(
            Map.entry("SG", new Coordinate(1.3521, 103.8198)),
            Map.entry("MY", new Coordinate(4.2105, 101.9758)),
            Map.entry("ID", new Coordinate(-0.7893, 113.9213)),
            Map.entry("TH", new Coordinate(15.8700, 100.9925)),
            Map.entry("VN", new Coordinate(14.0583, 108.2772)),
            Map.entry("PH", new Coordinate(12.8797, 121.7740)),
            Map.entry("JP", new Coordinate(36.2048, 138.2529)),
            Map.entry("KR", new Coordinate(35.9078, 127.7669)),
            Map.entry("CN", new Coordinate(35.8617, 104.1954)),
            Map.entry("IN", new Coordinate(20.5937, 78.9629)),
            Map.entry("AU", new Coordinate(-25.2744, 133.7751)),
            Map.entry("NZ", new Coordinate(-40.9006, 174.8860)),
            Map.entry("US", new Coordinate(37.0902, -95.7129)),
            Map.entry("CA", new Coordinate(56.1304, -106.3468)),
            Map.entry("GB", new Coordinate(55.3781, -3.4360)),
            Map.entry("DE", new Coordinate(51.1657, 10.4515)),
            Map.entry("FR", new Coordinate(46.2276, 2.2137)),
            Map.entry("AE", new Coordinate(23.4241, 53.8478)),
            Map.entry("HK", new Coordinate(22.3193, 114.1694))
    );

    public Response createTransaction(CreateRequest request) {
        var transaction = Transaction.builder()
                .transactionId(UUID.randomUUID().toString())
                .clientId(request.getClientId())
                .accountId(request.getAccountId())
                .agentId(request.getAgentId())
                .type(request.getType())
                .amount(request.getAmount())
                .date(request.getDate())
                .status(request.getStatus())
                .timestamp(Instant.now().toEpochMilli())
                .country(StringUtils.hasText(request.getCountry()) ? request.getCountry() : "SG")
                .build();

        transactionRepository.saveWithOutbox(transaction, buildOutboxEntry(transaction));
        log.info("Created transaction id={} for clientId={}", transaction.getTransactionId(), transaction.getClientId());
        return toResponse(transaction);
    }

    private OutboxEntry buildOutboxEntry(Transaction transaction) {
        String logId     = UUID.randomUUID().toString();
        String eventTime = Instant.ofEpochMilli(transaction.getTimestamp())
                .atOffset(ZoneOffset.UTC)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        String agentId   = StringUtils.hasText(transaction.getAgentId())
                ? transaction.getAgentId() : "system";
        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "id",             logId,
                    "eventTimestamp", eventTime,
                    "clientId",       transaction.getClientId(),
                    "crudType",       "CREATE",
                    "agentId",        agentId,
                    "entityType",     "TRANSACTION",
                    "changes",        List.of()
            ));
            return OutboxEntry.builder()
                    .outboxId(logId)
                    .createdAt(String.valueOf(transaction.getTimestamp()))
                    .transactionId(transaction.getTransactionId())
                    .clientId(transaction.getClientId())
                    .agentId(transaction.getAgentId())
                    .payload(payload)
                    .status("PENDING")
                    .attempts(0)
                    .build();
        } catch (JsonProcessingException e) {
            throw new RuntimeException(
                    "Failed to build outbox payload for transaction " + transaction.getTransactionId(), e);
        }
    }

    public Response getTransactionById(String id) {
        return transactionRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new TransactionNotFoundException(id));
    }

    public List<Response> getTransactionsByClientId(String clientId) {
        log.debug("Fetching transactions for clientId={}", clientId);
        return transactionRepository.findByClientId(clientId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<Response> getTransactionsByAgentId(String agentId, String bearerToken) {
        List<String> clientIds = agentClientLookupService.resolveClientIds(agentId, bearerToken);
        log.debug("Fetching transactions for agentId={} across {} client(s)", agentId, clientIds.size());
        if (clientIds.isEmpty()) {
            return List.of();
        }

        return clientIds.stream()
                .flatMap(clientId -> transactionRepository.findByClientId(clientId).stream())
                .sorted(Comparator.comparingLong(this::toSortableTimestamp).reversed())
                .map(this::toResponse)
                .toList();
    }

    public void deleteTransaction(String id) {
        boolean deleted = transactionRepository.deleteById(id);
        if (!deleted) throw new TransactionNotFoundException(id);
        log.info("Deleted transaction id={}", id);
    }

    public int deleteAllByClientId(String clientId) {
        int count = transactionRepository.deleteAllByClientId(clientId);
        log.info("GDPR delete: removed {} transactions for clientId={}", count, clientId);
        return count;
    }

    public int deleteAllByClientId(String clientId, String erasureRequestId) {
        int count = transactionRepository.deleteAllByClientId(clientId);
        log.info("GDPR delete: removed {} transactions for clientId={} requestId={}",
                count, clientId, erasureRequestId);
        return count;
    }

    public TransactionGlobalViewDto.Response getGlobalViewData(
            List<String> clientIds,
            String type,
            LocalDate dateFrom,
            LocalDate dateTo,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            Integer limit
    ) {
        List<String> normalizedClientIds = (clientIds == null ? List.<String>of() : clientIds).stream()
                .filter(StringUtils::hasText)
                .flatMap(id -> Arrays.stream(id.split(",")))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();

        if (normalizedClientIds.isEmpty()) {
            return emptyGlobalResponse();
        }

        String normalizedTypeFilter = normalizeTypeFilter(type);
        int resolvedLimit = resolveGlobalLimit(limit);

        List<Transaction> filtered = normalizedClientIds.stream()
                .flatMap(clientId -> transactionRepository.findByClientId(clientId).stream())
                .filter(transaction -> matchesType(transaction, normalizedTypeFilter))
                .filter(transaction -> matchesDateRange(transaction, dateFrom, dateTo))
                .filter(transaction -> matchesAmountRange(transaction, minAmount, maxAmount))
                .sorted(Comparator.comparingLong(this::toSortableTimestamp).reversed())
                .limit(resolvedLimit)
                .toList();

        return buildGlobalViewResponse(filtered);
    }

    /**
     * Globe aggregates for platform admins — reads newest transactions via {@code GlobalTimeIndex}
     * without resolving client IDs.
     */
    public TransactionGlobalViewDto.Response getAdminGlobalViewData(
            String type,
            LocalDate dateFrom,
            LocalDate dateTo,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            Integer limit
    ) {
        String normalizedTypeFilter = normalizeTypeFilter(type);
        int resolvedLimit = resolveGlobalLimit(limit);
        List<Transaction> collected = new ArrayList<>();
        Map<String, AttributeValue> lek = null;
        int rounds = 0;
        while (collected.size() < resolvedLimit && rounds++ < 80) {
            TransactionRepository.GlobalAdminQueryPage page =
                    transactionRepository.queryGlobalPartitionNewestFirst(500, lek);
            for (Transaction t : page.items()) {
                if (!matchesType(t, normalizedTypeFilter)) {
                    continue;
                }
                if (!matchesDateRange(t, dateFrom, dateTo)) {
                    continue;
                }
                if (!matchesAmountRange(t, minAmount, maxAmount)) {
                    continue;
                }
                collected.add(t);
                if (collected.size() >= resolvedLimit) {
                    break;
                }
            }
            if (collected.size() >= resolvedLimit) {
                break;
            }
            if (page.lastEvaluatedKey() == null || page.lastEvaluatedKey().isEmpty()) {
                break;
            }
            lek = page.lastEvaluatedKey();
        }
        return buildGlobalViewResponse(collected);
    }

    public AdminListResponse listTransactionsForAdmin(int limit, String cursor) {
        int lim = (limit <= 0) ? 50 : Math.min(limit, 100);
        Map<String, AttributeValue> start = decodeAdminCursor(cursor);
        TransactionRepository.GlobalAdminQueryPage page =
                transactionRepository.queryGlobalPartitionNewestFirst(lim, start);
        String next = (page.lastEvaluatedKey() == null || page.lastEvaluatedKey().isEmpty())
                ? null
                : encodeAdminCursor(page.lastEvaluatedKey());
        return AdminListResponse.builder()
                .items(page.items().stream().map(this::toResponse).toList())
                .nextCursor(next)
                .build();
    }

    private Map<String, AttributeValue> decodeAdminCursor(String cursor) {
        if (!StringUtils.hasText(cursor)) {
            return null;
        }
        try {
            byte[] raw = Base64.getUrlDecoder().decode(cursor);
            Map<String, Map<String, String>> simple =
                    objectMapper.readValue(raw, new TypeReference<>() {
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
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid cursor", ex);
        }
    }

    private String encodeAdminCursor(Map<String, AttributeValue> lek) {
        try {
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
                    .encodeToString(objectMapper.writeValueAsBytes(simple));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private TransactionGlobalViewDto.Response buildGlobalViewResponse(List<Transaction> filtered) {
        BigDecimal inboundAmount = BigDecimal.ZERO;
        BigDecimal outboundAmount = BigDecimal.ZERO;
        int inboundCount = 0;
        int outboundCount = 0;

        List<TransactionGlobalViewDto.Flow> flows = new ArrayList<>(filtered.size());
        for (Transaction transaction : filtered) {
            String countryCode = normalizeCountryCode(transaction.getCountry());
            Coordinate destination = resolveCountryCoordinate(countryCode);
            boolean inbound = isInbound(transaction);
            Coordinate from = inbound ? destination : bankCoordinate();
            Coordinate to = inbound ? bankCoordinate() : destination;

            if (inbound) {
                inboundCount++;
                inboundAmount = inboundAmount.add(safeAmount(transaction.getAmount()));
            } else {
                outboundCount++;
                outboundAmount = outboundAmount.add(safeAmount(transaction.getAmount()));
            }

            flows.add(TransactionGlobalViewDto.Flow.builder()
                    .id(transaction.getTransactionId())
                    .transactionId(transaction.getTransactionId())
                    .clientId(transaction.getClientId())
                    .accountId(transaction.getAccountId())
                    .agentId(transaction.getAgentId())
                    .type(transaction.getType() != null ? transaction.getType().name() : "")
                    .amount(transaction.getAmount())
                    .date(transaction.getDate())
                    .status(transaction.getStatus() != null ? transaction.getStatus().name() : "")
                    .countryCode(countryCode)
                    .timestamp(transaction.getTimestamp())
                    .direction(inbound ? DIRECTION_INBOUND : DIRECTION_OUTBOUND)
                    .fromLatitude(from.latitude())
                    .fromLongitude(from.longitude())
                    .toLatitude(to.latitude())
                    .toLongitude(to.longitude())
                    .riskScore(transaction.getRiskScore())
                    .triggeredSignals(transaction.getTriggeredSignals())
                    .build());
        }

        TransactionGlobalViewDto.Summary summary = TransactionGlobalViewDto.Summary.builder()
                .inboundCount(inboundCount)
                .outboundCount(outboundCount)
                .inboundAmount(inboundAmount)
                .outboundAmount(outboundAmount)
                .build();

        return TransactionGlobalViewDto.Response.builder()
                .bank(SINGAPORE_BANK)
                .terrain(cesiumIonService.fetchTerrainEndpoint()
                        .map(terrain -> TransactionGlobalViewDto.Terrain.builder()
                                .assetId(terrain.getAssetId())
                                .type(terrain.getType())
                                .url(terrain.getUrl())
                                .accessToken(terrain.getAccessToken())
                                .build())
                        .orElse(null))
                .summary(summary)
                .items(flows)
                .total(flows.size())
                .build();
    }

    public Response toResponse(Transaction t) {
        return Response.builder()
                .id(t.getTransactionId())
                .clientId(t.getClientId())
                .accountId(t.getAccountId())
                .agentId(t.getAgentId())
                .type(t.getType())
                .amount(t.getAmount())
                .date(t.getDate())
                .status(t.getStatus())
                .country(t.getCountry())
                .createdAt(t.getTimestamp())
                .riskScore(t.getRiskScore())
                .triggeredSignals(t.getTriggeredSignals())
                .aiExplanation(t.getAiExplanation())
                .aiExplanationGeneratedAt(t.getAiExplanationGeneratedAt())
                .build();
    }

    private TransactionGlobalViewDto.Response emptyGlobalResponse() {
        return TransactionGlobalViewDto.Response.builder()
                .bank(SINGAPORE_BANK)
                .terrain(null)
                .summary(TransactionGlobalViewDto.Summary.builder()
                        .inboundCount(0)
                        .outboundCount(0)
                        .inboundAmount(BigDecimal.ZERO)
                        .outboundAmount(BigDecimal.ZERO)
                        .build())
                .items(List.of())
                .total(0)
                .build();
    }

    private int resolveGlobalLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_GLOBAL_LIMIT;
        }
        return Math.min(limit, MAX_GLOBAL_LIMIT);
    }

    private String normalizeTypeFilter(String type) {
        if (!StringUtils.hasText(type)) {
            return "";
        }

        String normalized = type.trim().toUpperCase();
        return switch (normalized) {
            case "ALL" -> "";
            case "D", "C", "DEPOSIT", "CREDIT" -> "D";
            case "W", "T", "WITHDRAWAL", "DEBIT", "TRANSFER" -> "W";
            default -> normalized;
        };
    }

    private boolean matchesType(Transaction transaction, String normalizedTypeFilter) {
        if (!StringUtils.hasText(normalizedTypeFilter)) {
            return true;
        }
        return transaction.getType() != null && transaction.getType().name().equals(normalizedTypeFilter);
    }

    private boolean matchesDateRange(Transaction transaction, LocalDate dateFrom, LocalDate dateTo) {
        if (transaction.getDate() == null) {
            return dateFrom == null && dateTo == null;
        }

        if (dateFrom != null && transaction.getDate().isBefore(dateFrom)) {
            return false;
        }

        if (dateTo != null && transaction.getDate().isAfter(dateTo)) {
            return false;
        }

        return true;
    }

    private boolean matchesAmountRange(Transaction transaction, BigDecimal minAmount, BigDecimal maxAmount) {
        BigDecimal amount = safeAmount(transaction.getAmount());

        if (minAmount != null && amount.compareTo(minAmount) < 0) {
            return false;
        }

        if (maxAmount != null && amount.compareTo(maxAmount) > 0) {
            return false;
        }

        return true;
    }

    private long toSortableTimestamp(Transaction transaction) {
        if (transaction.getTimestamp() != null) {
            return transaction.getTimestamp();
        }

        if (transaction.getDate() != null) {
            return transaction.getDate().toEpochDay();
        }

        return 0L;
    }

    private BigDecimal safeAmount(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private boolean isInbound(Transaction transaction) {
        TransactionType type = transaction.getType();
        if (type == null) {
            return false;
        }
        return type == TransactionType.D;
    }

    private String normalizeCountryCode(String countryCode) {
        if (!StringUtils.hasText(countryCode)) {
            return "SG";
        }

        String normalized = countryCode.trim().toUpperCase();
        return normalized.length() == 2 ? normalized : "SG";
    }

    private Coordinate resolveCountryCoordinate(String countryCode) {
        return COUNTRY_COORDINATES.getOrDefault(countryCode, bankCoordinate());
    }

    private Coordinate bankCoordinate() {
        return new Coordinate(SINGAPORE_BANK.getLatitude(), SINGAPORE_BANK.getLongitude());
    }

    private record Coordinate(double latitude, double longitude) {
    }
}
