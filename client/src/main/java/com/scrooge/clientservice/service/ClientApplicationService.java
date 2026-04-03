package com.scrooge.clientservice.service;

import com.scrooge.clientservice.config.GdprProperties;
import com.scrooge.clientservice.entity.LogCrudType;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Application-layer service responsible for client lifecycle operations.
 * RequestActor has been authorised before calling this service
 *
 * Responsibilities:
 * - Validates client payloads (business and format rules)
 * - Enforces ownership and role-based access control
 * - Controls verification state transitions
 * - Persists changes within transactional boundaries
 * - Emits Logs events for all state-changing operations
 *
 * This service is the authoritative orchestration layer between
 * transport (REST), security (RequestActor), persistence (Repository),
 * and logging (SQS-based pipeline).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClientApplicationService {
    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Za-z ]{2,50}$");
    /** Digits only, 10-15 length. Input is normalized (strip +, spaces) before validation. */
    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\d{10,15}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$");
    private static final Pattern DISALLOWED_MARKUP_PATTERN =
            Pattern.compile("(?i)(<\\s*/?\\s*[a-z!][^>]*>|javascript:|on\\w+\\s*=)");
    private static final Pattern ADDRESS_PATTERN = Pattern.compile("^[A-Za-z0-9 .,#'()/-]{5,120}$");
    private static final Pattern CITY_PATTERN = Pattern.compile("^[\\p{L} .'-]{1,80}$");
    private static final Pattern STATE_PATTERN = Pattern.compile("^[\\p{L}0-9 .,'()/-]{1,60}$");
    private static final Pattern COUNTRY_PATTERN = Pattern.compile("^[\\p{L} .'-]{2,56}$");
    private static final Pattern CONTROL_OR_NEWLINE_PATTERN = Pattern.compile("[\\p{Cntrl}]");
    private static final Map<String, String> GENDER_NORMALIZED_TO_CANONICAL = Map.of(
            "male", "Male",
            "female", "Female",
            "non-binary", "Non-binary",
            "nonbinary", "Non-binary",
            "prefer not to say", "prefer not to say");

    private final ClientRepository clientRepository;
    private final OwnershipGuard ownershipGuard;
    private final LogService logService;
    private final ClientReadCache clientReadCache;
    private final ClientListCache clientListCache;
    private final EmailOutboxService emailOutboxService;
    private final GdprService gdprService;
    private final EmailNotificationPublisher emailNotificationPublisher;
    private final GdprProperties gdprProperties;


    @Transactional
    public Long createClient(ClientCommand payload, RequestActor actor) {
        validateClientPayload(payload, false, null, false, null, "createClient", actor);
        String agentId = ownershipGuard.resolveAgentIdForCreate(actor);

        ClientEntity entity = new ClientEntity();
        entity.setAgentId(agentId);
        entity.setVerificationStatus(VerificationStatus.NOT_VERIFIED);
        copyClientFields(payload, entity);
        ClientEntity saved = clientRepository.saveAndFlush(entity);
        clientListCache.upsertClient(agentId, saved);
        logService.log(LogCrudType.CREATE, List.of(),
                actor.subject(), effectiveAdminId(actor), saved.getClientId());
        emailOutboxService.enqueueClientLifecycleEmail(
                saved.getClientId(),
                saved.getEmail(),
                "Welcome to Scrooge Global Bank",
                "Dear " + saved.getFirstName() + ",\n\n"
                        + "Your client profile has been created successfully.\n"
                        + "Current verification status: " + saved.getVerificationStatus().name() + ".\n\n"
                        + "Regards,\nScrooge Global Bank");
        return saved.getClientId();
    }

    @Transactional
    public ClientEntity getClient(Long clientId, RequestActor actor) {
        if (clientId == null) {
            throw new ValidationException("clientId is required");
        }
        ClientEntity client;
        if (actor != null && actor.hasRole(UserRole.ADMIN)) {
            client = clientRepository.findById(clientId)
                    .orElseThrow(() -> new NotFoundException("Client not found"));
        } else {
            String agentId = requireAgent(actor);
            client = clientReadCache.getOwnedClient(agentId, clientId);
        }
        logService.log(LogCrudType.READ, List.of(),
                actor.subject(), effectiveAdminId(actor), clientId);
        return client;
    }

    @Transactional
    public List<ClientEntity> getClients(RequestActor actor) {
        List<ClientEntity> clients;
        if (actor != null && actor.hasRole(UserRole.ADMIN)) {
            clients = clientRepository.findAllByOrderByClientIdAsc();
        } else {
            String agentId = requireAgent(actor);
            clients = clientListCache.getClientsByAgent(agentId);
        }
        for (ClientEntity client : clients) {
            logService.log(LogCrudType.READ, List.of(), actor.subject(), effectiveAdminId(actor), client.getClientId());
        }
        return clients;
    }

    @Transactional
    public Long updateClient(ClientCommand payload, RequestActor actor) {
        if (payload.getClientId() == null) {
            throw new ValidationException("clientId is required");
        }
        Long clientId = payload.getClientId();
        String agentId = requireAgent(actor);
        ClientEntity client = loadOwnedClientFromDb(clientId, agentId);

        try {
            validateClientPayload(payload, true, clientId, true,
                    payload.getCountry() != null ? payload.getCountry() : client.getCountry(),
                    "updateClient",
                    actor);
        } catch (ValidationException e) {
            log.warn(
                    "Validation failed service=client-service operation=updateClient field=payload rule={} clientId={} actorId={} requestId={}",
                    e.getMessage(),
                    clientId,
                    actorId(actor),
                    "n/a");
            throw e;
        }
        ClientEntity beforeSnapshot = cloneForLogs(client);
        copyClientFieldsForUpdate(payload, client);
        ClientEntity saved = clientRepository.save(client);
        clientReadCache.evictOwnedClient(agentId, saved.getClientId());
        clientListCache.upsertClient(agentId, saved);
        List<LogMessage.Change> changes = buildMaskedChanges(beforeSnapshot, saved);
        logService.log(LogCrudType.UPDATE, changes,
                actor.subject(), effectiveAdminId(actor), saved.getClientId());
        if (!changes.isEmpty()) {
            emailOutboxService.enqueueClientLifecycleEmail(
                    saved.getClientId(),
                    saved.getEmail(),
                    "Your Client Profile Was Updated",
                    "Dear " + saved.getFirstName() + ",\n\n"
                            + "Your client profile details were updated in our CRM records.\n"
                            + "If you did not request this update, please contact support.\n\n"
                            + "Regards,\nScrooge Global Bank");
        }
        return saved.getClientId();
    }

    // Handles verification status changes and checks
    // NOT_VERIFIED -> PENDING (after verification email is sent)
    // PENDING -> VERIFIED or PENDING -> REJECTED
    // TODO: this needs the request actor to be passed in, but maybe is automated from the lambda?
        // add lambda auth, add service role, adjust authorisation
    @Transactional
    public ClientEntity updateVerificationStatus(Long clientId, VerificationStatus newStatus, RequestActor actor) {
        if (clientId == null) {
            throw new ValidationException("clientId is required");
        }
        if (newStatus == null) {
            throw new ValidationException("verificationStatus is required");
        }

        String agentId = requireAgent(actor);
        ClientEntity client = loadOwnedClientFromDb(clientId, agentId);

        VerificationStatus current = client.getVerificationStatus();
        boolean notVerifiedToPending = current == VerificationStatus.NOT_VERIFIED
                && newStatus == VerificationStatus.PENDING;
        boolean pendingToFinal = current == VerificationStatus.PENDING
                && (newStatus == VerificationStatus.VERIFIED || newStatus == VerificationStatus.REJECTED);

        if (!notVerifiedToPending && !pendingToFinal) {
            throw new ValidationException("Invalid state transition");
        }

        client.setVerificationStatus(newStatus);
        ClientEntity saved = clientRepository.save(client);
        clientReadCache.evictOwnedClient(agentId, saved.getClientId());
        clientListCache.upsertClient(agentId, saved);
        logService.log(
                LogCrudType.UPDATE,
                List.of(new LogMessage.Change(LogField.VERIFICATION_STATUS, current.name(), newStatus.name())),
                actor.subject(),
                effectiveAdminId(actor),
                saved.getClientId());
        emailOutboxService.enqueueClientLifecycleEmail(
                saved.getClientId(),
                saved.getEmail(),
                "Your Verification Status Has Been Updated",
                "Dear " + saved.getFirstName() + ",\n\n"
                        + "Your verification status is now: " + newStatus.name() + ".\n"
                        + "If you have questions, please contact support.\n\n"
                        + "Regards,\nScrooge Global Bank");
        return saved;
    }

    @Transactional
    public boolean deleteClient(Long clientId, RequestActor actor) {
        if (clientId == null) {
            throw new ValidationException("clientId is required");
        }
        String agentId = requireAgent(actor);
        ClientEntity client = loadOwnedClientFromDb(clientId, agentId);
        clientRepository.delete(client);
        clientReadCache.evictOwnedClient(agentId, clientId);
        clientListCache.removeClient(agentId, clientId);
        logService.log(LogCrudType.DELETE, List.of(),
                actor.subject(), effectiveAdminId(actor), clientId);
        emailOutboxService.enqueueClientLifecycleEmail(
                client.getClientId(),
                client.getEmail(),
                "Your Client Profile Was Removed",
                "Dear " + client.getFirstName() + ",\n\n"
                        + "Your client profile has been removed from our CRM system.\n"
                        + "If this was unexpected, please contact support.\n\n"
                        + "Regards,\nScrooge Global Bank");
        return true;
    }

    // ── GDPR ─────────────────────────────────────────────────────────────────

    /**
     * Article 17 — Right to be Forgotten.
     * Cascade-deletes all data across accounts, transactions, audit logs, then the client row.
     * Restricted to AGENT role (own clients only).
     */
    @Transactional
    public void gdprDeleteClient(Long clientId, RequestActor actor, String jwtToken) {
        if (clientId == null) {
            throw new ValidationException("clientId is required");
        }
    String agentId = requireAgent(actor);
        ClientEntity client = loadOwnedClientFromDb(clientId, agentId);
        try {
            gdprService.deleteAllClientData(clientId, jwtToken);
        } catch (Exception e) {
            log.error("GDPR cascade delete partially failed for clientId={}: {}", clientId, e.getMessage(), e);
            String alertEmail = gdprProperties.getAlertEmail();
            if (alertEmail != null && !alertEmail.isBlank()) {
                String subject = "GDPR Delete Partial Failure — clientId=" + clientId;
                String body = "GDPR cascade delete for clientId=" + clientId + " failed mid-way.\n\n" +
                        "Error: " + e.getMessage() + "\n\n" +
                        "The client record has been deleted from Postgres. " +
                        "Please manually verify and clean up any remaining data " +
                        "(accounts, transactions, audit logs) for this client.";
                for (String recipient : alertEmail.split(",")) {
                    String trimmed = recipient.trim();
                    if (!trimmed.isBlank()) {
                        emailNotificationPublisher.publish(trimmed, subject, body);
                    }
                }
            }
        }
        clientRepository.deleteAssignmentHistoryByClientId(clientId);
        clientRepository.delete(client);
        clientReadCache.evictOwnedClient(agentId, clientId);
        clientListCache.removeClient(agentId, clientId);
        logService.log(LogCrudType.DELETE, List.of(), actor.subject(), effectiveAdminId(actor), clientId);
    }

    /**
     * Article 20 — Right to Data Portability.
     * Returns a ZIP containing profile.json, accounts.json, transactions.csv.
     * Restricted to AGENT role (own clients only).
     */
    @Transactional
    public byte[] exportClient(Long clientId, RequestActor actor, String jwtToken) {
        if (clientId == null) {
            throw new ValidationException("clientId is required");
        }
        String agentId = requireAgent(actor);
        ClientEntity client = loadOwnedClientFromDb(clientId, agentId);
        logService.log(LogCrudType.READ, List.of(), actor.subject(), effectiveAdminId(actor), clientId);
        return gdprService.exportClientData(client, jwtToken);
    }

    private static String effectiveAdminId(RequestActor actor) {
        if (actor == null) {
            return null;
        }
        // If an ADMIN performed the action, adminId is the actor itself.
        // If an AGENT performed the action, we rely on an optional JWT custom claim.
        if (actor.hasRole(UserRole.ADMIN)) {
            return actor.subject();
        }
        return actor.adminId();
    }

    // Reason why return 404 instead of 403 is so that we dont leak existence of clientIds that dont belong to the actor
    private String requireAgent(RequestActor actor) {
        if (actor == null || !actor.hasRole(UserRole.AGENT)) {
            throw new ForbiddenException("Role not permitted");
        }
        return actor.subject();
    }

    private ClientEntity loadOwnedClientFromDb(Long clientId, String agentId) {
        return clientRepository.findByClientIdAndAgentId(clientId, agentId)
                .orElseThrow(() -> new NotFoundException("Client not found"));
    }

    /**
     * Validates client payload. When partial=true, only validates fields that are present.
     *
     * @param payload        the payload to validate
     * @param requireClientId when true, clientId must be non-null (for update)
     * @param existingClientId for duplicate checks (null for create)
     * @param partial        when true, skip validation for absent fields
     * @param countryForValidation country context for postal/phone validation;
     *                             if null and partial, uses payload.country
     */
    private void validateClientPayload(
            ClientCommand payload,
            boolean requireClientId,
            Long existingClientId,
            boolean partial,
            String countryForValidation,
            String operation,
            RequestActor actor) {
        normalizeClientPayload(payload);
        rejectIfMarkupPayload("firstName", payload.getFirstName());
        rejectIfMarkupPayload("lastName", payload.getLastName());
        rejectIfMarkupPayload("address", payload.getAddress());
        rejectIfMarkupPayload("city", payload.getCity());
        rejectIfMarkupPayload("state", payload.getState());
        rejectIfMarkupPayload("country", payload.getCountry());
        rejectIfMarkupPayload("postalCode", payload.getPostalCode());
        String effectiveCountry = countryForValidation != null ? countryForValidation : payload.getCountry();

        if (requireClientId && payload.getClientId() == null) {
            logValidationFailure(operation, actor, existingClientId, "clientId", "required", null, null);
            throw new ValidationException("clientId is required");
        }
        if (!partial || !isBlank(payload.getFirstName())) {
            if (isBlank(payload.getFirstName()) || !NAME_PATTERN.matcher(payload.getFirstName()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "firstName", "name_format_2_50_alpha",
                        LogField.FIRST_NAME, payload.getFirstName());
                throw new ValidationException("firstName must be 2-50 alphabetic characters");
            }
        }
        if (!partial || !isBlank(payload.getLastName())) {
            if (isBlank(payload.getLastName()) || !NAME_PATTERN.matcher(payload.getLastName()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "lastName", "name_format_2_50_alpha",
                        LogField.LAST_NAME, payload.getLastName());
                throw new ValidationException("lastName must be 2-50 alphabetic characters");
            }
        }
        if (!partial || payload.getDateOfBirth() != null) {
            if (payload.getDateOfBirth() == null || !payload.getDateOfBirth().isBefore(LocalDate.now())) {
                logValidationFailure(operation, actor, existingClientId, "dateOfBirth", "must_be_past_date",
                        LogField.DATE_OF_BIRTH, payload.getDateOfBirth());
                throw new ValidationException("dateOfBirth must be a valid past date");
            }
            int age = Period.between(payload.getDateOfBirth(), LocalDate.now()).getYears();
            if (age < 18 || age > 100) {
                logValidationFailure(operation, actor, existingClientId, "dateOfBirth", "age_out_of_range_18_100", null, age);
                throw new ValidationException("Age must be between 18 and 100");
            }
        }
        if (!partial || !isBlank(payload.getGender())) {
            if (isBlank(payload.getGender()) || resolveCanonicalGender(payload.getGender()) == null) {
                logValidationFailure(operation, actor, existingClientId, "gender", "unsupported_value", null, null);
                throw new ValidationException("gender must be one of: Male, Female, Non-binary, prefer not to say");
            }
        }
        if (!partial || !isBlank(payload.getEmail())) {
            if (isBlank(payload.getEmail())
                    || payload.getEmail().length() > 254
                    || !EMAIL_PATTERN.matcher(payload.getEmail()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "email", "invalid_format_or_length",
                        LogField.EMAIL, payload.getEmail());
                throw new ValidationException("email must be a valid format");
            }
            if (isDuplicateEmail(payload.getEmail(), existingClientId)) {
                logValidationFailure(operation, actor, existingClientId, "email", "duplicate",
                        LogField.EMAIL, payload.getEmail());
                throw new ValidationException("email must be unique");
            }
        }
        if (!partial || !isBlank(payload.getPhone())) {
            if (isBlank(payload.getPhone()) || !PHONE_PATTERN.matcher(payload.getPhone()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "phone", "invalid_format",
                        LogField.PHONE, payload.getPhone());
                throw new ValidationException("phone must be 10-15 digits (e.g. +1234567890, +12 34567890)");
            }
            CountryValidationRules.CountryRule countryRule = resolveCountryRuleOrThrow(effectiveCountry, "phone");
            if (!payload.getPhone().startsWith(countryRule.dialingCode())) {
                logValidationFailure(operation, actor, existingClientId, "phone", "country_code_mismatch",
                        LogField.PHONE, payload.getPhone());
                throw new ValidationException(
                        "phone must start with country code " + countryRule.dialingCode() + " for country "
                                + countryRule.iso2());
            }
            int phoneLength = payload.getPhone().length();
            if (phoneLength < countryRule.phoneMinDigits() || phoneLength > countryRule.phoneMaxDigits()) {
                logValidationFailure(operation, actor, existingClientId, "phone", "length_outside_country_range",
                        null, phoneLength);
                throw new ValidationException(
                        "phone length must be between " + countryRule.phoneMinDigits() + " and "
                                + countryRule.phoneMaxDigits() + " digits for country " + countryRule.iso2());
            }
            if (isDuplicatePhone(payload.getPhone(), existingClientId)) {
                logValidationFailure(operation, actor, existingClientId, "phone", "duplicate",
                        LogField.PHONE, payload.getPhone());
                throw new ValidationException("phone must be unique");
            }
        }
        if (!partial || !isBlank(payload.getAddress())) {
            if (isBlank(payload.getAddress()) || !ADDRESS_PATTERN.matcher(payload.getAddress()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "address", "invalid_format_or_length",
                        null, payload.getAddress() != null ? payload.getAddress().length() : 0);
                throw new ValidationException("address must use allowed characters and be 5-120 characters");
            }
            if (CONTROL_OR_NEWLINE_PATTERN.matcher(payload.getAddress()).find()) {
                logValidationFailure(operation, actor, existingClientId, "address", "contains_control_or_newline",
                        null, null);
                throw new ValidationException("address contains unsupported control characters");
            }
        }
        if (!partial || !isBlank(payload.getCity())) {
            if (isBlank(payload.getCity()) || !CITY_PATTERN.matcher(payload.getCity()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "city", "invalid_format_or_length",
                        null, payload.getCity() != null ? payload.getCity().length() : 0);
                throw new ValidationException("city must use letters and common separators, max 80 chars");
            }
        }
        if (!partial || !isBlank(payload.getState())) {
            if (isBlank(payload.getState()) || !STATE_PATTERN.matcher(payload.getState()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "state", "invalid_format_or_length",
                        null, payload.getState() != null ? payload.getState().length() : 0);
                throw new ValidationException("state must use allowed characters, max 60 chars");
            }
        }
        if (!partial || !isBlank(payload.getCountry())) {
            if (isBlank(payload.getCountry()) || !COUNTRY_PATTERN.matcher(payload.getCountry()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "country", "invalid_format_or_length",
                        null, payload.getCountry() != null ? payload.getCountry().length() : 0);
                throw new ValidationException("country must use letters and common separators, 2-56 chars");
            }
        }
        if (!partial || !isBlank(payload.getPostalCode())) {
            CountryValidationRules.CountryRule countryRule = resolveCountryRuleOrThrow(effectiveCountry, "postalCode");
            if (isBlank(payload.getPostalCode())
                    || !countryRule.postalPattern().matcher(payload.getPostalCode().trim()).matches()) {
                logValidationFailure(operation, actor, existingClientId, "postalCode", "country_format_mismatch",
                        LogField.POSTAL_CODE, payload.getPostalCode());
                throw new ValidationException("postalCode must match " + countryRule.iso2()
                        + " format (" + countryRule.postalFormatDescription() + ")");
            }
        }
    }

    private static String actorId(RequestActor actor) {
        if (actor == null || actor.subject() == null || actor.subject().isBlank()) {
            return "unknown";
        }
        return actor.subject();
    }

    private void logValidationFailure(String operation,
                                      RequestActor actor,
                                      Long clientId,
                                      String field,
                                      String rule,
                                      LogField logField,
                                      Object rawValue) {
        String maskedValue = rawValue == null ? null : PiiMasker.mask(logField, rawValue);
        log.warn(
                "Validation failed service=client-service operation={} field={} rule={} clientId={} actorId={} requestId={} maskedValue={}",
                operation,
                field,
                rule,
                clientId,
                actorId(actor),
                "n/a",
                maskedValue);
    }

    /**
     * Copies only non-null/non-blank fields from payload to entity (partial merge).
     */
    private static void copyClientFieldsForUpdate(ClientCommand payload, ClientEntity entity) {
        if (payload.getFirstName() != null && !payload.getFirstName().isBlank()) {
            entity.setFirstName(payload.getFirstName());
        }
        if (payload.getLastName() != null && !payload.getLastName().isBlank()) {
            entity.setLastName(payload.getLastName());
        }
        if (payload.getDateOfBirth() != null) {
            entity.setDateOfBirth(payload.getDateOfBirth());
        }
        if (payload.getGender() != null && !payload.getGender().isBlank()) {
            entity.setGender(payload.getGender());
        }
        if (payload.getEmail() != null && !payload.getEmail().isBlank()) {
            entity.setEmail(payload.getEmail());
        }
        if (payload.getPhone() != null && !payload.getPhone().isBlank()) {
            entity.setPhone(payload.getPhone());
        }
        if (payload.getAddress() != null && !payload.getAddress().isBlank()) {
            entity.setAddress(payload.getAddress());
        }
        if (payload.getCity() != null) {
            entity.setCity(payload.getCity());
        }
        if (payload.getState() != null) {
            entity.setState(payload.getState());
        }
        if (payload.getCountry() != null && !payload.getCountry().isBlank()) {
            entity.setCountry(payload.getCountry());
        }
        if (payload.getPostalCode() != null && !payload.getPostalCode().isBlank()) {
            entity.setPostalCode(payload.getPostalCode());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static void rejectIfMarkupPayload(String fieldName, String value) {
        if (!isBlank(value) && DISALLOWED_MARKUP_PATTERN.matcher(value).find()) {
            throw new ValidationException(fieldName + " contains disallowed markup");
        }
    }

    private static ClientEntity cloneForLogs(ClientEntity source) {
        ClientEntity copy = new ClientEntity();
        copy.setClientId(source.getClientId());
        copy.setAgentId(source.getAgentId());
        copy.setVerificationStatus(source.getVerificationStatus());
        copy.setFirstName(source.getFirstName());
        copy.setLastName(source.getLastName());
        copy.setDateOfBirth(source.getDateOfBirth());
        copy.setGender(source.getGender());
        copy.setEmail(source.getEmail());
        copy.setPhone(source.getPhone());
        copy.setAddress(source.getAddress());
        copy.setCity(source.getCity());
        copy.setState(source.getState());
        copy.setCountry(source.getCountry());
        copy.setPostalCode(source.getPostalCode());
        return copy;
    }

    private static List<LogMessage.Change> buildMaskedChanges(ClientEntity before, ClientEntity after) {
        List<LogMessage.Change> changes = new ArrayList<>();

        addChange(changes, LogField.FIRST_NAME, before.getFirstName(), after.getFirstName());
        addChange(changes, LogField.LAST_NAME, before.getLastName(), after.getLastName());
        addChange(changes, LogField.DATE_OF_BIRTH, before.getDateOfBirth(), after.getDateOfBirth());
        addChange(changes, LogField.GENDER, before.getGender(), after.getGender());
        addChange(changes, LogField.EMAIL, before.getEmail(), after.getEmail());
        addChange(changes, LogField.PHONE, before.getPhone(), after.getPhone());
        addChange(changes, LogField.ADDRESS, before.getAddress(), after.getAddress());
        addChange(changes, LogField.CITY, before.getCity(), after.getCity());
        addChange(changes, LogField.STATE, before.getState(), after.getState());
        addChange(changes, LogField.COUNTRY, before.getCountry(), after.getCountry());
        addChange(changes, LogField.POSTAL_CODE, before.getPostalCode(), after.getPostalCode());

        return changes;
    }

    private static void addChange(List<LogMessage.Change> changes, LogField field, Object before, Object after) {
        if (Objects.equals(before, after)) {
            return;
        }
        changes.add(new LogMessage.Change(
                field,
                PiiMasker.mask(field, before),
                PiiMasker.mask(field, after)));
    }

    /**
     * Normalises payload fields in place (trim, canonical gender, lowercase email).
     * Called at the start of validateClientPayload so validation and persistence
     * both use normalised values.
     */
    private void normalizeClientPayload(ClientCommand payload) {
        if (payload == null) return;
        if (payload.getFirstName() != null) payload.setFirstName(payload.getFirstName().trim());
        if (payload.getLastName() != null) payload.setLastName(payload.getLastName().trim());
        if (payload.getGender() != null) {
            String canonical = resolveCanonicalGender(payload.getGender());
            if (canonical != null) payload.setGender(canonical);
        }
        if (payload.getEmail() != null) payload.setEmail(payload.getEmail().trim().toLowerCase(Locale.ROOT));
        if (payload.getPhone() != null) {
            String digits = payload.getPhone().replaceAll("[^0-9]", "");
            payload.setPhone(digits);
        }
        if (payload.getAddress() != null) payload.setAddress(payload.getAddress().trim());
        if (payload.getCity() != null) payload.setCity(payload.getCity().trim());
        if (payload.getState() != null) payload.setState(payload.getState().trim());
        if (payload.getCountry() != null) payload.setCountry(payload.getCountry().trim());
        if (payload.getPostalCode() != null) payload.setPostalCode(payload.getPostalCode().trim());
    }

    private static String resolveCanonicalGender(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return GENDER_NORMALIZED_TO_CANONICAL.get(normalized);
    }

    private boolean isDuplicateEmail(String email, Long existingClientId) {
        if (existingClientId == null) {
            return clientRepository.existsByEmailIgnoreCase(email);
        }
        return clientRepository.existsByEmailIgnoreCaseAndClientIdNot(email, existingClientId);
    }

    private boolean isDuplicatePhone(String phone, Long existingClientId) {
        if (existingClientId == null) {
            return clientRepository.existsByPhone(phone);
        }
        return clientRepository.existsByPhoneAndClientIdNot(phone, existingClientId);
    }

    private CountryValidationRules.CountryRule resolveCountryRuleOrThrow(String country, String contextField) {
        if (isBlank(country)) {
            throw new ValidationException("country is required when " + contextField + " is provided");
        }
        return CountryValidationRules.find(country)
                .orElseThrow(() -> new ValidationException(
                        "Unsupported country: " + country + ". Supported: "
                                + CountryValidationRules.supportedCountriesSummary()));
    }

    private static void copyClientFields(ClientCommand payload, ClientEntity entity) {
        entity.setFirstName(payload.getFirstName());
        entity.setLastName(payload.getLastName());
        entity.setDateOfBirth(payload.getDateOfBirth());
        entity.setGender(payload.getGender());
        entity.setEmail(payload.getEmail());
        entity.setPhone(payload.getPhone());
        entity.setAddress(payload.getAddress());
        entity.setCity(payload.getCity());
        entity.setState(payload.getState());
        entity.setCountry(payload.getCountry());
        entity.setPostalCode(payload.getPostalCode());
    }
}
