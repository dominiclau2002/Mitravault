# Test Documentation

This document describes what is tested in each test file.

## Test Files

### `ClientApplicationServiceTest`

**Location:** `src/test/java/com/scrooge/clientservice/service/ClientApplicationServiceTest.java`

Unit tests for the `ClientApplicationService` business logic.


| Test                                              | Description                                                   |
| ------------------------------------------------- | ------------------------------------------------------------- |
| `createClientSetsAgentFromJwtSubjectForAgentRole` | AGENT can create a client; `agent_id` is set from JWT subject |
| `updateClientWithoutClientIdFailsValidation`      | Update without `clientId` throws `ValidationException`        |
| `updateClientWithPartialFieldsSucceeds`           | Partial update (e.g. only firstName) merges with existing     |
| `updateVerificationStatusDisallowsRegression`     | Status regression (e.g. VERIFIED → PENDING) is rejected       |


---

### `ClientServiceEndpointContractTest`

**Location:** `src/test/java/com/scrooge/clientservice/endpoint/ClientServiceEndpointContractTest.java`

Unit tests for the SOAP endpoint layer; verifies request/response contract.


| Test                                       | Description                                                |
| ------------------------------------------ | ---------------------------------------------------------- |
| `createClientReturnsExpectedResponseShape` | Endpoint returns correct response shape for `CreateClient` |


---

### `CognitoJwtValidatorTest`

**Location:** `src/test/java/com/scrooge/clientservice/security/CognitoJwtValidatorTest.java`

Unit tests for JWT validation and `RequestActor` construction.


| Test                              | Description                                                     |
| --------------------------------- | --------------------------------------------------------------- |
| `buildsActorFromValidJwtClaims`   | Valid JWT with correct audience and roles builds `RequestActor` |
| `rejectsTokenWithInvalidAudience` | Token with wrong audience throws `UnauthorizedException`        |


---

### `OwnershipGuardTest`

**Location:** `src/test/java/com/scrooge/clientservice/service/OwnershipGuardTest.java`

Unit tests for ownership and role enforcement.


| Test                                     | Description                                         |
| ---------------------------------------- | --------------------------------------------------- |
| `adminCanAccessAnyOwner`                 | ADMIN can access any client regardless of ownership |
| `ownerAgentCanAccessOwnClient`           | AGENT can access clients they own                   |
| `nonOwnerAgentIsForbidden`               | AGENT cannot access another agent's clients         |
| `actorWithNoAdminOrAgentRoleIsForbidden` | Actor with no ADMIN or AGENT role cannot access     |


---

### `RepositoryIntegrationTest`

**Location:** `src/test/java/com/scrooge/clientservice/repository/RepositoryIntegrationTest.java`

Integration tests for the `ClientRepository` with an embedded database.


| Test                               | Description                                                 |
| ---------------------------------- | ----------------------------------------------------------- |
| `persistsClientWithAgentOwnership` | Client with `agent_id` is persisted successfully            |
| `rejectsClientWithoutAgentId`      | Client without `agent_id` is rejected (NOT NULL constraint) |


---

### `SoapAuthorizationHeaderExtractorTest`

**Location:** `src/test/java/com/scrooge/clientservice/security/SoapAuthorizationHeaderExtractorTest.java`

Unit tests for Bearer token extraction from SOAP headers.


| Test                                   | Description                                                   |
| -------------------------------------- | ------------------------------------------------------------- |
| `extractsBearerTokenFromSoapHeader`    | Bearer token is correctly extracted from Authorization header |
| `throwsWhenAuthorizationHeaderMissing` | Missing Authorization header throws `UnauthorizedException`   |


