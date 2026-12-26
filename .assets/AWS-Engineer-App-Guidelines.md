# AWS engineer app — guidelines

Brochure for the person on the page and for anyone reviewing the lab. It states why the order page exists, the rules the design follows, and how to use the page. It does not add paths, status codes, or queue names. Those stay in `.assets/SDD-Structure.txt`, `specs/contracts/openapi.yaml`, and `specs/`.

## Contents

1. [Business purpose](#1-business-purpose)
2. [Design principles](#2-design-principles)
3. [How one order is fulfilled](#3-how-one-order-is-fulfilled)
4. [User manual](#4-user-manual)
5. [What this version does not do](#5-what-this-version-does-not-do)

## 1. Business purpose

A customer places an order. The service accepts it immediately, then reserves stock, captures payment, and confirms shipment in the background. The page shows the current status until the order stops moving.

v1 is one Spring Boot process and one React page. There is no account and no cancel button. The wire is JSON over HTTP. DynamoDB is the system of record. The page does not own order state.

Payment capture and shipment confirmation are in-process simulators. v1 does not call a payment provider or a carrier.

### Who it is for

| Reader | What they use the lab for |
| --- | --- |
| The person on the page | Place an order and watch the status reach a terminal word. |
| Someone running the lab | Start the backend on profile `local`, then the Vite page. No AWS account is required for that loop. |
| Someone reviewing the design | Accept with **202**, then fulfill on SQS. One DynamoDB table. Terminal statuses also go to SNS. |

### What a turn does

| Action | What you get |
| --- | --- |
| Open the page | The wordmark `Orders`, the line `Place an order. Status updates on its own.`, and the form. The status card is hidden. |
| Place order, backend up | `Order accepted`, the `orderId`, and the status word. The page then polls until the status is terminal. |
| Place order with sku `SKU-1` on profile `local` | Status moves to `COMPLETED`. |
| Place order with sku `SKU-MISSING` on profile `local` | Status moves to `FAILED`. |
| Place order, **400** or **409** | The problem `detail` under the form. Polling does not start. |
| Place order, backend down | The browser error. The form stays on screen. |

A missing `Idempotency-Key` is HTTP **400** with `detail` `Idempotency-Key is required`. A reused key with a different body, an expired key, or a key that is not visible yet is HTTP **409**. A missing order is HTTP **404**.

## 2. Design principles

1. **Accept, then fulfill.** `POST /api/v1/orders` returns **202** with status `PENDING`. Inventory, payment, and shipment run after that response. The page reads progress with `GET /api/v1/orders/{orderId}`.
2. **One idempotency key per submit.** The page generates one `Idempotency-Key` and keeps it in `sessionStorage` until the **202** returns. A second click while the request is in flight reuses that key. The same unexpired key and the same body replay the stored **202**.
3. **One DynamoDB table.** Keys are `pk` and `sk`. Prefixes are `ORDER#`, `IDEM#`, `OUTBOX`, `EVENT#`, and `STOCK#`. Create is one `TransactWriteItems`. The consumer writes the inbox item, the next status, and the next outbox row in one transaction.
4. **SQS FIFO keeps one order in order.** `MessageGroupId` is `orderId`. `MessageDeduplicationId` is `eventId`. The inbox makes a duplicate delivery a no-op. The application does not create the queues.
5. **The relay publishes after commit.** The create transaction writes the outbox row. The relay claims that row, sends `OrderCreated` to SQS, and deletes the row after the broker accepts it. Terminal statuses also write an outbox row that the relay publishes to SNS.
6. **Simulators, not live vendors.** The running payment bean returns captured for every `orderId`. Shipment confirmation is applied as soon as `ShipmentConfirmed` is delivered. Tests can force a decline or a transport failure.
7. **The browser calls relative URLs.** Locally, Vite proxies `/api` and `/actuator` to `http://localhost:8080`. There is no CORS filter on the backend. A hosted page is served from the same origin as the API.
8. **Legal paths only.** The process serves the order routes, the three health paths, and the signed Swagger paths. Any other path is **404**. There is no cancel route.
9. **One page, no account.** The page is a single column: form, then status. There is no second route, no login, and no progress percent.
10. **Tests do not call AWS.** Backend tests use in-memory or mocked clients. `mvn clean test` from `backend/` is the gate. JaCoCo line coverage must be at least 0.80. The client has no coverage percentage.

## 3. How one order is fulfilled

```mermaid
flowchart TD
  submit[Place order] --> post[POST /api/v1/orders]
  post -->|400 or 409| problem[Show problem detail]
  post -->|202 PENDING| accepted[Order accepted]
  accepted --> poll[GET /api/v1/orders/orderId every 2 seconds]
  poll --> terminal{Terminal status?}
  terminal -->|no| poll
  terminal -->|yes| stop[Leave the last status word]
```

After the **202**, the relay and the consumer move the order:

| Incoming event | Success | Failure |
| --- | --- | --- |
| `OrderCreated` | `RESERVED` and `InventoryReserved` | `FAILED` when stock is short or the stock item is absent |
| `InventoryReserved` | `PAID` and `PaymentCaptured` | `FAILED`, restore stock, and `InventoryReleaseRequested` on decline |
| `PaymentCaptured` | `FULFILLING` and `ShipmentConfirmed` | — |
| `ShipmentConfirmed` | `COMPLETED` and a terminal SNS outbox row | — |
| `InventoryReleaseRequested` | Inbox only. Stock is unchanged. | — |

Terminal statuses are `COMPLETED`, `REFUNDED`, `FAILED`, and `CANCELLED`. `FAILED` and `CANCELLED` mean no money was captured. After `PAID`, a reversal is `REFUNDING` then `REFUNDED`. v1 has no HTTP cancel, so the page does not produce `CANCELLED`.

Profile `local` seeds `STOCK#SKU-1` with quantity 10. The default profile does not seed stock. An absent stock item is short stock.

| HTTP result | What the page shows |
| --- | --- |
| Create **202** | `Order accepted`, then the status card with the status word and the `orderId`. |
| Create **400** or **409** | The problem `detail`. The status card stays hidden. |
| Read **200** | The current status word. Polling stops on a terminal status. |
| Read **404** | The problem `detail`. Polling stops. |
| Backend down | The browser error from `fetch`. |

A problem body is `application/problem+json` with `type`, `title`, `status`, and `detail`. The body must not contain the SSM parameter value named by `PAYMENT_API_KEY_PARAMETER`.

### Where the pieces sit

Local loop:

```mermaid
flowchart LR
  page[Vite page] --> proxy[Vite proxy]
  proxy --> api[orders backend :8080]
  api --> memory[In-memory DynamoDB SQS SNS SSM]
```

AWS shape:

```mermaid
flowchart LR
  browser[Browser] --> nginx[nginx on the instance]
  nginx --> api[orders backend :8080]
  api --> ddb[(DynamoDB orders)]
  api --> sqs[SQS orders.fifo]
  api --> sns[SNS order-status]
  api --> ssm[SSM SecureString]
```

The default profile reads `ORDER_TABLE_NAME`, `ORDER_QUEUE_URL`, `ORDER_STATUS_TOPIC_ARN`, `PAYMENT_API_KEY_PARAMETER`, and `AWS_REGION`. Credentials come from the default provider chain. Do not copy the parameter value into notes, tickets, or the audit log.

## 4. User manual

### 4.1 Before you open the page

Follow `README.md` for the start commands. In short, for the local loop:

1. From `backend/`, start the service with `mvn spring-boot:run -Dspring-boot.run.profiles=local`.
2. From `frontend/`, run `npm install` once if `node_modules` is missing, then `npm run dev`.
3. Open the Vite URL. The dev server proxies `/api` and `/actuator` to `http://localhost:8080`.
4. Local Swagger UI is `http://localhost:8080/swagger-ui.html`.

Stop the backend and the Vite process with Ctrl+C in their terminals.

The local profile does not call AWS. The default profile needs the five environment variables and a real table, queue, and topic. The application does not create those resources.

### 4.2 How the screen is organized

One column, max **40rem**, on a paper background. No login wall. No photograph.

1. Header: wordmark `Orders`, and the line `Place an order. Status updates on its own.`
2. Form card: `Customer ID`, `Currency` (three letters, default `USD`), and one or more lines of `SKU`, `Quantity`, and `Unit price`. **Add line** adds another line. **Place order** submits.
3. A problem line, only when create fails.
4. After **202**: `Order accepted`, then the status card with the status word and the `orderId`.

`COMPLETED` and `REFUNDED` use the success color. `FAILED` and `CANCELLED` use the danger color. The other statuses use ink. The page does not invent a progress percent.

### 4.3 Placing an order

1. Fill `Customer ID` and `Currency`.
2. Fill at least one line. On profile `local`, sku `SKU-1`, quantity `1`, unit price `10.50` is the happy path.
3. Press **Place order**.
4. The page sends `POST /api/v1/orders` with `Idempotency-Key`.
5. On **202**, the page shows `Order accepted` and starts polling.

A second click before the response reuses the same key. After **202**, the key is cleared, so the next submit is a new order.

### 4.4 Watching status

1. After **202**, the page calls `GET /api/v1/orders/{orderId}` about every 2 seconds.
2. The status card shows the current word.
3. Polling stops on `COMPLETED`, `REFUNDED`, `FAILED`, or `CANCELLED`. The last word stays on screen.

On profile `local`, `SKU-1` reaches `COMPLETED`. `SKU-MISSING` reaches `FAILED`.

### 4.5 When the page looks stuck

| What you see | What to do |
| --- | --- |
| The form submits and nothing is accepted | Confirm the backend is listening on port 8080, then submit again. |
| `Idempotency-Key is required` | The create call must send that header. The page sends it. A manual Swagger call must fill it. |
| A **409** detail | Use a new submit after the previous **202**, or send the same body with the same key. A different body on a reused key is a conflict. |
| Status stays `PENDING` | The relay and consumer must be running. Profile `local` starts them. A hosted process must be up, and the queue must exist. |
| `SKU-1` ends `FAILED` on profile `local` | The local seed is `STOCK#SKU-1` quantity 10. Restart the backend on profile `local`. |
| `SKU-1` ends `FAILED` on the default profile | The default profile does not seed stock. Insert `STOCK#SKU-1` before placing that sku. |
| Swagger UI says it failed to load remote configuration | `GET /v3/api-docs/swagger-config` must return **200**. That path is on the legal-path list. |
| Port 8080 already in use | Stop the backend that is already listening, then start one process. |
| The hosted page is opened over HTTP and Place order does nothing | The client falls back to `crypto.getRandomValues` when `crypto.randomUUID` is missing. Hard-refresh so the browser loads the current script. |

## 5. What this version does not do

- No login, no accounts, and no Spring Security.
- No cancel button and no `POST /api/v1/orders/{orderId}/cancel`.
- No payment form, no carrier call, and no payment HTTP client.
- No Secrets Manager, ElastiCache, RDS, or Kafka.
- No static AWS access key in the repository.
- No CORS filter. The client uses relative URLs.
- No second page, no dashboard charts, and no progress percent.
- No live AWS calls in `mvn clean test` or in a normal `npm test`.
- The default profile does not seed stock. Tests and profile `local` insert simulation rows.

Paths and fields: `specs/contracts/openapi.yaml`. Page behavior: `specs/frontend/PRD.md` and `specs/frontend/DESIGN.md`. Status words: `specs/domain/glossary.md`.
