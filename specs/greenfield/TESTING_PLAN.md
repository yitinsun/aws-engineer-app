# Testing plan: backend v1

Gate 4 command, from `backend/`:

```
mvn clean test
```

JaCoCo line coverage must be ≥ 0.80. No `@Disabled` and no `@Ignore`. Tests must not call AWS.

## Mandatory classes

### `OrderStateMachineTest`

One assertion per row of the transition table in `SYSTEM_DESIGN.md`, including every terminal status rejecting a next status.

### `OrderCreationTxTest`

Uses a fake DynamoDB client that records `TransactWriteItems` and serves `GetItem`.

| Case | Expected |
| --- | --- |
| New key | One transaction with `IDEM#`, `ORDER#` (`PENDING`), and `OUTBOX` `OrderCreated`. Returns **202**. `totalAmount` is computed. `expires_at` is about 24 hours ahead. |
| Same key, same hash, unexpired, body stored | **202** with the stored body. No second order item. |
| Same key, different hash | **409** |
| Expired key | **409** |
| `ConditionalCheckFailed` then missing item | **409** |
| Cancellation for a reason other than `ConditionalCheckFailed` | Propagates. Not replayed as **202**. |

### `OrderEventConsumerTest`

Seed stock in the fake DynamoDB client. Do not read a live table.

| Fixture | Item |
| --- | --- |
| Enough stock | `STOCK#SKU-1`, `quantity` 10 |
| Short stock | `STOCK#SKU-1`, `quantity` 0 |
| Absent stock | no `STOCK#` item for the sku |

| Case | Expected |
| --- | --- |
| `OrderCreated` with enough stock | `RESERVED`, `InventoryReserved` outbox row, stock decremented, SQS message deleted |
| `OrderCreated` with short stock | `FAILED`, stock unchanged, message deleted |
| `OrderCreated` with no stock item | `FAILED`, message deleted |
| `InventoryReserved` capture succeeds | `PAID`, `PaymentCaptured` |
| `InventoryReserved` decline | `FAILED`, stock restored, `InventoryReleaseRequested` |
| `InventoryReleaseRequested` | Stock unchanged, message deleted |
| `PaymentCaptured` | `FULFILLING`, `ShipmentConfirmed` outbox row, message deleted |
| `ShipmentConfirmed` | `COMPLETED`, message deleted |
| Second delivery of the same `eventId` | Order unchanged, `messages.duplicate` incremented, message deleted |
| Transport failure from `PaymentClient` | Message not deleted |

`PaymentClient` is the in-process simulator. A unit test on that class shows three results: the default bean returns captured, a decline fake is not a transport failure, and a thrown transport failure is what opens the circuit. No test opens a socket.

### `OrderLocalFlowTest`

Backend integration test. It is part of `mvn clean test`. `@SpringBootTest` with a random port and profile `local`. `order.workers.auto-start=false` so the test calls `OutboxRelay.pollOnce()` and `OrderEventConsumer.pollOnce()` itself.

One in-memory implementation backs this test and the unit tests above. It must enforce `attribute_not_exists(pk)`, `status = expected AND version = expected`, and `quantity >= requested`. It is not a DynamoDB service. A pass here does not prove the real service's expression syntax.

| Case | Expected |
| --- | --- |
| `POST /api/v1/orders` for `SKU-1`, then drain the relay and consumer | **202** `PENDING`, then `GET` returns `COMPLETED`. Stock for `SKU-1` is less than 10. |
| Same `Idempotency-Key` and same body | **202** with the same `orderId`. |
| Same key, different body | **409** |
| `POST` for `SKU-MISSING`, then drain | `GET` returns `FAILED` |
| `GET /actuator/health/liveness` | **200**, and the body does not depend on a DynamoDB or SQS call |
| `GET /actuator/health/readiness` | **200** while the in-memory clients are up |

No test in this class calls AWS.

## Local UI against that profile

This is how a person runs the React client against the backend. It is not a second coverage gate.

1. From `backend/`: `mvn spring-boot:run -Dspring-boot.run.profiles=local`
2. From `frontend/`: `npm run dev`
3. Submit sku `SKU-1`, quantity 1, unit price `10.50`. The page shows “Order accepted”, then the status reaches `COMPLETED`.
4. Submit sku `SKU-MISSING`. The status reaches `FAILED`.

The browser talks to `http://localhost:8080` through the Vite proxy. Nothing in this loop uses an AWS account.

## Not mandatory in v1

A live AWS account, Docker, LocalStack, Testcontainers, and a browser automation library. The opt-in frontend check is specified in `specs/frontend/TESTING_PLAN.md`. Stage 6 still records health group names and counter names from the workspace, not from a cloud call.
