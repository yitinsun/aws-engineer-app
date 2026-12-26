# Order & Fulfillment

A production **Order & Fulfillment Service** on **Spring Boot 4.2** (Java 21 or 25) accepts an order over HTTP and finishes the work on **Amazon SQS**. **Amazon DynamoDB** is the system of record. **Amazon SNS** publishes a notification when the order reaches a terminal status. DynamoDB, SQS, and SNS each have an Always Free monthly allowance, so this shape can run on the Free plan without a database instance that is billed for every hour it exists.

The transactional outbox still applies. The API writes the order and the unpublished event in one DynamoDB transaction. A relay sends that event to SQS only after the transaction commits.

## 1. Cloud Engineering Shape

This is the section 2 architecture from the AWS Free Tier guide, applied to this service.

* **Stateless process.** There is no HTTP session and no in-memory map of orders, locks, or pending work. Any replica can serve `POST` and `GET` and can poll the same queue. Replacing an instance leaves accepted orders and unpublished events in DynamoDB.
* **Externalized configuration.** `application.yml` holds structure only. The table name, queue URL, topic ARN, and Region come from environment variables. The payment API key is an SSM Parameter Store **SecureString**, read at startup with the instance role. Non-secret tunables that should change without a rebuild are standard SSM parameters. AWS API calls use the default credentials provider chain and the task role. Secrets Manager remains available when the exercise is its rotation lifecycle; each secret there draws on credits, so it is not the default store.
* **Health and observability.** Actuator exposes `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness`. Liveness is the process. Readiness also checks DynamoDB and SQS, on a slow interval so the checks stay inside the Always Free request allowances. Logs are structured JSON on stdout and are collected in CloudWatch Logs. A few custom counters (orders accepted, duplicate deliveries, handler failures) go to CloudWatch with fixed dimensions, so they stay inside the Always Free metric allowance.
* **Asynchronous work.** `POST /api/v1/orders` commits key-value state in DynamoDB and returns **202 Accepted**. The relay places `OrderCreated` on an SQS FIFO queue. The consumer retries transient failures, records every applied `event_id`, and treats a duplicate delivery as a success. Terminal statuses are also written to the outbox and relayed to SNS.

## 2. DynamoDB State

One table, `orders`, keyed by `pk` and `sk`. Keeping every item in that table leaves the provisioned capacity in one place, inside the account's Always Free allowance.

| pk | sk | Item |
| --- | --- | --- |
| `ORDER#<orderId>` | `ORDER` | Status, `version`, `customer_id`, embedded line items, `total_amount` as a decimal string, `currency` |
| `IDEM#<idempotencyKey>` | `IDEM` | `request_hash`, `response_status`, `response_body`, `expires_at` (TTL, epoch seconds) |
| `OUTBOX` | `<createdAt>#<eventId>` | `event_type`, `order_id`, JSON payload, `claimed_at`. Deleted after SQS or SNS accepts it |
| `EVENT#<eventId>` | `EVENT` | Consumer inbox. A conditional put makes a redelivery a no-op |
| `STOCK#<sku>` | `STOCK` | On-hand quantity for the reservation update |

Money is stored as a decimal string and mapped with `BigDecimal`. DynamoDB TTL drops expired idempotency rows. A rate-limit counter, if added later, is another item with a TTL in this table.

Statuses: `PENDING`, `RESERVED`, `PAID`, `FULFILLING`, `COMPLETED`, `REFUNDING`, `REFUNDED`, `FAILED`, `CANCELLED`.

`FAILED` and `CANCELLED` mean no money was captured. After `PAID`, a reversal is `REFUNDING` then `REFUNDED`.

## 3. SQS Pipeline

The FIFO queue `orders.fifo` uses `MessageGroupId = orderId`, so events for one order stay in order, and `MessageDeduplicationId = eventId`. The 5-minute FIFO deduplication window is extra protection. The inbox item is the guarantee that still works after that window.

1. **One DynamoDB transaction.** `TransactWriteItems` inserts the idempotency item (`attribute_not_exists(pk)`), the `PENDING` order, and the `OrderCreated` outbox item. The outbox `event_id` is the id inside the payload. A failed condition cancels the whole transaction, so a concurrent retry cannot create a second order.
2. **Relay.** A single poller claims unpublished outbox rows with a conditional update on `claimed_at`, sends each row to SQS, and deletes the outbox item after the send succeeds. The claim is released when `claimed_at` is older than the claim timeout, which recovers a relay that died after the claim. A crash after SQS accepts the message and before the delete sends a duplicate; the inbox turns that into a no-op.
3. **Consumer.** The handler deletes the SQS message only after its own `TransactWriteItems` commits. That transaction inserts `EVENT#<eventId>` with `attribute_not_exists(pk)`, updates the order with `status = expected AND version = expected`, and writes the next outbox row.
   * `OrderCreated`: decrement `STOCK#<sku>` while `quantity >= requested`. Success writes `RESERVED` and `InventoryReserved`. A missing stock item is the same as short stock. The handler then writes `FAILED` in a second transaction. Tests insert simulation rows (for example `STOCK#SKU-1` with quantity 10). The process does not seed stock at startup.
   * `InventoryReserved`: the in-process payment simulator captures with `orderId` as its idempotency key. It does not call a payment provider. The default decision is captured, which writes `PAID` and `PaymentCaptured`. A test can force a decline, which writes `FAILED`, restores stock, and writes `InventoryReleaseRequested`. The next delivery of that event only records the inbox.
   * `PaymentCaptured`: write `FULFILLING` and `ShipmentConfirmed`. The shipment simulator accepts that event immediately and writes `COMPLETED`. There is no carrier call.
   * Cancel from `PENDING` writes `CANCELLED`. Cancel from `RESERVED` writes `CANCELLED` and restores stock. Cancel from `PAID` or `FULFILLING` writes `REFUNDING`, then `REFUNDED` after the refund call succeeds.
   * A terminal status also writes an outbox row that the relay publishes to the SNS topic `order-status`.
4. **Retries and the dead-letter queue.** A transient failure changes the message visibility with exponential backoff and jitter. The queue redrive policy moves a message to `orders-dlq.fifo` after `maxReceiveCount`. Alarm on the depth of that queue. The original group continues.

The client reads progress from `GET /api/v1/orders/{orderId}`.

## 4. Project Structure

```text
order-service/
├── src/main/java/com/yitinsun/orders/
│   ├── api/
│   │   ├── OrderController.java
│   │   ├── OrderRequest.java
│   │   ├── OrderResponse.java
│   │   └── GlobalExceptionHandler.java       # RFC 9457 ProblemDetail
│   ├── application/
│   │   ├── OrderCommandService.java          # replays an idempotency conflict
│   │   └── OrderCreationTx.java              # one TransactWriteItems
│   ├── domain/
│   │   ├── Order.java
│   │   ├── OrderStatus.java
│   │   └── OrderStateMachine.java
│   ├── persistence/
│   │   └── OrderTable.java                   # DynamoDB item keys and conditions
│   ├── messaging/
│   │   ├── OutboxRelay.java                  # SQS send, then SNS for terminal rows
│   │   └── OrderEventConsumer.java           # poll, transact, then delete
│   ├── health/
│   │   ├── DynamoDbHealthIndicator.java
│   │   └── SqsHealthIndicator.java
│   └── config/
│       ├── AwsConfig.java                    # SDK clients from the default credentials chain
│       ├── ParameterStoreConfig.java         # SecureString payment key
│       ├── JacksonConfig.java                # JsonMapperBuilderCustomizer (Jackson 3)
│       └── ObservabilityConfig.java
└── src/main/resources/
    └── application.yml                       # placeholders only; values come from the environment
```

The task role is limited to this table, these two queues, this topic, and this parameter. The app does not ship a static access key.

```yaml
order:
  table-name: ${ORDER_TABLE_NAME}
  queue-url: ${ORDER_QUEUE_URL}
  status-topic-arn: ${ORDER_STATUS_TOPIC_ARN}
  payment-parameter-name: ${PAYMENT_API_KEY_PARAMETER}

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

## 5. Core Implementation Patterns

### Idempotent create

The idempotency condition and the order insert are one `TransactWriteItems` call. `TransactionCanceledException` with a `ConditionalCheckFailed` reason means the key already exists, so the caller loads that item and replays it. The same key and the same hash replay the stored **202** while the row is unexpired. A different hash, an expired key, or a key that is not visible yet is **409 Conflict**. Expiry does not open a second order for that key.

```java
@Service
public class OrderCommandService {

    private final OrderCreationTx transactions;

    public OrderCommandService(OrderCreationTx transactions) {
        this.transactions = transactions;
    }

    public OrderResponse createOrder(String idempotencyKey, OrderRequest request) {
        String requestHash = request.fingerprint();
        try {
            return transactions.create(idempotencyKey, requestHash, request);
        } catch (TransactionCanceledException conflict) {
            if (!conditionalFailure(conflict)) {
                throw conflict;
            }
            return transactions.replay(idempotencyKey, requestHash);
        }
    }

    private boolean conditionalFailure(TransactionCanceledException conflict) {
        return conflict.cancellationReasons().stream()
                .anyMatch(reason -> "ConditionalCheckFailed".equals(reason.code()));
    }
}
```

```java
@Service
public class OrderCreationTx {

    static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    private final DynamoDbClient dynamoDb;
    private final String tableName;
    private final JsonMapper jsonMapper;

    public OrderCreationTx(DynamoDbClient dynamoDb, @Value("${order.table-name}") String tableName, JsonMapper jsonMapper) {
        this.dynamoDb = dynamoDb;
        this.tableName = tableName;
        this.jsonMapper = jsonMapper;
    }

    public OrderResponse create(String idempotencyKey, String requestHash, OrderRequest request) {
        UUID orderId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String outboxSortKey = Instant.now() + "#" + eventId;
        OrderResponse response = OrderResponse.accepted(orderId, request);
        dynamoDb.transactWriteItems(TransactWriteItemsRequest.builder()
                .transactItems(
                        putNew("IDEM#" + idempotencyKey, "IDEM", idempotencyItem(requestHash, response)),
                        putNew("ORDER#" + orderId, "ORDER", orderItem(orderId, request)),
                        putNew("OUTBOX", outboxSortKey, outboxItem(eventId, orderId, request)))
                .build());
        return response;
    }

    public OrderResponse replay(String idempotencyKey, String requestHash) {
        Map<String, AttributeValue> item = dynamoDb.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        "pk", AttributeValue.fromS("IDEM#" + idempotencyKey),
                        "sk", AttributeValue.fromS("IDEM")))
                .build()).item();
        long expiresAt = item == null || item.isEmpty() ? 0 : Long.parseLong(item.get("expires_at").n());
        if (item == null || item.isEmpty()
                || !requestHash.equals(item.get("request_hash").s())
                || expiresAt < Instant.now().getEpochSecond()) {
            throw new IdempotencyConflictException();
        }
        return jsonMapper.readValue(item.get("response_body").s(), OrderResponse.class);
    }

    private TransactWriteItem putNew(String pk, String sk, Map<String, AttributeValue> attributes) {
        Map<String, AttributeValue> item = new HashMap<>(attributes);
        item.put("pk", AttributeValue.fromS(pk));
        item.put("sk", AttributeValue.fromS(sk));
        return TransactWriteItem.builder()
                .put(Put.builder()
                        .tableName(tableName)
                        .item(item)
                        .conditionExpression("attribute_not_exists(pk)")
                        .build())
                .build();
    }
}
```

`expires_at` is epoch seconds so DynamoDB TTL can delete the item. `JsonMapper` is the Jackson 3 mapper (`tools.jackson.databind.json.JsonMapper`). Configure it with a `JsonMapperBuilderCustomizer`.

### State transitions

Each consumer transition is a conditional update in the same transaction as the inbox put and the next outbox put.

```java
public enum OrderStatus {
    PENDING,
    RESERVED,
    PAID,
    FULFILLING,
    COMPLETED,
    REFUNDING,
    REFUNDED,
    FAILED,
    CANCELLED;

    public boolean canTransitionTo(OrderStatus next) {
        return switch (this) {
            case PENDING -> next == RESERVED || next == FAILED || next == CANCELLED;
            case RESERVED -> next == PAID || next == FAILED || next == CANCELLED;
            case PAID -> next == FULFILLING || next == REFUNDING;
            case FULFILLING -> next == COMPLETED || next == REFUNDING;
            case REFUNDING -> next == REFUNDED;
            case COMPLETED, REFUNDED, FAILED, CANCELLED -> false;
        };
    }
}
```

## 6. Runtime Guardrails

| Concern | Practice |
| --- | --- |
| **Configuration** | Environment variables supply the table name, queue URL, topic ARN, and Region. SSM SecureString supplies the payment key. The image and the git repository contain neither. |
| **Credentials** | The EC2 or ECS task role is the only AWS credential. The role names the table, the two queues, the topic, and the parameter. |
| **Schema** | The item contract lives in `OrderTable` and the repository README. New attributes are optional so a replica running the previous version can still read the item. |
| **Clients** | The AWS SDK has explicit connect and read timeouts. Payment and shipment are in-process simulators: no payment provider and no carrier. A circuit breaker wraps the payment simulator. Consumer concurrency is capped. |
| **Virtual threads** | On Java 21 or 25, set `spring.threads.virtual.enabled=true` for blocking SDK and HTTP calls, and `spring.main.keep-alive=true` so the virtual-thread poller keeps the process up. |
| **Probes** | Liveness includes only `livenessState`. Readiness includes `dynamoDb` and `sqs`. Probe those dependencies on the order of 30 seconds. |
| **Logs and metrics** | JSON logs include `orderId` and `eventId` as fields. Counters omit those ids. CloudWatch receives `orders.accepted`, `messages.duplicate`, and `handler.failures`. |
| **Shutdown** | `server.shutdown=graceful` and `spring.lifecycle.timeout-per-shutdown-phase=30s`. The poller stops taking messages and leaves anything unacknowledged for the visibility timeout, which redelivers it to another replica. |
