# EventBridge + SFTP + Lambda + DynamoDB — Transaction Ingestion Guide

This guide describes the **SFTP-based ingestion pipeline**: an external system (e.g. bank) uploads transaction CSV files to your SFTP server; EventBridge runs a Lambda **every 1 hour**; that Lambda **connects to SFTP**, **downloads** the CSVs, **parses** them using a shared helper, and **writes** transactions to DynamoDB. There is **no S3** in this flow.

---

## Part 1: Who Does What

| Responsibility | Who does it |
|----------------|-------------|
| **Hosting the SFTP server** | Your open-source SFTP container (Docker). |
| **Uploading transaction CSVs** | External / bank system (or you), via an SFTP client (e.g. Zilla). |
| **Connecting to SFTP, downloading CSVs, parsing, and writing to DynamoDB** | **SftpIngestHandler** (Lambda), triggered by **EventBridge every 1 hour**. |

- **EventBridge** = “Every **1 hour**, invoke the SFTP ingest Lambda.”
- **SftpIngestHandler** = “Connect to SFTP, download CSV files, parse each row via the shared ingest helper, write to DynamoDB.”

---

## Part 2: Architecture Overview

```text
External system / Bank system
        ↓
Uploads CSV to SFTP (e.g. via Zilla)
        ↓
SFTP server (your Docker container)
        ↓
EventBridge rule (rate: 1 hour)  ──invokes──▶  SftpIngestHandler (Lambda)
        ↓
        │  1. Connect to SFTP
        │  2. List *.csv in SFTP_BASE_DIR (e.g. /incoming)
        │  3. For each file: download → TransactionIngestHelper.ingestStream(...) → DynamoDB
        │  4. Move file to SFTP_PROCESSED_DIR (optional, to avoid duplicates)
        ↓
DynamoDB table: transactions
```

---

## Part 3: The Handler — SftpIngestHandler

- **Trigger**: EventBridge schedule (`rate(1 hour)`).
- **Handler class**: `com.scrooge.transaction.lambda.SftpIngestHandler`
- **Input**: `ScheduledEvent` (from EventBridge; payload can be empty).

**Responsibilities:**

1. Read configuration from environment variables (see Part 4).
2. Create an SFTP client (e.g. using sshj or JSch).
3. List all `*.csv` files under `SFTP_BASE_DIR` (e.g. `/incoming`).
4. For each CSV file:
   - Open an `InputStream` from SFTP.
   - Call the **shared ingest helper** `TransactionIngestHelper.ingestStream(in, dynamo, tableName)` to parse CSV and write rows to DynamoDB.
   - If ingest succeeds: **move** the file to `SFTP_PROCESSED_DIR` (or delete it) so it is not processed again next run.
5. Log and return a summary: number of files processed, number of rows written.

---

## Part 4: Environment Variables

Configure the Lambda (or your local runner) with:

| Variable | Required | Example | Purpose |
|----------|----------|---------|---------|
| `SFTP_HOST` | Yes | `localhost` or Docker service name | SFTP server host. |
| `SFTP_PORT` | No | `22` | SFTP port. |
| `SFTP_USERNAME` | Yes | `sftpuser` | SFTP login. |
| `SFTP_PASSWORD` | Yes* | `secret` | SFTP password (* or use key-based auth). |
| `SFTP_BASE_DIR` | Yes | `/incoming` | Directory to scan for CSV files. |
| `SFTP_PROCESSED_DIR` | No | `/processed` | Move files here after successful ingest (avoids duplicates). |
| `TABLE_NAME` | No | `transactions` | DynamoDB table name. |
| `AWS_REGION` | No | `ap-southeast-1` | AWS region for DynamoDB. |
| `DYNAMODB_ENDPOINT` | No | `http://localhost:8000` | Override for DynamoDB Local; leave empty for real AWS. |

---

## Part 5: Shared Ingest Helper (TransactionIngestHelper)

All CSV → DynamoDB logic lives in **one place** so there is no duplicated parsing code.

- **Method to use from SftpIngestHandler**: `ingestStream(InputStream in, DynamoDbClient dynamo, String tableName)`.
- **Behaviour**:
  - Read CSV header; map columns: `transactionId` (optional), `clientId`, `type`, `amount`, `date`, `status`.
  - For each data row: normalize type (D/W) and status (COMPLETED/PENDING/FAILED), build DynamoDB item (same schema as `TransactionRepository`), `PutItem`.
  - Return (or log) number of rows written; skip bad rows with a warning.

**One transaction record** in DynamoDB has: `id`, `clientId`, `type`, `amount`, `date`, `status`.

**CSV format** (what the bank/external system uploads):

```text
transactionId,clientId,type,amount,date,status
tx-001,client-001,D,1500.00,2025-03-01,COMPLETED
tx-002,client-001,W,200.50,2025-03-02,PENDING
```

- `transactionId`: optional; if missing, the helper generates a UUID for `id`.
- `type`: `D` or `W` (or Deposit/Withdrawal; normalize to D/W).
- `status`: COMPLETED, PENDING, FAILED (or normalize from other spellings).

---

## Part 6: Avoiding Duplicate Processing

- If files stay in `/incoming`, the Lambda will process them **every run**.
- **Recommended**: After successfully ingesting a file, **move** it to `SFTP_PROCESSED_DIR` (e.g. `/processed`). The next run only lists `/incoming`, so only new files are processed.
- For the first version you can skip the move and accept re-processing while testing; add the move step once the pipeline works.

---

## Part 7: EventBridge Schedule (Making It Configurable)

The **1 hour** interval is set in the **EventBridge rule**, not in the Lambda code.

- **AWS Console**: When creating the rule, set schedule to e.g. `rate(1 hour)`.
- **Infrastructure as code (Terraform / CloudFormation)**: Use a variable/parameter for the schedule expression (e.g. `rate(1 hour)` or `rate(5 minutes)` for dev).
- **Scripts**: When creating the rule via CLI, pass the schedule from an env var or config file.

The Lambda has no notion of “how often I run”; it just runs when EventBridge invokes it.

---

## Part 8: Testing Locally (Lambda Not Deployed)

1. **Start DynamoDB Local and create the table**

   From the `transaction/` directory:

   ```bash
   docker-compose up -d dynamodb-local dynamodb-init
   ```

   Check the table exists:

   ```bash
   aws dynamodb list-tables --endpoint-url http://localhost:8000
   ```

2. **Start your SFTP server** (Docker) and note host, port, username, password, and base directory (e.g. `/incoming`).

3. **Upload a test CSV** (e.g. `docs/sample-transactions.csv`) into the SFTP base directory using Zilla or another SFTP client.

4. **Set environment variables** (PowerShell example):

   ```powershell
   $env:SFTP_HOST = "localhost"
   $env:SFTP_PORT = "22"
   $env:SFTP_USERNAME = "your-user"
   $env:SFTP_PASSWORD = "your-password"
   $env:SFTP_BASE_DIR = "/incoming"
   $env:TABLE_NAME = "transactions"
   $env:AWS_REGION = "ap-southeast-1"
   $env:DYNAMODB_ENDPOINT = "http://localhost:8000"
   ```

5. **Run the handler as plain Java** (no Lambda deployment):
   - Use a JUnit test or a small `main` that instantiates `SftpIngestHandler` and calls `handleRequest(null, null)`.
   - Or run the same code path that the Lambda would execute.

6. **Check DynamoDB is populated**:

   ```bash
   aws dynamodb scan --endpoint-url http://localhost:8000 --table-name transactions
   ```

   You should see items with `id`, `clientId`, `type`, `amount`, `date`, `status` matching your CSV.

---

## Part 9: Deploying to AWS — Connect Your Code to AWS Lambda

After you have written and tested your code in `transaction/src/main/java/com/scrooge/transaction/lambda/` (including `SftpIngestHandler` and the shared ingest helper), connect it to AWS Lambda as follows.

### 9.1 Build a deployment JAR

From the `transaction/` directory, build a **fat JAR** that includes your handler and all dependencies (AWS SDK, Lambda runtime, SFTP library, etc.). For example, with Maven Shade:

```bash
cd transaction
mvn clean package -Plambda
```

If you use a different build (e.g. Gradle or a plain `mvn package` with a Shade plugin), the result should be a single JAR (e.g. `transaction-service-lambda.jar` or `transaction-service-0.0.1-SNAPSHOT.jar`) in `target/`. Lambda will run this JAR, so it must contain every dependency the handler needs.

### 9.2 Create the function in the AWS Lambda console

1. In the AWS Lambda console, go to **Functions** and click **Create function**.
2. **Author from scratch**.
3. **Function name**: e.g. `sftp-transaction-ingest`.
4. **Runtime**: **Java 17** (match your project’s Java version).
5. **Architecture**: leave default (e.g. x86_64).
6. Under **Permissions**, either create a new execution role with basic Lambda permissions or use an existing one. You will add DynamoDB (and if needed VPC) permissions in the next step.
7. Click **Create function**.

### 9.3 Upload your code

1. On the function’s **Code** tab, in **Code source**, open the **Upload from** dropdown and choose **.zip or .jar file**.
2. **Upload** your built JAR (e.g. `target/transaction-service-lambda.jar`). If the JAR is large (> 10 MB), you may need to upload it to S3 first and then choose **Upload a file from Amazon S3** and enter the S3 URL.
3. Save. The console will show the uploaded deployment package.

### 9.4 Set the handler

1. Go to the **Code** tab → **Runtime settings** → **Edit**.
2. **Handler**: set to the class and method Lambda should invoke:
   ```text
   com.scrooge.transaction.lambda.SftpIngestHandler::handleRequest
   ```
3. Save.

### 9.5 Configure environment variables

1. Open the **Configuration** tab → **Environment variables** → **Edit**.
2. Add the variables your handler reads (see Part 4), for example:
   - `SFTP_HOST` — your SFTP server host (e.g. an EC2 hostname or public IP if the server is reachable from Lambda).
   - `SFTP_PORT` — e.g. `22`.
   - `SFTP_USERNAME` — SFTP user.
   - `SFTP_PASSWORD` — SFTP password (consider using AWS Secrets Manager later).
   - `SFTP_BASE_DIR` — e.g. `/incoming`.
   - `SFTP_PROCESSED_DIR` — e.g. `/processed` (optional).
   - `TABLE_NAME` — `transactions`.
   - `AWS_REGION` — e.g. `ap-southeast-1` or your Lambda region.
3. Do **not** set `DYNAMODB_ENDPOINT` so the Lambda uses the real DynamoDB endpoint in AWS.
4. Save.

### 9.6 IAM permissions

1. **Configuration** → **Permissions** → click the **Execution role** name to open IAM.
2. Attach a policy that allows:
   - **DynamoDB**: `dynamodb:PutItem`, `dynamodb:BatchWriteItem` on the `transactions` table (and same table in the correct region/account).
3. If your SFTP server is inside a VPC (e.g. EC2), put the Lambda in the **same VPC** (Configuration → VPC) and ensure the security group allows outbound TCP to the SFTP port (e.g. 22). If the SFTP server is publicly reachable, you can leave Lambda without VPC (default).

### 9.7 Test the function

1. In the Lambda console, open the **Test** tab.
2. Create a test event with an empty JSON payload, e.g. `{}` (EventBridge schedule events are often empty or minimal).
3. Click **Test**. Check the execution result and logs: the handler should connect to SFTP, list/process CSV files, and write to DynamoDB.

### 9.8 Wire EventBridge (schedule)

1. In **EventBridge** (Amazon EventBridge), create a **Rule**.
2. **Schedule** → **Recurring schedule** → e.g. `rate(1 hour)` or a cron expression.
3. **Target** → **Lambda function** → select your function (e.g. `sftp-transaction-ingest`).
4. Ensure EventBridge has permission to invoke the Lambda (the console usually adds this when you set the target).

---

**DynamoDB**: Create the `transactions` table in the same region as the Lambda (partition key `id` String, GSI `clientId-index` on `clientId`) if you have not already. The Lambda will write to this table using the default DynamoDB endpoint (no `DYNAMODB_ENDPOINT`).

---

## Part 10: Summary

| Component | Role |
|-----------|------|
| **External / bank + SFTP client** | Upload transaction CSV files to your Docker SFTP server. |
| **Docker SFTP server** | Holds CSV files (e.g. in `/incoming`). |
| **EventBridge rule** | Schedules **SftpIngestHandler** every 1 hour. |
| **SftpIngestHandler (Lambda)** | Connects to SFTP, downloads CSVs, calls **TransactionIngestHelper.ingestStream(...)**, writes to DynamoDB; optionally moves files to `/processed`. |
| **DynamoDB `transactions` table** | Stores ingested transactions (id, clientId, type, amount, date, status). |
