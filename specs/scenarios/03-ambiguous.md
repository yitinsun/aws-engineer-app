# Ambiguous requirements — decisions

Intent: a few phrases in the source note have more than one implementation. This file records the options, the v1 pick, and the risk. It does not assign implementation tasks. A new public API or a new DynamoDB key prefix stays halted until a human signature.

Lifecycle: `REQUIREMENTS` / `REPLAN` → append `SDLC_AUDIT_LOG.json`.

---

## Payment timeout versus decline

**Vague phrase:** payment “failure” covers both a timeout and a decline.

| Option | Risk |
| --- | --- |
| A. Any failure writes `FAILED` and restores stock | A timeout can mark the order failed while the provider captured money |
| B. Decline writes `FAILED` and restores stock. Transport timeout leaves the message for SQS retry | A later capture must use the same `orderId` idempotency key |
| C. New status `PAYMENT_UNKNOWN` | Schema and API change |

**v1 pick: B.** `PaymentClient` treats a decline as a business result. A timeout or an open circuit is a transport failure: the SQS message stays, visibility backoff applies, and the provider key remains `orderId`.

---

## Customer cancel

**Vague phrase:** the state machine allows `CANCELLED` and `REFUNDING`, and the note describes customer cancel.

**v1 pick:** no `POST` cancel route and no cancel button. The enum still lists the transitions so a later playbook can emit those events. Adding the route is a re-plan (`ORCHESTRATION_MANIFEST.md`).

---

## Secrets Manager

**Vague phrase:** Secrets Manager is available when practicing rotation.

**v1 pick:** SSM Parameter Store SecureString only. Secrets Manager is not a `pom` dependency.

---

## Payment provider and carrier

**Vague phrase:** capture payment, then complete the order when shipment is confirmed.

**v1 pick:** both are in-process simulators. `PaymentClient` returns captured and does not call HTTP. Tests inject a decline or a transport exception. `PaymentCaptured` writes `ShipmentConfirmed`. The consumer applies that event immediately: `FULFILLING` → `COMPLETED`. There is no carrier client and no payment base URL.

`InventoryReleaseRequested` is the outbox record of a decline that already restored stock. The consumer puts the inbox item and does not restore stock again.

---

## Stock rows

**Vague phrase:** reservation updates `STOCK#<sku>`.

**v1 pick:** the default profile does not seed stock. Tests insert simulation items (`STOCK#SKU-1` quantity 10 for the happy path, quantity 0 or a missing item for `FAILED`). Profile `local` inserts only `STOCK#SKU-1` quantity 10 so the React client can complete an order on a laptop. An absent item is short stock.

---

## Orchestration runtime

**v1 pick:** Cursor agent + `specs/greenfield/ORCHESTRATION_MANIFEST.md` + `GATE2_APPROVAL.txt` + append-only `SDLC_AUDIT_LOG.json` / `SDLC_METRICS.json`. The Spring process does not call an LLM.
