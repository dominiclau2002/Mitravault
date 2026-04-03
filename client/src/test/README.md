# Test Documentation

This document describes tests grouped by folder.

## Integration

### `integration/controller`

### [`ClientControllerContractTest`](java/com/scrooge/clientservice/integration/controller/ClientControllerContractTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/controller/ClientControllerContractTest.java`](java/com/scrooge/clientservice/integration/controller/ClientControllerContractTest.java)
- **Purpose:** REST controller contract/response shape checks.

| Test                                                   | Description                                                                    |
| ------------------------------------------------------ | ------------------------------------------------------------------------------ |
| `createClientReturnsCreatedIdResponse`                 | Create endpoint returns `201 Created` with `IdResponse`.                       |
| `getClientsReturnsMappedOwnedClientResponses`          | List endpoint returns mapped `ClientResponse` array for owned clients.         |
| `getClientsReturnsEmptyListWhenServiceReturnsNoOwnedClients` | List endpoint returns an empty array when service returns no clients.         |
| `getClientReturnsMappedClientResponse`                 | Get endpoint maps `ClientEntity` to `ClientResponse` correctly.                |
| `patchClientReturnsUpdatedIdAndUsesPathClientId`       | Patch endpoint returns updated id and uses path `clientId` in command mapping. |
| `putClientReturnsUpdatedIdAndUsesPathClientId`         | Put endpoint returns updated id and uses path `clientId` in command mapping.   |
| `deleteClientReturnsDeletedTrue`                       | Delete endpoint returns `DeleteResponse` with `deleted=true`.                  |
| `updateVerificationStatusReturnsUpdatedClientResponse` | Verify endpoint returns updated `ClientResponse` payload.                      |
| `createClientWithoutSubjectClaimThrowsUnauthorized`    | Missing JWT `sub` claim is rejected at controller mapping stage.               |
| `createClientWithoutRoleClaimThrowsUnauthorized`       | Missing JWT `cognito:groups` claim is rejected at controller mapping stage.    |
| `createClientWithoutAuthenticationThrowsUnauthorized`  | Missing authentication token is rejected as unauthorized.                      |
| `getClientWithoutSubjectClaimThrowsUnauthorized`       | Missing JWT `sub` claim is rejected for get endpoint mapping.                  |
| `getClientWithoutRoleClaimThrowsUnauthorized`          | Missing JWT `cognito:groups` claim is rejected for get endpoint mapping.       |
| `getClientsWithoutSubjectClaimThrowsUnauthorized`      | Missing JWT `sub` claim is rejected for list endpoint mapping.                 |
| `getClientsWithoutRoleClaimThrowsUnauthorized`         | Missing JWT `cognito:groups` claim is rejected for list endpoint mapping.      |
| `getClientsWithoutAuthenticationThrowsUnauthorized`    | Missing authentication is rejected for list endpoint mapping.                  |
| `patchClientWithoutRoleClaimThrowsUnauthorized`        | Missing JWT `cognito:groups` claim is rejected for patch endpoint mapping.     |
| `putClientWithoutSubjectClaimThrowsUnauthorized`       | Missing JWT `sub` claim is rejected for put endpoint mapping.                  |
| `deleteClientWithoutRoleClaimThrowsUnauthorized`       | Missing JWT `cognito:groups` claim is rejected for delete endpoint mapping.    |
| `verifyClientWithoutSubjectClaimThrowsUnauthorized`    | Missing JWT `sub` claim is rejected for verify endpoint mapping.               |

### `integration/repository`

### [`RepositoryIntegrationTest`](java/com/scrooge/clientservice/integration/repository/RepositoryIntegrationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/repository/RepositoryIntegrationTest.java`](java/com/scrooge/clientservice/integration/repository/RepositoryIntegrationTest.java)
- **Purpose:** Repository integration tests with embedded DB.

| Test                                                                     | Description                                                                                |
| ------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------ |
| `persistsClientWithAgentOwnership`                                       | Client with `agent_id` is persisted successfully.                                          |
| `rejectsClientWithoutAgentId`                                            | Client without `agent_id` is rejected (NOT NULL constraint).                               |
| `findByClientIdAndAgentIdReturnsOwnedClient`                             | Ownership-aware finder returns record for matching `clientId` and `agentId`.               |
| `findByClientIdAndAgentIdEmptyForDifferentOwner`                         | Ownership-aware finder returns empty for non-owner agent id.                               |
| `findByAgentIdOrderByClientIdAscReturnsOnlyOwnedClientsInAscendingOrder` | Owner list query returns only the requested agent's clients in ascending `clientId` order. |
| `existsByEmailIgnoreCaseMatchesRegardlessOfCase`                         | Case-insensitive email existence checks work as expected.                                  |
| `existsByEmailIgnoreCaseAndClientIdNotExcludesSameClientId`              | Duplicate email checks exclude current client id during updates.                           |
| `existsByPhoneAndClientIdNotExcludesSameClientId`                        | Duplicate phone checks exclude current client id during updates.                           |

### [`RepositorySqlInjectionIntegrationTest`](java/com/scrooge/clientservice/integration/repository/RepositorySqlInjectionIntegrationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/repository/RepositorySqlInjectionIntegrationTest.java`](java/com/scrooge/clientservice/integration/repository/RepositorySqlInjectionIntegrationTest.java)
- **Purpose:** SQL injection resilience checks for repository string lookups using parameterized malicious payload variants.

| Test                                                                | Description                                                                                     |
| ------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| `findByAgentIdTreatsSqlInjectionPayloadAsLiteralString`             | Parameterized: agent lookup treats SQLi payloads as literal values and does not broaden reads. |
| `findByAgentIdOrderByClientIdAscTreatsSqlInjectionPayloadAsLiteralString` | Parameterized: ordered agent lookup treats SQLi payloads as literal values.              |
| `existsByEmailIgnoreCaseTreatsSqlInjectionPayloadAsLiteralString`   | Parameterized: email existence lookup does not match SQLi payloads.                            |
| `existsByPhoneTreatsSqlInjectionPayloadAsLiteralString`             | Parameterized: phone existence lookup does not match SQLi payloads.                            |
| `existsByPhoneAndClientIdNotTreatsSqlInjectionPayloadAsLiteralString` | Parameterized: phone+exclude lookup does not match SQLi payloads.                           |
| `baselineLegitimateLookupsStillWork`                                | Positive-control checks confirm normal lookups still match expected seeded records.            |

### `integration/security`

### [`HttpSecurityAndExceptionMappingTest`](java/com/scrooge/clientservice/integration/security/HttpSecurityAndExceptionMappingTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/security/HttpSecurityAndExceptionMappingTest.java`](java/com/scrooge/clientservice/integration/security/HttpSecurityAndExceptionMappingTest.java)
- **Purpose:** HTTP security filter-chain behavior and exception-to-status mapping checks using `MockMvc`.

| Test                                                   | Description                                                             |
| ------------------------------------------------------ | ----------------------------------------------------------------------- |
| `apiEndpointWithoutTokenReturnsUnauthorized`           | Protected API endpoint rejects requests without bearer token (`401`).   |
| `listEndpointWithoutTokenReturnsUnauthorized`          | Owned-clients list endpoint rejects unauthenticated requests (`401`).   |
| `apiEndpointWithInvalidBearerTokenReturnsUnauthorized` | Invalid bearer token is rejected by resource server (`401`).            |
| `endpointWithMissingGroupsClaimReturnsUnauthorized`    | Token missing `cognito:groups` is rejected as unauthorized.             |
| `endpointWithMissingSubjectClaimReturnsUnauthorized`   | Token missing `sub` is rejected as unauthorized.                        |
| `forbiddenFromServiceIsMappedTo403`                    | `ForbiddenException` from service maps to HTTP `403`.                   |
| `notFoundFromServiceIsMappedTo404`                     | `NotFoundException` from service maps to HTTP `404`.                    |
| `gdprDeleteEnqueueReturnsAccepted`                     | GDPR delete endpoint enqueues an erasure job and responds with HTTP `202`. |
| `validTokenCanAccessProtectedEndpoint`                 | Valid token can access protected endpoint (`200`).                      |
| `validTokenCanAccessOwnedListEndpoint`                 | Valid token can access owner-scoped list endpoint (`200`).              |
| `listForbiddenFromServiceIsMappedTo403`                | `ForbiddenException` from service maps to HTTP `403` for list endpoint. |
| `validTokenCreateEndpointRespondsCreated`              | Valid token can call create endpoint (`201`).                           |

### [`CognitoJwtValidatorJwksCacheIntegrationTest`](java/com/scrooge/clientservice/integration/security/CognitoJwtValidatorJwksCacheIntegrationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/security/CognitoJwtValidatorJwksCacheIntegrationTest.java`](java/com/scrooge/clientservice/integration/security/CognitoJwtValidatorJwksCacheIntegrationTest.java)
- **Purpose:** Validates real JWKS endpoint fetch behavior with cache TTL using a local in-process HTTP JWKS server.

| Test                                                | Description                                                                          |
| --------------------------------------------------- | ------------------------------------------------------------------------------------ |
| `jwksIsFetchedOnceWithinTtlAndRefetchedAfterExpiry` | Two validations within TTL fetch JWKS once; after TTL expiry, JWKS is fetched again. |

### [`InboxMetricsEndpointSecurityTest`](java/com/scrooge/clientservice/integration/security/InboxMetricsEndpointSecurityTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/security/InboxMetricsEndpointSecurityTest.java`](java/com/scrooge/clientservice/integration/security/InboxMetricsEndpointSecurityTest.java)
- **Purpose:** Verifies security exposure and response shape for inbox monitoring metrics endpoint.

| Test                                             | Description                                                                           |
| ------------------------------------------------ | ------------------------------------------------------------------------------------- |
| `monitoringEndpointWithoutTokenIsUnauthorized`   | Inbox metrics endpoint rejects unauthenticated requests with `401`.                   |
| `monitoringEndpointWithValidTokenReturnsMetrics` | Inbox metrics endpoint accepts valid bearer token and returns reassignment, GDPR, and total dead-letter metric fields with explicit reassignment-prefixed names. |

### `integration/service`

### [`ReassignmentInboxPollerLocalStackIntegrationTest`](java/com/scrooge/clientservice/integration/service/ReassignmentInboxPollerLocalStackIntegrationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/service/ReassignmentInboxPollerLocalStackIntegrationTest.java`](java/com/scrooge/clientservice/integration/service/ReassignmentInboxPollerLocalStackIntegrationTest.java)
- **Purpose:** Verifies reassignment inbox polling limit behavior against a real SQS-compatible endpoint (LocalStack).

| Test                                               | Description                                                                                                                         |
| -------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| `singlePollTickIngestsAtMostConfiguredMaxMessages` | Enqueues more than five messages, runs one poll tick with `maxMessages=5`, and asserts no more than five are ingested in that tick. |

### [`EmailNotificationPublisherLocalStackIntegrationTest`](java/com/scrooge/clientservice/integration/service/EmailNotificationPublisherLocalStackIntegrationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/service/EmailNotificationPublisherLocalStackIntegrationTest.java`](java/com/scrooge/clientservice/integration/service/EmailNotificationPublisherLocalStackIntegrationTest.java)
- **Purpose:** Verifies LocalStack-backed email SQS publish behavior for notification payloads.

| Test                                 | Description                                                                 |
| ------------------------------------ | --------------------------------------------------------------------------- |
| `publishSendsJsonMessageToSqsQueue`  | Publishes one SQS message with expected `to/subject/body` JSON fields.     |
| `publishIsNoOpWhenQueueUrlIsBlank`   | Blank queue URL short-circuits publish without throwing.                   |

### [`ClientReadCacheRedisIntegrationTest`](java/com/scrooge/clientservice/integration/service/ClientReadCacheRedisIntegrationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/integration/service/ClientReadCacheRedisIntegrationTest.java`](java/com/scrooge/clientservice/integration/service/ClientReadCacheRedisIntegrationTest.java)
- **Purpose:** Verifies Redis-backed cache round-trip typing and graceful fallback behavior when cached payloads are malformed/unreadable.

| Test                                                         | Description                                                                                                                            |
| ------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------- |
| `cacheRoundTripUsesRedisAndPreservesClientEntityType`        | Confirms `@Cacheable` owned-client reads are served from Redis and deserialize back to `ClientEntity` type.                            |
| `corruptRedisEntryFallsBackToRepositoryViaCacheErrorHandler` | Seeds malformed cache data and verifies cache read errors are handled without breaking request flow (repository fallback still works). |
| `evictRemovesCachedEntryAndForcesRepositoryReload`           | Verifies `@CacheEvict` removes Redis entry so next read reloads from repository instead of stale cache.                                |

## Unit

### `unit/security`

### [`CognitoJwtValidatorTest`](java/com/scrooge/clientservice/unit/security/CognitoJwtValidatorTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/security/CognitoJwtValidatorTest.java`](java/com/scrooge/clientservice/unit/security/CognitoJwtValidatorTest.java)
- **Purpose:** JWT validation and `RequestActor` construction.

| Test                                                        | Description                                                             |
| ----------------------------------------------------------- | ----------------------------------------------------------------------- |
| `buildsActorFromValidJwtClaims`                             | Valid JWT with required identity and role claims builds `RequestActor`. |
| `acceptsGroupsAsCommaSeparatedString`                       | Parses comma-separated `cognito:groups` into roles correctly.           |
| `rejectsWhenMissingGroupsClaim`                             | Rejects JWT missing `cognito:groups` claim.                             |
| `rejectsUnknownRoleInGroups`                                | Rejects JWT when role value is unsupported (for example `SUPERUSER`).   |
| `rejectsWhenDecoderReturnsNull`                             | Rejects when decoder returns `null` token result.                       |
| `rejectsWhenDecoderThrows`                                  | Rejects when decoder throws runtime exception.                          |
| `rejectsWhenDecoderThrowsExpiredTokenValidationException`   | Rejects tokens when decoder signals expiry validation failure.          |
| `rejectsWhenDecoderThrowsIssuerMismatchValidationException` | Rejects tokens when decoder signals issuer mismatch validation failure. |
| `rejectsWhenSubjectMissing`                                 | Rejects JWT with missing `sub` claim.                                   |
| `rejectsWhenSubjectBlank`                                   | Rejects JWT with blank `sub` claim.                                     |

### [`RequestActorResolverTest`](java/com/scrooge/clientservice/unit/security/RequestActorResolverTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/security/RequestActorResolverTest.java`](java/com/scrooge/clientservice/unit/security/RequestActorResolverTest.java)
- **Purpose:** JWT claim-to-`RequestActor` mapping edge-case coverage.

| Test                                                              | Description                                                            |
| ----------------------------------------------------------------- | ---------------------------------------------------------------------- |
| `fromJwtRejectsNullJwt`                                           | Rejects null JWT input.                                                |
| `fromJwtRejectsMissingSubject`                                    | Rejects JWT missing `sub` claim.                                       |
| `fromJwtRejectsBlankSubject`                                      | Rejects JWT with blank `sub` claim.                                    |
| `fromJwtRejectsMissingGroupsClaim`                                | Rejects JWT missing `cognito:groups` claim.                            |
| `fromJwtRejectsUnsupportedGroupsType`                             | Rejects JWT when `cognito:groups` has unsupported type.                |
| `fromJwtAcceptsCommaSeparatedGroupsWithWhitespaceAndBlankEntries` | Parses comma-separated groups with whitespace/blank entries correctly. |
| `fromJwtAcceptsCollectionGroups`                                  | Parses collection-based groups claim correctly.                        |

### [`JwksTtlCacheTest`](java/com/scrooge/clientservice/unit/security/JwksTtlCacheTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/security/JwksTtlCacheTest.java`](java/com/scrooge/clientservice/unit/security/JwksTtlCacheTest.java)
- **Purpose:** Verifies JWKS TTL cache behavior used by `NimbusJwtDecoder`.

| Test                                    | Description                                                             |
| --------------------------------------- | ----------------------------------------------------------------------- |
| `getWithLoaderUsesCachedValueWithinTtl` | Loader executes once and cached JWKS value is reused before TTL expiry. |
| `getWithLoaderReloadsAfterTtlExpiry`    | Expired entry is reloaded on next request.                              |
| `zeroTtlBehavesAsNoCache`               | Zero TTL disables storage and forces loader execution every read.       |

### `unit/service`

### [`ClientApplicationServiceCoreWorkflowTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceCoreWorkflowTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceCoreWorkflowTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceCoreWorkflowTest.java)
- **Purpose:** Core create/update/read workflow behavior, ownership enforcement, role checks, and write-facade (`ClientWriteService`) cache invalidation behavior on write paths.

| Test                                                            | Description                                                                                                                              |
| --------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `createClientSetsAgentFromJwtSubjectForAgentRole`               | AGENT can create a client; `agent_id` is set from JWT subject, initial verification state is `NOT_VERIFIED`, and write-facade save handles cache invalidation. |
| `createClientRejectsDuplicateEmail`                             | Rejects create when email already exists.                                                                                                |
| `createClientRejectsNonAgentRole`                               | Rejects create for non-AGENT roles.                                                                                                      |
| `updateClientWithoutClientIdFailsValidation`                    | Update without `clientId` throws `ValidationException`.                                                                                  |
| `updateClientWithPartialFieldsSucceeds`                         | Partial update (for example only `firstName`) merges with existing fields.                                                               |
| `updateVerificationStatusDisallowsRegression`                   | Invalid transitions outside `NOT_VERIFIED -> PENDING -> VERIFIED/REJECTED` are rejected (for example `VERIFIED` -> `PENDING`).           |
| `getClientAsWrongOwnerReturnsNotFound`                          | Wrong-owner AGENT lookup returns not found (ownership-scoped fetch).                                                                     |
| `getClientUsesReadCache`                                        | Read path resolves ownership through cache-backed lookup.                                                                                |
| `getClientsReturnsOwnedClientsInRepositoryOrderAndLogsEachRead` | List read resolves through agent-list cache and emits one read log per returned client.                                                   |
| `getClientsWithNoOwnedClientsReturnsEmptyWithoutLogging`        | Empty owner list returns an empty array and does not emit read logs.                                                                     |
| `getClientWithNonAgentRoleIsForbidden`                          | ADMIN role can read any client by id through non-owner-scoped lookup.                                                                    |
| `getClientsWithNonAgentRoleIsForbidden`                         | ADMIN role can list all clients using global ascending-id query.                                                                          |
| `getClientsWithNullActorIsForbidden`                            | Null actor context is rejected for owner-scoped list reads.                                                                              |
| `updateVerificationStatusEvictsCacheOnSuccess`                  | Verification status update writes through `ClientWriteService` so cache invalidation is coupled to persistence, then enqueues status email. |
| `deleteClientEvictsCache`                                       | Delete operation writes through `ClientWriteService` so cache invalidation is coupled to persistence, then enqueues client notification email. |
| `gdprDeleteClientEnqueuesErasureJob`                            | GDPR delete request verifies ownership and enqueues an async erasure job via orchestrator.                                                |
| `deleteClientSkipsEmailWhenClientEmailMissing`                  | Delete operation succeeds and calls email enqueue path with null recipient (enqueue service no-ops safely).                              |
| `updateClientLogsInteractionEvenWhenNoFieldsChange`             | Update interaction is logged even when payload causes no state change; no email outbox row is enqueued when there are no changed fields. |
| `updateClientMasksPiiInLoggedChanges`                           | Update logs include changed fields with field-aware masking for PII values.                                                              |

### [`GdprErasureOrchestratorTest`](java/com/scrooge/clientservice/unit/service/GdprErasureOrchestratorTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/GdprErasureOrchestratorTest.java`](java/com/scrooge/clientservice/unit/service/GdprErasureOrchestratorTest.java)
- **Purpose:** Validates GDPR erasure enqueue idempotency, retry/dead-letter transitions, and cache eviction on successful client-row deletion.

| Test                                                   | Description                                                                                   |
| ------------------------------------------------------ | --------------------------------------------------------------------------------------------- |
| `enqueueReturnsExistingActiveJob`                      | Reuses the latest active erasure job for the same client/agent instead of creating duplicates. |
| `processDueJobsMarksDeadLetterAfterRetryExhaustion`   | Marks a due erasure job as `DEAD_LETTER` when a retryable step fails at max retry threshold. |
| `processDueJobsEvictsCachesWhenClientRowStepRuns`     | Verifies async GDPR completion evicts owned-client and agent-list cache entries after local client-row deletion. |

### [`ClientApplicationServiceNameDobValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNameDobValidationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNameDobValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNameDobValidationTest.java)
- **Purpose:** Name and date-of-birth boundary validation tests.

| Test                                                          | Description                                                             |
| ------------------------------------------------------------- | ----------------------------------------------------------------------- |
| `createClientAcceptsNameBoundaries`                           | Accepts boundary name lengths (`2` and `50`).                           |
| `createClientRejectsFirstNameTooShort`                        | Rejects firstName shorter than 2 characters.                            |
| `createClientRejectsLastNameTooLong`                          | Rejects lastName longer than 50 characters.                             |
| `createClientRejectsFirstNameContainingNonAlphabetCharacters` | Parameterized: rejects firstName containing digits/punctuation/symbols. |
| `createClientRejectsLastNameContainingNonAlphabetCharacters`  | Parameterized: rejects lastName containing digits/punctuation/symbols.  |
| `createClientAcceptsAgeBoundaries18And100`                    | Accepts age boundaries of 18 and 100 years.                             |
| `createClientRejectsAgeBelow18`                               | Rejects age below 18 years.                                             |
| `createClientRejectsAgeAbove100`                              | Rejects age above 100 years.                                            |

### [`ClientApplicationServiceNormalizationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNormalizationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNormalizationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNormalizationTest.java)
- **Purpose:** Input normalization and normalized uniqueness behavior.

| Test                                                  | Description                                                                                                    |
| ----------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| `createClientNormalizesFieldsBeforePersist`           | Input normalization is applied before persistence (email/phone/gender/trimmed fields).                         |
| `createClientRejectsDuplicatePhoneAfterNormalization` | Rejects duplicate phone after normalization.                                                                   |
| `createClientNormalizesPhoneBeforeDuplicateCheck`     | Parameterized: multiple phone input formats are normalized before duplicate checks.                            |
| `updateClientNormalizesProvidedFieldsBeforePersist`   | Update path normalizes provided fields (email/phone/gender/address/city/state/country/postalCode) before save. |

### [`ClientApplicationServicePhoneValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePhoneValidationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServicePhoneValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePhoneValidationTest.java)
- **Purpose:** Phone validation boundaries (global and country-specific).

| Test                                                                | Description                                                            |
| ------------------------------------------------------------------- | ---------------------------------------------------------------------- |
| `createClientAcceptsPhoneBoundaryAtMinTenDigits`                    | Accepts global minimum valid phone length (10 digits).                 |
| `createClientAcceptsPhoneBoundaryAtMaxForGb`                        | Accepts country-specific maximum boundary case for GB (12 digits).     |
| `createClientAcceptsCountrySpecificPhoneLengthBoundaries`           | Parameterized: accepts per-country min/max phone length boundaries.    |
| `createClientRejectsPhoneLengthBelowCountryMinimum`                 | Parameterized: rejects per-country below-min phone length.             |
| `createClientRejectsPhoneLengthAboveCountryMaximum`                 | Parameterized: rejects per-country above-max phone length.             |
| `createClientRejectsPhoneBelowMinimumLength`                        | Rejects phone shorter than global minimum.                             |
| `createClientRejectsPhoneAboveMaximumLength`                        | Rejects phone longer than global maximum.                              |
| `createClientRejectsPhoneWhenCountryCodeDoesNotMatchProfileCountry` | Rejects phone number when country code does not match profile country. |
| `createClientRejectsPhoneWhenCountryMissing`                        | Rejects phone validation when `country` is missing.                    |

### [`ClientApplicationServicePostalValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePostalValidationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServicePostalValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePostalValidationTest.java)
- **Purpose:** Postal validation rules and country dependency checks.

| Test                                                               | Description                                                 |
| ------------------------------------------------------------------ | ----------------------------------------------------------- |
| `createClientRejectsSingaporePostalCodeNotSixDigits`               | Rejects SG postal code that is not exactly 6 digits.        |
| `createClientAcceptsUsZipPlus4Format`                              | Accepts US ZIP+4 postal format (`12345-6789`).              |
| `createClientRejectsUsInvalidPostalFormat`                         | Rejects invalid US postal format.                           |
| `createClientRejectsPostalCodeWhenCountryMissing`                  | Rejects postal validation when `country` is missing.        |
| `createClientRejectsUnsupportedCountryForPhoneAndPostalValidation` | Rejects unsupported countries for phone/postal rule checks. |

### [`ClientApplicationServiceAddressCityValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceAddressCityValidationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceAddressCityValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceAddressCityValidationTest.java)
- **Purpose:** Validates strict allowlist rules for address and city fields, including unicode-city support and control/newline rejection for address.

| Test                                                 | Description                                                                 |
| ---------------------------------------------------- | --------------------------------------------------------------------------- |
| `createClientAcceptsAddressWithAllowedCharacters`    | Accepts address using configured practical allowed characters.              |
| `createClientRejectsAddressWithDisallowedCharacters` | Rejects address containing symbols outside the allowed character set.       |
| `createClientRejectsAddressWithNewline`              | Rejects address values containing control/newline characters.               |
| `createClientAcceptsUnicodeCityName`                 | Accepts city values with unicode letters (for international names).         |
| `createClientRejectsCityWithDigits`                  | Rejects city values containing digits.                                      |
| `createClientRejectsCityWithUnsupportedSymbols`      | Rejects city values containing unsupported symbols.                         |

### [`ClientApplicationServiceLengthBoundsValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceLengthBoundsValidationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceLengthBoundsValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceLengthBoundsValidationTest.java)
- **Purpose:** Enforces explicit length bounds for email/state/country while allowing non-ISO country names.

| Test                                           | Description                                                                |
| ---------------------------------------------- | -------------------------------------------------------------------------- |
| `createClientRejectsEmailLongerThan254Characters` | Rejects email values longer than 254 characters.                        |
| `createClientRejectsStateLongerThan60Characters`  | Rejects state values longer than 60 characters.                         |
| `createClientRejectsCountryLongerThan56Characters` | Rejects country values longer than 56 characters.                       |
| `createClientAcceptsNonIsoCountryNameWithinBounds` | Accepts human-readable country name (for example `United States`) within bounds. |

### [`ClientApplicationServiceXssValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceXssValidationTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceXssValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceXssValidationTest.java)
- **Purpose:** Rejects markup/script payloads in plain-text profile fields for create/update paths.

| Test                                           | Description                                                                 |
| ---------------------------------------------- | --------------------------------------------------------------------------- |
| `createClientRejectsMarkupPayload`             | Parameterized: create rejects HTML/script/event-handler payloads in text fields. |
| `updateClientRejectsMarkupPayload`             | Parameterized: update rejects HTML/script/event-handler payloads in text fields. |
| `createClientAcceptsPlainTextThatContainsNoMarkup` | Valid plain-text values without markup are accepted.                      |

### [`ClientApplicationServiceTestSupport`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceTestSupport.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceTestSupport.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceTestSupport.java)
- **Purpose:** Shared test setup/fixtures for `ClientApplicationService` unit test classes.

### [`PiiMaskerTest`](java/com/scrooge/clientservice/unit/service/PiiMaskerTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/PiiMaskerTest.java`](java/com/scrooge/clientservice/unit/service/PiiMaskerTest.java)
- **Purpose:** Verifies field-based masking policy for log payload values.

| Test                                                                  | Description                                                                                     |
| --------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| `masksNameKeepingFirstCharacter`                                      | Name fields keep first character and mask remaining characters.                                 |
| `masksEmailWithFirstCharacterPerSectionAndFixedStarsAndPreservesCase` | Email masking keeps first character of local/domain labels and preserves case in masked output. |
| `stringFieldOverloadRemainsCompatible`                                | String-based field masking entrypoint remains compatible with enum-backed masking.              |
| `masksPhoneKeepingLastFourDigits`                                     | Phone masking keeps last four digits and masks remaining digits.                                |
| `fullyRedactsAddress`                                                 | Address fields are fully redacted.                                                              |
| `masksDateOfBirthKeepingYearOnly`                                     | Date of birth keeps year and redacts month/day.                                                 |
| `leavesAllowedNonPiiFieldsRaw`                                        | Allowed non-PII fields remain unmasked.                                                         |
| `masksPostalCodeKeepingFirstTwoCharacters`                            | Postal code keeps first two characters and masks the rest.                                      |

### [`ClientReadCacheCachingTest`](java/com/scrooge/clientservice/unit/service/ClientReadCacheCachingTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientReadCacheCachingTest.java`](java/com/scrooge/clientservice/unit/service/ClientReadCacheCachingTest.java)
- **Purpose:** Validates cache hit behavior, cache eviction, and owner-scoped cache key isolation.

| Test                                         | Description                                                                             |
| -------------------------------------------- | --------------------------------------------------------------------------------------- |
| `repeatedReadUsesCacheAndHitsRepositoryOnce` | Repeated owned-client reads hit repository once and serve subsequent reads from cache.  |
| `evictForcesReloadFromRepository`            | Explicit cache eviction causes next read to reload from repository.                     |
| `ownerIsPartOfCacheKey`                      | Cache key includes owner context so one agent cannot reuse another agent's cache entry. |

### [`ClientListCacheCachingTest`](java/com/scrooge/clientservice/unit/service/ClientListCacheCachingTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientListCacheCachingTest.java`](java/com/scrooge/clientservice/unit/service/ClientListCacheCachingTest.java)
- **Purpose:** Validates cached agent-list reads and eviction behavior on write paths.

| Test                                        | Description                                                                                           |
| ------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `repeatedReadUsesCacheAndHitsRepositoryOnce`| Repeated agent-list reads hit repository once and serve subsequent reads from cache.                 |
| `evictForcesReloadFromRepository`           | Explicit list-cache eviction removes the key so next read reloads from repository.                    |
| `evictNoopWhenAgentCacheNotLoaded`          | Eviction is a safe no-op when the agent list key is not cached yet.                                   |

### [`ClientWriteServiceTest`](java/com/scrooge/clientservice/unit/service/ClientWriteServiceTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientWriteServiceTest.java`](java/com/scrooge/clientservice/unit/service/ClientWriteServiceTest.java)
- **Purpose:** Verifies write-facade behavior that couples client DB mutations with cache invalidation.

| Test                                                   | Description                                                                 |
| ------------------------------------------------------ | --------------------------------------------------------------------------- |
| `saveAndFlushEvictsOwnedAndListCaches`                | Save-and-flush invalidates owned-client and agent-list cache keys.          |
| `deleteWithAssignmentHistoryDeletesAndEvicts`         | GDPR local delete path removes assignment history/client row and evicts cache. |
| `saveReassignmentsEvictsFromAndTargetListsAndFromOwnedReads` | Reassignment batch save evicts old-owner read cache and old/new agent lists. |
| `saveSkipsOwnedEvictionWhenClientIdMissing`           | Missing `clientId` skips owned-cache eviction but still invalidates list cache. |

### [`LogOutboxPublisherTest`](java/com/scrooge/clientservice/unit/service/LogOutboxPublisherTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/LogOutboxPublisherTest.java`](java/com/scrooge/clientservice/unit/service/LogOutboxPublisherTest.java)
- **Purpose:** Verifies outbox publisher batching, retry scheduling, and DLQ handoff behavior.

| Test                                                 | Description                                                                            |
| ---------------------------------------------------- | -------------------------------------------------------------------------------------- |
| `publishesInSqsBatchesOfTenAndDeletesSuccessfulRows` | Publishes outbox rows in SQS batch calls (max 10 entries) and deletes successful rows. |
| `failedRowsAreRetriedAndSaved`                       | Failed entries increment retry count, persist error, and schedule next attempt.        |
| `maxRetriesMovesMessageToDlqAndDeletesOutboxRow`     | On retry exhaustion, message is sent to DLQ and removed from outbox.                   |

### [`EmailOutboxPublisherTest`](java/com/scrooge/clientservice/unit/service/EmailOutboxPublisherTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/EmailOutboxPublisherTest.java`](java/com/scrooge/clientservice/unit/service/EmailOutboxPublisherTest.java)
- **Purpose:** Verifies transport-agnostic email outbox publisher success, retry scheduling, and dead-letter marking behavior.

| Test                          | Description                                                          |
| ----------------------------- | -------------------------------------------------------------------- |
| `sendSuccessDeletesOutboxRow` | Successful SMTP delivery deletes the outbox row.                     |
| `sendFailureSchedulesRetry`   | SMTP failure increments retry count and schedules next attempt.      |
| `maxRetriesMarksDeadLettered` | When retry threshold is reached, outbox row is marked dead-lettered. |

### [`EmailNotificationPublisherTest`](java/com/scrooge/clientservice/unit/service/EmailNotificationPublisherTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/EmailNotificationPublisherTest.java`](java/com/scrooge/clientservice/unit/service/EmailNotificationPublisherTest.java)
- **Purpose:** Verifies SQS email publisher failure propagation so outbox retry/dead-letter logic can handle send failures.

| Test                         | Description                                                                 |
| ---------------------------- | --------------------------------------------------------------------------- |
| `blankQueueUrlIsNoOp`        | Blank queue URL skips publish without requesting SQS client.               |
| `missingSqsClientThrows`     | Missing SQS client surfaces failure instead of silently swallowing it.      |
| `serializationFailureThrows` | JSON serialization failures are surfaced as runtime exceptions.             |
| `sqsSendFailureThrows`       | SQS send failures are surfaced as runtime exceptions for outbox retries.    |

### [`ClientReassignmentServiceTest`](java/com/scrooge/clientservice/unit/service/ClientReassignmentServiceTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientReassignmentServiceTest.java`](java/com/scrooge/clientservice/unit/service/ClientReassignmentServiceTest.java)
- **Purpose:** Validates disabled-agent reassignment distribution, history writes, logging, email outbox enqueue behavior, and write-facade cache invalidation coupling.

| Test                                                             | Description                                                                                      |
| ---------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `distributesToLeastLoadedTargetsAndPersistsHistory`              | Reassigns disabled-agent clients using balanced least-loaded strategy, persists history rows, and evicts old/new agent list caches. |
| `invalidPayloadWithoutTargetsThrows`                             | Missing replacement targets is rejected.                                                         |
| `sendsAgentSummaryNotificationsViaOutboxWhenAgentEmailsProvided` | Reassignment enqueues both client reassignment and agent summary notification emails to outbox.  |
| `recordsHistoryWithSourceEventId`                                | Reassignment history rows include source event id for traceability.                              |
| `nullEventThrows`                                                | Null event input is rejected.                                                                    |
| `blankEventIdThrows`                                             | Blank `eventId` is rejected.                                                                     |
| `blankDisabledAgentThrows`                                       | Blank `disabledAgentId` is rejected.                                                             |
| `targetsContainingDisabledAgentThrows`                           | Replacement targets containing the disabled agent are rejected.                                  |
| `allBlankTargetsThrowValidationError`                            | Replacement targets containing only blank values are rejected.                                   |
| `noClientsToReassignReturnsZeroAndSkipsWrites`                   | No-op reassignment returns zero and avoids downstream writes/logging.                            |
| `trimsAndDeduplicatesTargetsBeforeDistribution`                  | Target IDs are normalized (trimmed/deduped) before deterministic distribution.                   |
| `blankReasonAndChangedByUseDefaults`                             | Blank `changeReason` and `changedBy` fall back to service defaults.                              |
| `nullAndBlankTargetsAreIgnoredWhenThereIsAtLeastOneValidTarget`  | Null/blank target entries are ignored when at least one valid replacement target exists.         |
| `nonBlankReasonAndChangedByAreTrimmedNotDefaulted`               | Non-blank `changedBy` and `changeReason` are trimmed and preserved instead of defaulted.         |
| `countLookupRunsOncePerUniqueSanitizedTarget`                    | Initial load lookup runs once per unique sanitized replacement target.                           |

### [`ClientReassignmentServiceDistributionLogicTest`](java/com/scrooge/clientservice/unit/service/ClientReassignmentServiceDistributionLogicTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientReassignmentServiceDistributionLogicTest.java`](java/com/scrooge/clientservice/unit/service/ClientReassignmentServiceDistributionLogicTest.java)
- **Purpose:** Parameterized scenario matrix for reassignment distribution logic across diverse load setups.

| Test                                 | Description                                                                                                                                                                                               |
| ------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `distributesAccordingToCurrentLoads` | Runs distribution scenarios for equal-load ties, skewed loads, single-target assignment, large-gap transition points, stable client-id ordering, and target sanitization (null/blank/duplicate handling). |

### [`ReassignmentInboxPollerTest`](java/com/scrooge/clientservice/unit/service/ReassignmentInboxPollerTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ReassignmentInboxPollerTest.java`](java/com/scrooge/clientservice/unit/service/ReassignmentInboxPollerTest.java)
- **Purpose:** Verifies queue poller ingests messages into inbox table and acks only on successful ingestion.

| Test                                               | Description                                                              |
| -------------------------------------------------- | ------------------------------------------------------------------------ |
| `successfulIngestDeletesMessage`                   | Successfully ingested inbox message is acknowledged (deleted) from SQS.  |
| `malformedPayloadDoesNotDeleteMessage`             | Invalid payload is not acknowledged so the queue can retry/DLQ it.       |
| `blankQueueUrlSkipsPolling`                        | Polling short-circuits when reassignment queue URL is unset/blank.       |
| `duplicateEventDeletesMessageAndDoesNotFailIngest` | Duplicate idempotency key is acknowledged to avoid poison-message loops. |
| `persistenceFailureDoesNotDeleteMessage`           | Transient ingest/storage errors leave messages for retry/redrive.        |
| `maxMessagesBelowOneIsClampedToOne`                | Poll request clamps `maxMessages` lower bound to SQS minimum of 1.       |
| `maxMessagesAboveTenIsClampedToTen`                | Poll request clamps `maxMessages` upper bound to SQS maximum of 10.      |
| `maxMessagesUsesConfiguredValueWhenWithinSqsRange` | Poll request uses configured `maxMessages` unchanged when value is 1-10. |
| `ingestsOnlyValidMessagesFromMixedBatch`           | Mixed batch processing acks only successfully ingested messages.         |
| `trimsEventIdBeforePersisting`                     | Event IDs are trimmed before inbox persistence.                          |

### [`ReassignmentInboxProcessorTest`](java/com/scrooge/clientservice/unit/service/ReassignmentInboxProcessorTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ReassignmentInboxProcessorTest.java`](java/com/scrooge/clientservice/unit/service/ReassignmentInboxProcessorTest.java)
- **Purpose:** Verifies store-first inbox processor behavior, including retries and dead-letter status.

| Test                                                            | Description                                                                                                    |
| --------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| `successfulProcessingMarksRowProcessed`                         | Successful business processing marks inbox row as `PROCESSED` and sets `reassignedCount`.                      |
| `failureSchedulesRetry`                                         | Failure increments retry count and schedules next attempt with backoff.                                        |
| `repeatedFailuresIncrementRetryCountAndDeadLetterAtThreshold`   | Consecutive failures increment `retryCount` on each run and dead-letter exactly at configured retry threshold. |
| `maxRetriesMarksDeadLetter`                                     | Retry exhaustion marks row as `DEAD_LETTER`.                                                                   |
| `noDueRowsNoOps`                                                | No due rows results in no processor actions.                                                                   |
| `cleanupRemovesProcessedRowsOlderThanRetention`                 | Cleanup task deletes processed inbox rows older than configured retention window.                              |
| `malformedInboxPayloadSchedulesRetry`                           | Malformed inbox JSON is treated as a retryable processing failure.                                             |
| `nullErrorMessageFallsBackToDefault`                            | Failures with null exception messages persist a safe default error message.                                    |
| `failedRetryWithZeroJitterUsesDeterministicBackoffWithinBounds` | Zero-jitter backoff uses deterministic delay bounded by configured base/max.                                   |
| `processorBatchSizeBelowOneIsClamped`                           | Processor batch size is clamped to at least one row.                                                           |
| `cleanupRetentionBelowOneDayIsClamped`                          | Cleanup retention is clamped to at least one day.                                                              |
| `maxRetriesBelowOneDeadLettersOnFirstFailure`                   | `maxRetries <= 0` is clamped and dead-letters on first failure.                                                |

### [`InboxMetricsServiceTest`](java/com/scrooge/clientservice/unit/service/InboxMetricsServiceTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/InboxMetricsServiceTest.java`](java/com/scrooge/clientservice/unit/service/InboxMetricsServiceTest.java)
- **Purpose:** Verifies dead-letter monitoring snapshot calculations used by inbox monitoring endpoint.

| Test                                                        | Description                                                                                    |
| ----------------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| `snapshotComputesReassignmentAndGdprDeadLetterCounts` | Computes reassignment dead-letter count, GDPR dead-letter count, total dead-letter count, oldest reassignment dead-letter age in minutes, and reassignment due-failed count from repository state. |
| `snapshotReturnsZeroAgeWhenNoDeadLetterRowsExist`           | Returns zero oldest age when there are no dead-letter rows.                                    |

### [`OwnershipGuardTest`](java/com/scrooge/clientservice/unit/service/OwnershipGuardTest.java)

- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/OwnershipGuardTest.java`](java/com/scrooge/clientservice/unit/service/OwnershipGuardTest.java)
- **Purpose:** Ownership and role enforcement tests.

| Test                                             | Description                                                              |
| ------------------------------------------------ | ------------------------------------------------------------------------ |
| `actorWithNoAdminOrAgentRoleIsForbidden`         | Actor with no recognized role is forbidden from ownership-scoped access. |
| `adminIsForbiddenFromClientDomainAccess`         | `requireAdminOrOwner` allows ADMIN bypass for ownership checks.          |
| `ownerAgentCanAccessOwnClient`                   | AGENT can access clients they own.                                       |
| `nonOwnerAgentIsForbidden`                       | AGENT cannot access another agent's clients.                             |
| `resolveAgentIdForCreateReturnsSubjectForAgent`  | AGENT create path resolves `agent_id` from JWT subject.                  |
| `resolveAgentIdForCreateRejectsAdmin`            | ADMIN is forbidden from create path agent-id resolution.                 |
| `resolveAgentIdForCreateRejectsActorWithoutRole` | Actor with no role is forbidden from create path agent-id resolution.    |
