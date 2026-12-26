# Scenario 01 — Greenfield

Evaluation index for the first build of the order service. This file does not generate code.

## Intent

A gated backend exists for `POST /api/v1/orders` and `GET /api/v1/orders/{orderId}`, with DynamoDB, SQS, and SNS behavior as specified. The React client is a separate pass.

## Preconditions

* `specs/greenfield/` and `specs/contracts/openapi.yaml` match.
* `GATE2_APPROVAL.txt` contains `[APPROVED: …]` before any `backend/src/**` edit.

## Outputs

Fill this section only from files and command output that exist. Leave a line blank until then.

* Gate 4 command: `mvn clean test` from `backend/` passed on 2026-12-17 (29 tests, 0 failures).
* JaCoCo line ratio (`jacoco.csv`): 718 covered, 76 missed, ratio 0.904.
* Mandatory test classes present: `OrderStateMachineTest`, `OrderCreationTxTest`, `OrderEventConsumerTest`, `OrderLocalFlowTest`, `SimulatedPaymentClientTest`.
* `application.yml` contains secret values: no. Placeholders only. Profile `local` uses the fixed name `local-payment-parameter`.

Do not write a payment key, token, or account id here.
