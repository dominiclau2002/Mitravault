# Account Service

## Project Overview

The Account Service is a microservice built with Spring Boot that manages user accounts within the CRM system. It provides RESTful APIs for creating, retrieving, and deleting accounts, ensuring secure access through OAuth2 authentication with AWS Cognito. This service acts as the central point for account management, integrating with DynamoDB for data persistence and SQS for asynchronous logging.

### Key Features
- **Account Management**: Create, delete, and retrieve user accounts
- **Client-Based Queries**: Fetch accounts associated with specific clients
- **Secure Authentication**: OAuth2 integration with AWS Cognito for user authentication
- **Asynchronous Logging**: Outbox pattern with SQS for reliable log processing
- **Health Monitoring**: Spring Boot Actuator for application health checks
- **Containerized Deployment**: Docker support for easy deployment and scaling

### Architecture Overview
The service follows a layered architecture typical of Spring Boot applications:
- **Controller Layer**: Handles HTTP requests and responses (AccountController)
- **Service Layer**: Contains business logic (AccountService)
- **Repository Layer**: Manages data access to DynamoDB (AccountRepository)
- **DTO Layer**: Defines request/response data transfer objects (AccountRequestDTO, AccountResponseDTO)

The application uses the MVC pattern with DTOs for clean separation between internal models and external APIs. Security is handled through Spring Security with OAuth2 resource server configuration.

## Prerequisites & Tech Stack

### Tech Stack
- **Java**: 21 (OpenJDK)
- **Build Tool**: Gradle 8.x (use wrapper `./gradlew`)
- **Framework**: Spring Boot 4.0.2
- **Database**: AWS DynamoDB (local DynamoDB for development)
- **Authentication**: AWS Cognito (OAuth2)
- **Messaging**: AWS SQS
- **Containerization**: Docker & Docker Compose
- **Testing**: JUnit 5, Testcontainers

### External Dependencies
- AWS DynamoDB Local (for development)
- Cognito Simulator (for local OAuth2 testing)
- Docker and Docker Compose

## Getting Started

### 1. Clone the Repository
```bash
git clone <repository-url>
cd account_service
```

### 2. Environment Configuration
Copy the `.env` file and configure the necessary environment variables:

```bash
cp .env.example .env  # If .env.example exists, otherwise create .env
```

Key environment variables to set:
- `LOG_SQS_QUEUE_URL`: SQS queue URL for logging
- `LOG_SQS_REGION`: AWS region for SQS
- `LOG_SQS_ENDPOINT`: SQS endpoint (use localstack for dev)

### 3. Build the Project
```bash
./gradlew build
```

### 4. Run the Application
#### Using Docker Compose (Recommended)
```bash
docker-compose up --build
```
This will start the account service along with DynamoDB Local and Cognito Simulator.

#### Using Gradle
```bash
./gradlew bootRun
```

#### Using JAR
```bash
./gradlew bootJar
java -jar build/libs/account-service-0.0.1-SNAPSHOT.jar
```

### 5. Run Tests
```bash
./gradlew test
```

## Project Structure

```
src/
├── main/
│   ├── java/com/example/account/
│   │   ├── config/          # Configuration classes
│   │   ├── controller/      # REST controllers (AccountController)
│   │   ├── dto/             # Data Transfer Objects (AccountRequestDTO, AccountResponseDTO)
│   │   ├── enums/           # Enumeration classes
│   │   ├── exception/       # Custom exceptions
│   │   ├── handler/         # Exception handlers
│   │   ├── helper/          # Utility/helper classes
│   │   ├── repository/      # Data access layer (AccountRepository)
│   │   ├── security/        # Security configuration
│   │   └── service/         # Business logic (AccountService)
│   └── resources/
│       ├── application.yml  # Main configuration
│       └── .env             # Environment variables
└── test/
    ├── java/com/example/account/
    │   ├── integration/     # Integration tests
    │   └── unit/            # Unit tests
    └── resources/
        └── application-test.yml  # Test configuration
build.gradle                 # Gradle build script
settings.gradle              # Gradle settings
docker-compose.yml           # Docker Compose for local development
Dockerfile                   # Docker image definition
```

## API Reference

### Base URL
```
http://localhost:8080
```

### Authentication
The API uses OAuth2 with JWT tokens issued by AWS Cognito. Include the Bearer token in the Authorization header:

```
Authorization: Bearer <jwt-token>
```

To obtain a token, authenticate through the Cognito provider or use the Cognito Simulator in development.

### Endpoints

| Method | Endpoint | Description | Auth Required |
|--------|----------|-------------|---------------|
| `POST` | `/api/v1/accounts` | Create a new account | Yes |
| `DELETE` | `/api/v1/accounts/{accountID}` | Delete an account by ID | Yes |
| `GET` | `/api/v1/accounts/{clientID}` | Get accounts by client ID | Yes |
| `DELETE` | `/api/v1/accounts/client/{clientID}` | GDPR helper: delete all accounts for a client | Yes |
| `GET` | `/api/v1/accounts` | Get all accounts | Yes |

GDPR helper endpoint notes:
- Returns `200 OK` with JSON payload containing `deleted` count and `clientID`.

### Request/Response Examples

#### Create Account
**Request:**
```http
POST /api/v1/accounts
Authorization: Bearer <token>
Content-Type: application/json

{
  "clientID": "CLT-20483",
  "accountType": "SAVINGS",
  "accountStatus": "ACTIVE",
  "initialDeposit": 1500.00,
  "currency": "SGD",
  "branchID": 3
}

```

**Response:**
```json
{
  "clientID": "CLT-20483",
  "accountType": "SAVINGS",
  "accountStatus": "ACTIVE",
  "initialDeposit": 1500.00,
  "currency": "SGD",
  "branchID": 3
}
```

#### Get Accounts by Client ID
**Request:**
```http
GET /api/v1/accounts/CLT-20483
Authorization: Bearer <token>
```

**Response:**
```json
[
  {
  "clientID": "CLT-20483",
  "accountType": "SAVINGS",
  "accountStatus": "ACTIVE",
  "initialDeposit": 1500.00,
  "currency": "SGD",
  "branchID": 3
}
]
```

### Error Codes

| Status Code | Description |
|-------------|-------------|
| `200` | Success |
| `400` | Bad Request - Invalid input |
| `401` | Unauthorized - Invalid or missing token |
| `404` | Not Found - Account not found |
| `500` | Internal Server Error |

## Configuration

The application uses Spring Boot's configuration system with `application.yml` and environment variables via `.env` file.

### Key Configuration Properties

#### Required Settings
- `account-service.security.oauth2.cognito.issuer-uri`: Cognito issuer URI
- `account-service.dynamodb.endpoint`: DynamoDB endpoint
- `account-service.dynamodb.port`: DynamoDB port
- `account-service.dynamodb.accessKeyId`: AWS access key
- `account-service.dynamodb.secretAccessKey`: AWS secret key

#### Optional Settings
- `account-service.log.outbox.batch-size`: Log outbox batch size (default: 50)
- `account-service.log.outbox.interval-ms`: Log outbox interval (default: 5000ms)
- `account-service.log.sqs.queue-url`: SQS queue URL for logging
- `account-service.log.sqs.region`: SQS region (default: ap-southeast-1)
- `account-service.log.sqs.endpoint`: SQS endpoint

### Sample .env Configuration
```env
LOG_OUTBOX_BATCH_SIZE=50
LOG_OUTBOX_INTERVAL_MS=5000
LOG_SQS_QUEUE_URL=https://sqs.us-east-1.amazonaws.com/123456789012/log-queue
LOG_SQS_REGION=us-east-1
LOG_SQS_ENDPOINT=https://sqs.us-east-1.amazonaws.com
```

## Gradle Tasks Reference

| Task | Command | Description |
|------|---------|-------------|
| Build | `./gradlew build` | Compile and package the application |
| Test | `./gradlew test` | Run unit and integration tests |
| Run | `./gradlew bootRun` | Start the application in development mode |
| Clean | `./gradlew clean` | Delete build artifacts |
| Check | `./gradlew check` | Run all verifications (tests, static analysis) |
| BootJar | `./gradlew bootJar` | Create executable JAR file |

## Deployment

### Docker Deployment
Build and run using Docker Compose:

```bash
docker-compose up --build -d
```

The `Dockerfile` creates a minimal image based on OpenJDK 21, and `docker-compose.yml` includes:
- Account Service
- DynamoDB Local
- Cognito Simulator

### Cloud Deployment (AWS)
1. Build the JAR: `./gradlew bootJar`
2. Create ECR repository and push the Docker image
3. Deploy to ECS/Fargate with appropriate environment variables
4. Configure security groups and IAM roles for DynamoDB and SQS access

### CI/CD
The project supports automated deployment through GitHub Actions or similar CI/CD pipelines. Ensure environment variables are injected during deployment.

## Testing

The project uses JUnit 5 for testing with Spring Boot Test framework.

### Test Structure
- **Unit Tests**: Located in `src/test/java/com/example/account/unit/`
  - Test individual components in isolation
- **Integration Tests**: Located in `src/test/java/com/example/account/integration/`
  - Test component interactions using Testcontainers

### Running Tests
1. Start the Cognito simulator (from repo root):
```bash
cd cognito-simulator
npm ci
npm start
```

2. Start account-service test dependencies (from `account_service`):
```bash
docker compose -f docker-compose.test.yml up --build -d
```

3. Run tests (from `account_service`):
```bash
# Run all tests
./gradlew test

# Run specific test class
./gradlew test --tests "com.example.account.unit.AccountServiceTest"

# Run integration tests only
./gradlew test --tests "com.example.account.integration.*"
```

4. Tear down test dependencies after tests:
```bash
docker compose -f docker-compose.test.yml down -v
```

### Test Configuration
Integration tests use Testcontainers for DynamoDB and other dependencies. Test configuration is in `application-test.yml`.

## Contributing & License

### Contributing
1. Fork the repository
2. Create a feature branch: `git checkout -b feature/your-feature`
3. Commit changes: `git commit -am 'Add your feature'`
4. Push to branch: `git push origin feature/your-feature`
5. Create a Pull Request

### Code Style
Follow standard Java conventions and Spring Boot best practices. Use Lombok for boilerplate code reduction.

### License
This project is licensed under the MIT License - see the [LICENSE](../LICENSE) file for details.
