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
| `rejectsWhenSubjectMissing` | Rejects JWT with missing `sub` claim. |
| `rejectsWhenSubjectBlank` | Rejects JWT with blank `sub` claim. |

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
| `getClientWithNonAgentRoleIsForbidden` | Non-AGENT role is forbidden for client-domain read access. |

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
