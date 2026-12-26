# System design: Order & Fulfillment

Binding for Stage 3. HTTP status codes and bodies are in `PRD.md` and `specs/contracts/openapi.yaml`. Class names are in `.assets/backend-frontend.txt`.

## 1. Process

One stateless Spring Boot process. No HTTP session. No in-memory order map, lock map, or pending-work queue. Accepted work lives in DynamoDB until the relay publishes it.

## 2. DynamoDB

One table, name from `ORDER_TABLE_NAME`. Keys `pk` (string) and `sk` (string).

| pk | sk | Attributes |
| --- | --- | --- |
| `ORDER#<orderId>` | `ORDER` | `status`, `version` (number), `customer_id`, `currency`, `total_amount` (decimal string), `items` (list), `created_at`, `updated_at` |
| `IDEM#<idempotencyKey>` | `IDEM` | `request_hash`, `response_status`, `response_body`, `expires_at` (number, epoch seconds, TTL attribute) |
| `OUTBOX` | `<createdAt>#<eventId>` | `event_id`, `event_type`, `order_id`, `payload` (JSON string), `claimed_at` (epoch seconds, absent until claimed) |
| `EVENT#<eventId>` | `EVENT` | `order_id`, `applied_at` |
| `STOCK#<sku>` | `STOCK` | `quantity` (number) |

`createdAt` in the outbox sort key is ISO-8601 UTC so lexicographic order matches time order. The event id inside `payload` equals `event_id`.

### 2.1 Create transaction

`TransactWriteItems`, three puts, each with `attribute_not_exists(pk)`:

1. `IDEM#<key>` / `IDEM`
2. `ORDER#<orderId>` / `ORDER` with `status=PENDING`, `version=1`
3. `OUTBOX` / `<createdAt>#<eventId>` with `event_type=OrderCreated`

`TransactionCanceledException` whose reasons include `ConditionalCheckFailed` is an idempotency race. The caller then `GetItem`s the idempotency row and either replays the stored body or throws `IdempotencyConflictException` (**409**). Any other cancellation reason propagates.

### 2.2 Consumer transaction

One `TransactWriteItems`:

* Put `EVENT#<eventId>` with `attribute_not_exists(pk)`.
* Update `ORDER#<orderId>` where `status = :expected AND version = :version`, then set the next status and `version = version + 1`.
* Put the next `OUTBOX` row when the transition emits an event.

If the inbox put fails the condition, the delivery is a duplicate: do not change the order, count `messages.duplicate`, and delete the SQS message.

### 2.3 Stock

Reserve with a condition `quantity >= :requested` on each `STOCK#<sku>`, in the same transaction as `PENDING → RESERVED` and the `InventoryReserved` outbox put. One stock update per line. The default profile does not insert stock at startup. Spring profile `local` inserts one simulation row, `STOCK#SKU-1` with `quantity` 10, so a developer can place that sku from the React client. See `TESTING_PLAN.md`.

Tests insert simulation items before they run the consumer. The happy path uses `STOCK#SKU-1` with `quantity` **10**. The short path uses `STOCK#SKU-1` with `quantity` **0**, or omits the item. An absent item is short stock.

If any stock condition fails, that transaction cancels. The handler then runs a second transaction: status `FAILED`, stock unchanged, no `InventoryReserved`, plus the terminal SNS outbox row. It deletes the SQS message. A stock failure is not the duplicate-inbox path.

A payment decline is a business result from the simulator. That transaction sets `FAILED`, adds the requested quantity back onto each line, writes `InventoryReleaseRequested`, and writes the terminal SNS outbox row.

`InventoryReleaseRequested` is consumed next. Its transaction only puts the inbox item. It does not change stock again.

## 3. Status machine

| From | To |
| --- | --- |
| `PENDING` | `RESERVED`, `FAILED`, `CANCELLED` |
| `RESERVED` | `PAID`, `FAILED`, `CANCELLED` |
| `PAID` | `FULFILLING`, `REFUNDING` |
| `FULFILLING` | `COMPLETED`, `REFUNDING` |
| `REFUNDING` | `REFUNDED` |
| `COMPLETED`, `REFUNDED`, `FAILED`, `CANCELLED` | none |

`FAILED` and `CANCELLED` mean no money was captured. After `PAID`, a reversal is `REFUNDING` then `REFUNDED`.

v1 consumer path:

| Incoming event | Success | Failure |
| --- | --- | --- |
| `OrderCreated` | `RESERVED` + `InventoryReserved` | `FAILED` when stock is short or the stock item is absent |
| `InventoryReserved` | `PAID` + `PaymentCaptured` | `FAILED` + restore stock + `InventoryReleaseRequested` on decline |
| `PaymentCaptured` | `FULFILLING` + `ShipmentConfirmed` | — |
| `ShipmentConfirmed` | `COMPLETED` + terminal SNS outbox | — |
| `InventoryReleaseRequested` | inbox only; stock unchanged | — |

`ShipmentConfirmed` is the in-process shipment simulator. There is no carrier client. The consumer applies it as soon as it is delivered.

`COMPLETED`, `REFUNDED`, `FAILED`, and `CANCELLED` also write an outbox row that the relay publishes to SNS. Customer cancel is allowed by the state machine and has **no HTTP route** in v1 (`specs/scenarios/03-ambiguous.md`).

## 4. SQS and SNS

* Queue URL: `ORDER_QUEUE_URL` (`orders.fifo`).
* `MessageGroupId` = `orderId`. `MessageDeduplicationId` = `eventId`.
* Dead-letter queue `orders-dlq.fifo` via the queue redrive policy (`maxReceiveCount`). The application does not create the queues.
* Transient handler failure: `ChangeMessageVisibility` with exponential backoff and jitter. Do not delete the message.
* Delete the message only after the consumer transaction commits.
* Topic ARN: `ORDER_STATUS_TOPIC_ARN` (`order-status`). The relay sends terminal outbox rows there and order-progress rows to SQS. After the broker accepts the payload, delete the outbox item.
* Claim: conditional update of `claimed_at` where it is absent or older than the claim timeout. A crash after claim and before delete is recovered by that timeout. A crash after the broker accepts and before delete can publish a duplicate; the inbox makes the second apply a no-op.

## 5. Payment simulator

v1 `PaymentClient` is an in-process simulator. It does not open an HTTP connection and it has no provider URL. `capture` takes `orderId` as its idempotency key. The running bean returns **captured** for every id. The same id returns the same decision for the life of the process.

Tests replace the bean. A decline fake returns **declined**. A transport fake throws before returning a decision. Decline is a business result. A thrown transport failure leaves the SQS message in place and counts `handler.failures`. Consecutive transport failures open a small in-process circuit on that class. The circuit is not a library.

The SSM SecureString named by `PAYMENT_API_KEY_PARAMETER` is still loaded at startup and is not logged. The simulator does not send that value anywhere. Tests stub the parameter load. Refunds stay on the same class for a later cancel playbook. v1 does not call `refund`.

## 6. Configuration and IAM

`application.yml` placeholders:

```yaml
order:
  table-name: ${ORDER_TABLE_NAME}
  queue-url: ${ORDER_QUEUE_URL}
  status-topic-arn: ${ORDER_STATUS_TOPIC_ARN}
  payment-parameter-name: ${PAYMENT_API_KEY_PARAMETER}
```

Also `AWS_REGION`, `spring.threads.virtual.enabled=true`, `spring.main.keep-alive=true`, `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=30s`.

Health groups:

```yaml
management:
  endpoint:
    health:
      probes:
        enabled: true
      group:
        liveness:
          include: livenessState
        readiness:
          include: readinessState,dynamoDb,sqs
```

Readiness calls DynamoDB and SQS on the order of 30 seconds. Liveness does not call them.

The task role may call DynamoDB on this table, SQS on these two queues, SNS publish on this topic, and `ssm:GetParameter` on this parameter. v1 does not ship a static access key and does not use Secrets Manager.

## 7. Metrics and logs

JSON logs on stdout. Fields may include `orderId` and `eventId`. Counters, with fixed names and no id dimensions:

* `orders.accepted` — a new **202**, not a replay
* `messages.duplicate` — inbox condition failed
* `handler.failures` — consumer transaction or payment transport failed
