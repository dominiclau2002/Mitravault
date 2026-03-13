# Test Documentation

This document describes tests grouped by folder.

## Integration

### `integration/controller`

### [`ClientControllerContractTest`](java/com/scrooge/clientservice/integration/controller/ClientControllerContractTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/integration/controller/ClientControllerContractTest.java`](java/com/scrooge/clientservice/integration/controller/ClientControllerContractTest.java)
- **Purpose:** REST controller contract/response shape checks.

| Test | Description |
|---|---|
| `createClientReturnsCreatedIdResponse` | Create endpoint returns `201 Created` with `IdResponse`. |
| `getClientReturnsMappedClientResponse` | Get endpoint maps `ClientEntity` to `ClientResponse` correctly. |
| `patchClientReturnsUpdatedIdAndUsesPathClientId` | Patch endpoint returns updated id and uses path `clientId` in command mapping. |
| `putClientReturnsUpdatedIdAndUsesPathClientId` | Put endpoint returns updated id and uses path `clientId` in command mapping. |
| `deleteClientReturnsDeletedTrue` | Delete endpoint returns `DeleteResponse` with `deleted=true`. |
| `updateVerificationStatusReturnsUpdatedClientResponse` | Verify endpoint returns updated `ClientResponse` payload. |
| `createClientWithoutSubjectClaimThrowsUnauthorized` | Missing JWT `sub` claim is rejected at controller mapping stage. |
| `createClientWithoutRoleClaimThrowsUnauthorized` | Missing JWT `cognito:groups` claim is rejected at controller mapping stage. |
| `createClientWithoutAuthenticationThrowsUnauthorized` | Missing authentication token is rejected as unauthorized. |
| `getClientWithoutSubjectClaimThrowsUnauthorized` | Missing JWT `sub` claim is rejected for get endpoint mapping. |
| `getClientWithoutRoleClaimThrowsUnauthorized` | Missing JWT `cognito:groups` claim is rejected for get endpoint mapping. |
| `patchClientWithoutRoleClaimThrowsUnauthorized` | Missing JWT `cognito:groups` claim is rejected for patch endpoint mapping. |
| `putClientWithoutSubjectClaimThrowsUnauthorized` | Missing JWT `sub` claim is rejected for put endpoint mapping. |
| `deleteClientWithoutRoleClaimThrowsUnauthorized` | Missing JWT `cognito:groups` claim is rejected for delete endpoint mapping. |
| `verifyClientWithoutSubjectClaimThrowsUnauthorized` | Missing JWT `sub` claim is rejected for verify endpoint mapping. |

### `integration/repository`

### [`RepositoryIntegrationTest`](java/com/scrooge/clientservice/integration/repository/RepositoryIntegrationTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/integration/repository/RepositoryIntegrationTest.java`](java/com/scrooge/clientservice/integration/repository/RepositoryIntegrationTest.java)
- **Purpose:** Repository integration tests with embedded DB.

| Test | Description |
|---|---|
| `persistsClientWithAgentOwnership` | Client with `agent_id` is persisted successfully. |
| `rejectsClientWithoutAgentId` | Client without `agent_id` is rejected (NOT NULL constraint). |
| `findByClientIdAndAgentIdReturnsOwnedClient` | Ownership-aware finder returns record for matching `clientId` and `agentId`. |
| `findByClientIdAndAgentIdEmptyForDifferentOwner` | Ownership-aware finder returns empty for non-owner agent id. |
| `existsByEmailIgnoreCaseMatchesRegardlessOfCase` | Case-insensitive email existence checks work as expected. |
| `existsByEmailIgnoreCaseAndClientIdNotExcludesSameClientId` | Duplicate email checks exclude current client id during updates. |
| `existsByPhoneAndClientIdNotExcludesSameClientId` | Duplicate phone checks exclude current client id during updates. |

### `integration/security`

### [`HttpSecurityAndExceptionMappingTest`](java/com/scrooge/clientservice/integration/security/HttpSecurityAndExceptionMappingTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/integration/security/HttpSecurityAndExceptionMappingTest.java`](java/com/scrooge/clientservice/integration/security/HttpSecurityAndExceptionMappingTest.java)
- **Purpose:** HTTP security filter-chain behavior and exception-to-status mapping checks using `MockMvc`.

| Test | Description |
|---|---|
| `apiEndpointWithoutTokenReturnsUnauthorized` | Protected API endpoint rejects requests without bearer token (`401`). |
| `apiEndpointWithInvalidBearerTokenReturnsUnauthorized` | Invalid bearer token is rejected by resource server (`401`). |
| `endpointWithMissingGroupsClaimReturnsUnauthorized` | Token missing `cognito:groups` is rejected as unauthorized. |
| `endpointWithMissingSubjectClaimReturnsUnauthorized` | Token missing `sub` is rejected as unauthorized. |
| `forbiddenFromServiceIsMappedTo403` | `ForbiddenException` from service maps to HTTP `403`. |
| `notFoundFromServiceIsMappedTo404` | `NotFoundException` from service maps to HTTP `404`. |
| `validTokenCanAccessProtectedEndpoint` | Valid token can access protected endpoint (`200`). |
| `validTokenCreateEndpointRespondsCreated` | Valid token can call create endpoint (`201`). |

### [`CognitoJwtValidatorJwksCacheIntegrationTest`](java/com/scrooge/clientservice/integration/security/CognitoJwtValidatorJwksCacheIntegrationTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/integration/security/CognitoJwtValidatorJwksCacheIntegrationTest.java`](java/com/scrooge/clientservice/integration/security/CognitoJwtValidatorJwksCacheIntegrationTest.java)
- **Purpose:** Validates real JWKS endpoint fetch behavior with cache TTL using a local in-process HTTP JWKS server.

| Test | Description |
|---|---|
| `jwksIsFetchedOnceWithinTtlAndRefetchedAfterExpiry` | Two validations within TTL fetch JWKS once; after TTL expiry, JWKS is fetched again. |

## Unit

### `unit/security`

### [`CognitoJwtValidatorTest`](java/com/scrooge/clientservice/unit/security/CognitoJwtValidatorTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/security/CognitoJwtValidatorTest.java`](java/com/scrooge/clientservice/unit/security/CognitoJwtValidatorTest.java)
- **Purpose:** JWT validation and `RequestActor` construction.

| Test | Description |
|---|---|
| `buildsActorFromValidJwtClaims` | Valid JWT with correct audience and roles builds `RequestActor`. |
| `rejectsTokenWithInvalidAudience` | Token with wrong audience throws `UnauthorizedException`. |
| `acceptsAudienceAsListContainingExpected` | Accepts JWT when `aud` is an array containing expected audience. |
| `rejectsAudienceListWithoutExpected` | Rejects JWT when `aud` array does not contain expected audience. |
| `acceptsGroupsAsCommaSeparatedString` | Parses comma-separated `cognito:groups` into roles correctly. |
| `rejectsWhenMissingGroupsClaim` | Rejects JWT missing `cognito:groups` claim. |
| `rejectsUnknownRoleInGroups` | Rejects JWT when role value is unsupported (for example `SUPERUSER`). |
| `rejectsWhenDecoderReturnsNull` | Rejects when decoder returns `null` token result. |
| `rejectsWhenDecoderThrows` | Rejects when decoder throws runtime exception. |
| `rejectsWhenDecoderThrowsExpiredTokenValidationException` | Rejects tokens when decoder signals expiry validation failure. |
| `rejectsWhenDecoderThrowsIssuerMismatchValidationException` | Rejects tokens when decoder signals issuer mismatch validation failure. |
| `rejectsWhenSubjectMissing` | Rejects JWT with missing `sub` claim. |
| `rejectsWhenSubjectBlank` | Rejects JWT with blank `sub` claim. |

### [`RequestActorResolverTest`](java/com/scrooge/clientservice/unit/security/RequestActorResolverTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/security/RequestActorResolverTest.java`](java/com/scrooge/clientservice/unit/security/RequestActorResolverTest.java)
- **Purpose:** JWT claim-to-`RequestActor` mapping edge-case coverage.

| Test | Description |
|---|---|
| `fromJwtRejectsNullJwt` | Rejects null JWT input. |
| `fromJwtRejectsMissingSubject` | Rejects JWT missing `sub` claim. |
| `fromJwtRejectsBlankSubject` | Rejects JWT with blank `sub` claim. |
| `fromJwtRejectsMissingGroupsClaim` | Rejects JWT missing `cognito:groups` claim. |
| `fromJwtRejectsUnsupportedGroupsType` | Rejects JWT when `cognito:groups` has unsupported type. |
| `fromJwtAcceptsCommaSeparatedGroupsWithWhitespaceAndBlankEntries` | Parses comma-separated groups with whitespace/blank entries correctly. |
| `fromJwtAcceptsCollectionGroups` | Parses collection-based groups claim correctly. |

### [`JwksTtlCacheTest`](java/com/scrooge/clientservice/unit/security/JwksTtlCacheTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/security/JwksTtlCacheTest.java`](java/com/scrooge/clientservice/unit/security/JwksTtlCacheTest.java)
- **Purpose:** Verifies JWKS TTL cache behavior used by `NimbusJwtDecoder`.

| Test | Description |
|---|---|
| `getWithLoaderUsesCachedValueWithinTtl` | Loader executes once and cached JWKS value is reused before TTL expiry. |
| `getWithLoaderReloadsAfterTtlExpiry` | Expired entry is reloaded on next request. |
| `zeroTtlBehavesAsNoCache` | Zero TTL disables storage and forces loader execution every read. |

### `unit/service`

### [`ClientApplicationServiceCoreWorkflowTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceCoreWorkflowTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceCoreWorkflowTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceCoreWorkflowTest.java)
- **Purpose:** Core create/update/read workflow behavior, ownership enforcement, and role checks.

| Test | Description |
|---|---|
| `createClientSetsAgentFromJwtSubjectForAgentRole` | AGENT can create a client; `agent_id` is set from JWT subject. |
| `createClientRejectsDuplicateEmail` | Rejects create when email already exists. |
| `createClientRejectsNonAgentRole` | Rejects create for non-AGENT roles. |
| `updateClientWithoutClientIdFailsValidation` | Update without `clientId` throws `ValidationException`. |
| `updateClientWithPartialFieldsSucceeds` | Partial update (for example only `firstName`) merges with existing fields. |
| `updateVerificationStatusDisallowsRegression` | State regression (for example `VERIFIED` -> `PENDING`) is rejected. |
| `getClientAsWrongOwnerReturnsNotFound` | Wrong-owner AGENT lookup returns not found (ownership-scoped fetch). |
| `getClientUsesReadCache` | Read path resolves ownership through cache-backed lookup. |
| `getClientWithNonAgentRoleIsForbidden` | Non-AGENT role is forbidden for client-domain read access. |
| `updateVerificationStatusEvictsCacheOnSuccess` | Verification status update evicts cached client entry. |
| `deleteClientEvictsCache` | Delete operation evicts cached owned-client entry. |
| `updateClientLogsInteractionEvenWhenNoFieldsChange` | Update interaction is logged even when payload causes no state change. |
| `updateClientMasksPiiInLoggedChanges` | Update logs include changed fields with field-aware masking for PII values. |

### [`ClientApplicationServiceNameDobValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNameDobValidationTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNameDobValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNameDobValidationTest.java)
- **Purpose:** Name and date-of-birth boundary validation tests.

| Test | Description |
|---|---|
| `createClientAcceptsNameBoundaries` | Accepts boundary name lengths (`2` and `50`). |
| `createClientRejectsFirstNameTooShort` | Rejects firstName shorter than 2 characters. |
| `createClientRejectsLastNameTooLong` | Rejects lastName longer than 50 characters. |
| `createClientRejectsFirstNameContainingNonAlphabetCharacters` | Parameterized: rejects firstName containing digits/punctuation/symbols. |
| `createClientRejectsLastNameContainingNonAlphabetCharacters` | Parameterized: rejects lastName containing digits/punctuation/symbols. |
| `createClientAcceptsAgeBoundaries18And100` | Accepts age boundaries of 18 and 100 years. |
| `createClientRejectsAgeBelow18` | Rejects age below 18 years. |
| `createClientRejectsAgeAbove100` | Rejects age above 100 years. |

### [`ClientApplicationServiceNormalizationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNormalizationTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNormalizationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceNormalizationTest.java)
- **Purpose:** Input normalization and normalized uniqueness behavior.

| Test | Description |
|---|---|
| `createClientNormalizesFieldsBeforePersist` | Input normalization is applied before persistence (email/phone/gender/trimmed fields). |
| `createClientRejectsDuplicatePhoneAfterNormalization` | Rejects duplicate phone after normalization. |
| `createClientNormalizesPhoneBeforeDuplicateCheck` | Parameterized: multiple phone input formats are normalized before duplicate checks. |
| `updateClientNormalizesProvidedFieldsBeforePersist` | Update path normalizes provided fields (email/phone/gender/address/city/state/country/postalCode) before save. |

### [`ClientApplicationServicePhoneValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePhoneValidationTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServicePhoneValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePhoneValidationTest.java)
- **Purpose:** Phone validation boundaries (global and country-specific).

| Test | Description |
|---|---|
| `createClientAcceptsPhoneBoundaryAtMinTenDigits` | Accepts global minimum valid phone length (10 digits). |
| `createClientAcceptsPhoneBoundaryAtMaxForGb` | Accepts country-specific maximum boundary case for GB (12 digits). |
| `createClientAcceptsCountrySpecificPhoneLengthBoundaries` | Parameterized: accepts per-country min/max phone length boundaries. |
| `createClientRejectsPhoneLengthBelowCountryMinimum` | Parameterized: rejects per-country below-min phone length. |
| `createClientRejectsPhoneLengthAboveCountryMaximum` | Parameterized: rejects per-country above-max phone length. |
| `createClientRejectsPhoneBelowMinimumLength` | Rejects phone shorter than global minimum. |
| `createClientRejectsPhoneAboveMaximumLength` | Rejects phone longer than global maximum. |
| `createClientRejectsPhoneWhenCountryCodeDoesNotMatchProfileCountry` | Rejects phone number when country code does not match profile country. |
| `createClientRejectsPhoneWhenCountryMissing` | Rejects phone validation when `country` is missing. |

### [`ClientApplicationServicePostalValidationTest`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePostalValidationTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServicePostalValidationTest.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServicePostalValidationTest.java)
- **Purpose:** Postal validation rules and country dependency checks.

| Test | Description |
|---|---|
| `createClientRejectsSingaporePostalCodeNotSixDigits` | Rejects SG postal code that is not exactly 6 digits. |
| `createClientAcceptsUsZipPlus4Format` | Accepts US ZIP+4 postal format (`12345-6789`). |
| `createClientRejectsUsInvalidPostalFormat` | Rejects invalid US postal format. |
| `createClientRejectsPostalCodeWhenCountryMissing` | Rejects postal validation when `country` is missing. |
| `createClientRejectsUnsupportedCountryForPhoneAndPostalValidation` | Rejects unsupported countries for phone/postal rule checks. |

### [`ClientApplicationServiceTestSupport`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceTestSupport.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientApplicationServiceTestSupport.java`](java/com/scrooge/clientservice/unit/service/ClientApplicationServiceTestSupport.java)
- **Purpose:** Shared test setup/fixtures for `ClientApplicationService` unit test classes.

### [`PiiMaskerTest`](java/com/scrooge/clientservice/unit/service/PiiMaskerTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/PiiMaskerTest.java`](java/com/scrooge/clientservice/unit/service/PiiMaskerTest.java)
- **Purpose:** Verifies field-based masking policy for audit-log payload values.

| Test | Description |
|---|---|
| `masksNameKeepingFirstCharacter` | Name fields keep first character and mask remaining characters. |
| `masksEmailWithFirstCharacterPerSectionAndFixedStars` | Email masking keeps first character of local/domain labels and masks remainder. |
| `masksPhoneKeepingLastFourDigits` | Phone masking keeps last four digits and masks remaining digits. |
| `fullyRedactsAddress` | Address fields are fully redacted. |
| `masksDateOfBirthKeepingYearOnly` | Date of birth keeps year and redacts month/day. |
| `leavesAllowedNonPiiFieldsRaw` | Allowed non-PII fields remain unmasked. |
| `masksPostalCodeKeepingFirstTwoCharacters` | Postal code keeps first two characters and masks the rest. |

### [`ClientReadCacheCachingTest`](java/com/scrooge/clientservice/unit/service/ClientReadCacheCachingTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/ClientReadCacheCachingTest.java`](java/com/scrooge/clientservice/unit/service/ClientReadCacheCachingTest.java)
- **Purpose:** Validates cache hit behavior, cache eviction, and owner-scoped cache key isolation.

| Test | Description |
|---|---|
| `repeatedReadUsesCacheAndHitsRepositoryOnce` | Repeated owned-client reads hit repository once and serve subsequent reads from cache. |
| `evictForcesReloadFromRepository` | Explicit cache eviction causes next read to reload from repository. |
| `ownerIsPartOfCacheKey` | Cache key includes owner context so one agent cannot reuse another agent's cache entry. |

### [`LogOutboxPublisherTest`](java/com/scrooge/clientservice/unit/service/LogOutboxPublisherTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/LogOutboxPublisherTest.java`](java/com/scrooge/clientservice/unit/service/LogOutboxPublisherTest.java)
- **Purpose:** Verifies outbox publisher batching, retry scheduling, and DLQ handoff behavior.

| Test | Description |
|---|---|
| `publishesInSqsBatchesOfTenAndDeletesSuccessfulRows` | Publishes outbox rows in SQS batch calls (max 10 entries) and deletes successful rows. |
| `failedRowsAreRetriedAndSaved` | Failed entries increment retry count, persist error, and schedule next attempt. |
| `maxRetriesMovesMessageToDlqAndDeletesOutboxRow` | On retry exhaustion, message is sent to DLQ and removed from outbox. |

### [`OwnershipGuardTest`](java/com/scrooge/clientservice/unit/service/OwnershipGuardTest.java)
- **Location:** [`src/test/java/com/scrooge/clientservice/unit/service/OwnershipGuardTest.java`](java/com/scrooge/clientservice/unit/service/OwnershipGuardTest.java)
- **Purpose:** Ownership and role enforcement tests.

| Test | Description |
|---|---|
| `actorWithNoAdminOrAgentRoleIsForbidden` | Actor with no recognized role is forbidden from ownership-scoped access. |
| `adminIsForbiddenFromClientDomainAccess` | ADMIN is forbidden from client-domain operations. |
| `ownerAgentCanAccessOwnClient` | AGENT can access clients they own. |
| `nonOwnerAgentIsForbidden` | AGENT cannot access another agent's clients. |
| `resolveAgentIdForCreateReturnsSubjectForAgent` | AGENT create path resolves `agent_id` from JWT subject. |
| `resolveAgentIdForCreateRejectsAdmin` | ADMIN is forbidden from create path agent-id resolution. |
| `resolveAgentIdForCreateRejectsActorWithoutRole` | Actor with no role is forbidden from create path agent-id resolution. |
