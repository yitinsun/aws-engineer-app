# aws-engineer-app

Order and fulfillment service on AWS. A Spring Boot process accepts an order over HTTP and finishes the work on Amazon SQS. Amazon DynamoDB is the system of record. Amazon SNS receives a notification when the order reaches a terminal status. A React client places the order and polls its status.

The HTTP contract is `specs/contracts/openapi.yaml`. Product rules are in `specs/greenfield/PRD.md`. The React client is specified in `specs/frontend/`.

## Stack

| Part | Choice |
| --- | --- |
| Backend | Java 21, Spring Boot 4.2.0, Maven, package `com.yitinsun.orders` |
| State and messaging | DynamoDB table `orders`, SQS FIFO `orders.fifo`, DLQ `orders-dlq.fifo`, SNS topic `order-status` |
| Secret | SSM Parameter Store SecureString named by `PAYMENT_API_KEY_PARAMETER` |
| API docs | springdoc OpenAPI UI 3.3.0 |
| Frontend | Node.js 24, React 19, TypeScript 5.9, Vite 6 |

Payment capture and shipment confirmation are in-process simulators. v1 has no cancel route.

## HTTP API

| Method | Path | Result |
| --- | --- | --- |
| `POST` | `/api/v1/orders` | **202** `PENDING`. Requires header `Idempotency-Key`. |
| `GET` | `/api/v1/orders/{orderId}` | **200** with the current status, or **404**. |
| `GET` | `/actuator/health` | Aggregate health. |
| `GET` | `/actuator/health/liveness` | Process only. |
| `GET` | `/actuator/health/readiness` | Process plus DynamoDB and SQS. |
| `GET` | `/swagger-ui.html` | Swagger UI. |
| `GET` | `/v3/api-docs` | OpenAPI document. |

Any other path returns **404**. Client errors use `application/problem+json`. A reused `Idempotency-Key` with a different body, or an expired key, returns **409**.

Create body:

```json
{
  "customerId": "cust-100",
  "currency": "USD",
  "items": [
    { "sku": "SKU-1", "quantity": 2, "unitPrice": "10.50" }
  ]
}
```

Statuses: `PENDING`, `RESERVED`, `PAID`, `FULFILLING`, `COMPLETED`, `REFUNDING`, `REFUNDED`, `FAILED`, `CANCELLED`.

## Run locally

Profile `local` uses in-memory DynamoDB, SQS, SNS, and SSM stand-ins. It seeds `STOCK#SKU-1` with quantity 10. Nothing in this loop calls AWS.

From `backend/`:

```
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

From `frontend/`:

```
npm install
npm run dev
```

Open the Vite URL. The dev server proxies `/api` and `/actuator` to `http://localhost:8080`. Submit sku `SKU-1` to reach `COMPLETED`. Submit sku `SKU-MISSING` to reach `FAILED`.

Local Swagger UI: `http://localhost:8080/swagger-ui.html`.

## Run against AWS

The default profile reads these environment variables:

* `ORDER_TABLE_NAME`
* `ORDER_QUEUE_URL`
* `ORDER_STATUS_TOPIC_ARN`
* `PAYMENT_API_KEY_PARAMETER`
* `AWS_REGION`

Credentials come from the default provider chain, such as an EC2 instance role. Do not put an access key in the repository. The default profile does not seed stock.

The application does not create the table, queues, or topic. DynamoDB, SQS, and SNS can stay inside Always Free monthly allowances for a small demo. An EC2 instance, its disk, and a public IPv4 address are billed while they run.

## Tests

From `backend/`:

```
mvn clean test
```

JaCoCo line coverage must be at least 80%. Tests must not call a live AWS account.

From `frontend/`:

```
npm test
```

`npm test` uses a fake `fetch` and does not need the backend. The opt-in integration file runs only when `ORDER_API_BASE` is set. Point that variable at the local backend, not at an AWS host:

```
ORDER_API_BASE=http://localhost:8080 npm test
```

## Repository map

| Path | Role |
| --- | --- |
| `backend/` | Spring Boot module |
| `frontend/` | React client |
| `specs/greenfield/` | Backend product, design, stack, and tests |
| `specs/frontend/` | React product, design, stack, and tests |
| `specs/contracts/openapi.yaml` | HTTP contract |
| `specs/domain/glossary.md` | Shared status and event language |
| `specs/brownfield/` | Signed changes after the first backend build |
| `AGENTS.md` | Gate and lifecycle rules for agents |
