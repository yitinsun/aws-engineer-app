# SDD summary — aws-engineer-app

Written 2026-12-26 from the specs and the build that followed them. The file map is `.assets/SDD-Structure.txt`.

This report does not generate code.

## Contents

1. [What Spec-Driven Development meant on this project](#1-what-spec-driven-development-meant-on-this-project)
2. [Every markdown file — key points](#2-every-markdown-file--key-points)
3. [Important considerations](#3-important-considerations)
4. [Naming conventions](#4-naming-conventions-here-and-how-other-projects-name-the-same-ideas)
5. [Common issues and what to do](#5-common-issues-and-what-to-do)
6. [Short reading order](#6-short-reading-order)

## 1. What Spec-Driven Development meant on this project

Spec-Driven Development (SDD) here means `.assets/SDD-Structure.txt` plus the markdown under `specs/` are the source of behavior. Code is a later reading of those files. An agent does not invent a path, a status code, a DynamoDB key prefix, a Maven dependency, or a coverage number that the specs do not already name.

The experience of this repo split SDD into four kinds of document:

| Kind | Where | Role |
| --- | --- | --- |
| Generator specs | `specs/greenfield/` and `specs/frontend/` | These files are allowed to cause code, at their gates. |
| Change playbooks | `specs/brownfield/` | One signed playbook per change after Gate 4. |
| Evaluation indexes | `specs/scenarios/` | They record what should be true. They do not create tasks or code. |
| Agent controls | `AGENTS.md`, `INSTRUCTIONS.md`, `ORCHESTRATION_MANIFEST.md`, `.cursor/rules/*.mdc`, `.cursor/skills/order-fulfillment-sdlc/SKILL.md` | These tell the agent when to stop. They are not the product. |

The design notes `.notes/Order-Fulfillment-Service.md` and `.notes/AWS-SB-pro.md` supplied the domain and the AWS Free Tier shape. Where they disagree with the specs, the specs win. `specs/scenarios/03-ambiguous.md` is the v1 pick for the phrases that had more than one implementation.

### What worked

- Gate 2 is a file. `GATE2_APPROVAL.txt` contains `[APPROVED: yitin]`. Repairing the implementation so it matches the current contract does not need a new signature. A new path, a DynamoDB key change after Gate 2, or a dependency absent from the signed stack still waits for a human line. Do not invent that signature.
- Product, design, stack, tests, the OpenAPI contract, and the closed choices were separate files. Paths and status codes exist in both `specs/greenfield/PRD.md` and `specs/contracts/openapi.yaml`, and they match.
- The build stayed the ordered pipeline: accept with **202**, write the outbox in the same DynamoDB transaction, relay to SQS FIFO, consume with an inbox, publish terminal statuses to SNS. Tests use in-memory or mocked clients. They do not call AWS.
- The latest measured backend run recorded in `SDLC_AUDIT_LOG.json` is `mvn clean test` from `backend/`: 31 tests, 0 failures. `backend/target/site/jacoco/jacoco.csv` currently sums to 743 lines covered and 79 missed, ratio 0.9039. `SDLC_METRICS.json` stores `jacoco_line_ratio` 0.9039. The client plan has no coverage percentage, so none was invented.
- `stage1_epoch_ms` is still null, so end-to-end latency stays null.
- The React page speaks only the OpenAPI operations. It sends `Idempotency-Key`, shows `Order accepted` on **202**, and polls until a terminal status.

### Tendency

SDD in this form tends toward small, named artifacts and hard stops.

- One behavior, one file role. A design note that mentions Secrets Manager, a public cancel route, a live payment provider, or a carrier stays context until `03-ambiguous.md` picks the other option.
- High-impact moves (a DynamoDB key change after Gate 2, a `pom` dependency outside the signed stack, lowering the 80% bar) wait for a human signature.
- Ambiguity is a written pick: payment timeout retries, no cancel route, SSM SecureString instead of Secrets Manager, in-process payment and shipment simulators, and stock seeded only in tests and profile `local`.
- The agent is governed by files it must re-read (`AGENTS.md`, rules), not by chat memory.
- The risk that grows with SDD is drift. Scenario Outputs and some notes still carry older package names or older test counts. Specs win. Measured files win over a stale Outputs line.

### Technology the specs actually bound

**Backend.** Java 21 in `backend/pom.xml` (specs allow 21 or 25), Spring Boot parent 4.2.0, Maven from `backend/`, artifact `orders`, groupId `com.yitinsun`, package `com.yitinsun.orders`. Jackson 3. JaCoCo 0.8.13, line coverage at least 0.80. Greenfield allow-list: `spring-boot-starter-web`, `spring-boot-starter-actuator`, `spring-boot-starter-validation`, `spring-boot-starter-test`, `software.amazon.awssdk:dynamodb`, `sqs`, `sns`, `ssm`, and the JaCoCo plugin. AWS SDK BOM is pinned at 2.61.0. Brownfield playbook 01 added `org.springdoc:springdoc-openapi-starter-webmvc-ui` 3.3.0 after a human signature. No Secrets Manager SDK, ElastiCache, RDS, Kafka, Resilience4j, Spring Security, Lombok, jsoup, or a checked-in access key.

**Data and messaging.** One DynamoDB table, name from `ORDER_TABLE_NAME`. Keys `pk` and `sk`. Queue URL from `ORDER_QUEUE_URL` (`orders.fifo`). Dead-letter queue `orders-dlq.fifo`. Topic ARN from `ORDER_STATUS_TOPIC_ARN` (`order-status`). The application does not create the queues. Payment key is the SSM SecureString named by `PAYMENT_API_KEY_PARAMETER`.

**Contract.** `specs/contracts/openapi.yaml` matches the PRD. Create is `POST /api/v1/orders` with header `Idempotency-Key`, **202** or problem. Read is `GET /api/v1/orders/{orderId}`, **200** or **404**. Validation is **400**. Idempotency conflict is **409**. Health is `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness`. Signed Swagger paths are `/v3/api-docs`, `/v3/api-docs/swagger-config`, `/swagger-ui.html`, and `/swagger-ui/**`. Any other path is **404**.

**Frontend.** Node is not a backend dependency. Node.js 24, React 19.3.1, TypeScript 5.9.3, Vite 6.4.6, Vitest. The client calls relative URLs. Vite proxies `/api` and `/actuator` to `http://localhost:8080`. No router, no UI kit, and no coverage percentage.

**Evidence files (not markdown).** `GATE2_APPROVAL.txt`, `SDLC_AUDIT_LOG.json`, `SDLC_METRICS.json`, `backend/target/site/jacoco/jacoco.csv`.

## 2. Every markdown file — key points

### Root

#### `README.md`

How to run the lab: profile `local` from `backend/`, then `npm run dev` from `frontend/`. Place sku `SKU-1` to reach `COMPLETED`. The default profile needs the five environment variables. Tests: `mvn clean test` and `npm test`.

**Consideration.** The previous README named Spring Boot 3.3.x. The current file names Boot 4.2.0. Do not put the SSM parameter value in the README.

#### `AGENTS.md`

The halt document the agent reads first. Lists which spec has which role. Gate 2 lock. Stage order. Tests from `backend/` with no live AWS, three retries, then stop. Secrets are named and not copied. Out of backend v1: Secrets Manager, ElastiCache, RDS, Kafka, a static access key, a public cancel route, rate-limit items, and any HTTP path not named in `PRD.md`. The React client is a later pass and does not change the OpenAPI contract.

**Consideration.** A new path or a new DynamoDB prefix is still a stop. This summary does not authorize them.

### `.assets/`

#### `SDD-Structure.txt`

The file map. Specs win when a design note disagrees. Package is `com.yitinsun.orders`.

**Consideration.** A new brochure belongs on this map so the next agent can find it. A brochure does not generate code.

#### `backend-frontend.txt`

The class and file map for `backend/` and `frontend/`. Package `com.yitinsun.orders`. Maven groupId `com.yitinsun`.

**Consideration.** Keep this map aligned with the trees. It is a map, not a second contract.

#### `AWS-Engineer-App-Guidelines.md`

Brochure for the person on the page: why the order page exists, the ten design principles, the fulfillment diagram, and the page manual. It does not add paths. Start steps are repeated in short form. The SSM parameter is named and its value is not copied.

**Consideration.** If a path, a status word, or a form label changes, edit the contract or the frontend PRD first, then this brochure. Do not let the brochure become a second contract.

#### `SDD-Summary-Report.md`

This file. It judges the tree. It does not generate code.

**Consideration.** Update it when a signed playbook changes the stack. Do not paste a new coverage ratio here until `mvn clean test` has produced it.

### `.notes/`

#### `Order-Fulfillment-Service.md`

The long design note for the order service: stateless process, one DynamoDB table, SQS FIFO outbox, SNS on terminal status, Actuator probes, and SSM for the payment key.

**Consideration.** Section 4 still draws package `com.example.orders`. The signed package is `com.yitinsun.orders`. Specs and `.assets/backend-frontend.txt` win.

#### `AWS-SB-pro.md`

The AWS Free Tier and Spring Boot deployment note. Always Free allowances, credit-based plans for newer accounts, EC2 versus containers, and teardown.

**Consideration.** This note is an input. It does not grant credits. An EC2 instance, its disk, and a public IPv4 address are billed while they run. Do not copy account secrets from a console session into this summary.

### `specs/greenfield/`

These files generate the first backend.

#### `PRD.md`

`POST /api/v1/orders` returns **202** `PENDING`. `GET /api/v1/orders/{orderId}` returns the current status. Idempotency, problem bodies, and the three health paths are named. Payment and shipment are simulators. Profile `local` seeds `STOCK#SKU-1` quantity 10.

**Consideration.** A public cancel route, Secrets Manager, rate-limit items, ElastiCache, RDS, Kafka, and treating the React client as part of this backend PRD stay out until a new signed playbook names them.

#### `SYSTEM_DESIGN.md`

One table. Create is three conditional puts. The consumer transaction puts the inbox item, updates status and version, and writes the next outbox row. Stock reserve uses `quantity >= :requested`. The relay claims, publishes, then deletes. Terminal rows go to SNS. Liveness does not call DynamoDB or SQS.

**Consideration.** Do not add a second table or a new `pk` prefix. The consumer status update must alias the DynamoDB reserved word `status`.

#### `TECH_STACK.md`

The greenfield allow-list and the running YAML. Java 21 or 25, Boot 4.2.x, Jackson 3, virtual threads, graceful shutdown of 30 seconds. Profile `local` uses fixed local names and the non-secret SSM stand-in `local-unused`.

**Consideration.** This file still lists springdoc as out of greenfield v1. That was true for the first build. Playbook 01 later added springdoc 3.3.0 with a signature. Do not treat the greenfield exclusion as a ban on the signed brownfield library.

#### `TESTING_PLAN.md`

`mvn clean test` from `backend/`. Zero failures, no `@Disabled` or `@Ignore`, JaCoCo line coverage at least 0.80. Mandatory classes: `OrderStateMachineTest`, `OrderCreationTxTest`, `OrderEventConsumerTest`, `OrderLocalFlowTest`, `SimulatedPaymentClientTest`. Local UI steps use profile `local` and sku `SKU-1` or `SKU-MISSING`.

**Consideration.** Do not delete a row from this file to make a live AWS call easier. `OrderLocalFlowTest` also checks an unknown path and `/v3/api-docs/swagger-config`.

#### `INSTRUCTIONS.md`

Read the manifest. Keep the PRD and `openapi.yaml` on the same paths and status codes. Do not invent a Gate 2 signature. Append `SDLC_AUDIT_LOG.json` when behavior changes. Update metrics only from a real JaCoCo CSV. Never store the payment key value.

**Consideration.** Do not rewrite `SDLC_AUDIT_LOG.json` with a tool that reorders history. Append.

#### `ORCHESTRATION_MANIFEST.md`

Order: specs agree, Gate 2, Stage 3A/3B/3C together, then `mvn clean test` is green, then observability. High-impact stops match `AGENTS.md`. Brownfield playbooks start only after Gate 4, one at a time.

**Consideration.** `stage1_epoch_ms` is still null. Do not invent end-to-end latency.

### `specs/domain/`

#### `glossary.md`

Order, idempotency key, request hash, outbox, inbox, relay, stock, capture, and the nine statuses. Terminal statuses are `COMPLETED`, `REFUNDED`, `FAILED`, and `CANCELLED`.

**Consideration.** `CANCELLED` is in the glossary and the state machine. There is no HTTP route for it in v1.

### `specs/contracts/`

#### `openapi.yaml`

The wire contract. Same paths and fields as the PRD. `Idempotency-Key` is 1..128 characters, alphanumeric plus `+ = , . @ - _`. `unitPrice` is a decimal string with up to four fraction digits. `orderId` is a UUID. Problem bodies follow RFC 9457. Swagger UI is a brownfield playbook, not this contract.

**Consideration.** Adding a path or a status code is a re-plan, not a client convenience. Matching the current contract is allowed without a new signature.

### `specs/brownfield/`

One playbook per change, after Gate 4.

#### `01-add-swagger.md`

Adds springdoc 3.3.0. After enablement: `/swagger-ui.html` and `/v3/api-docs`. Hide actuator paths from the UI. Do not document a cancel route.

**Consideration.** Adding this dependency was high impact and needed a signature. Scenario 02 records `[APPROVED: yitin]`.

#### `02-legal-paths.md`

The process may serve only the signed table. Any other path returns **404**. The table includes `/v3/api-docs/swagger-config`.

**Consideration.** A missing swagger-config path produced Swagger UI "Failed to load remote configuration". The filter now allows that path.

#### `03-security-jsoup.md`

Do not add jsoup. Do not add Spring Security form login or HTTP basic. Confirm the default credentials chain, liveness, and that logs do not print the SSM value.

**Consideration.** The filename stays because the file map lists it. The order API has no HTML field.

#### `04-refine.md`

Rename, extra tests, log field order, and the package move from `com.example.orders` to `com.yitinsun.orders`. Maven groupId is `com.yitinsun`. No new API, no new prefix, no new dependency.

**Consideration.** HTTP paths, status codes, DynamoDB prefixes, queue and topic names, and `application.yml` placeholders stay as specified.

### `specs/scenarios/`

Evaluation indexes. They do not generate code.

#### `01-greenfield.md`

The from-scratch path. Outputs still record the 2026-12-17 run: 29 tests, 718 covered, 76 missed, ratio 0.904.

**Consideration.** That Outputs line is older than the current `jacoco.csv` sum of 743 covered and 79 missed. Do not paste a later ratio over scenario 01 unless a new measured run is recorded there from a real command. Do not invent coverage.

#### `02-brownfield.md`

Records the four signed playbooks and the swagger-config repair. Its exit check still quotes 30 tests and ratio 0.8975 from 2026-12-17.

**Consideration.** Later repairs added tests. The current CSV is the 743 / 79 measurement. Do not treat the older Outputs line as the current gate result.

#### `03-ambiguous.md`

Written picks: payment timeout retries and does not mark `FAILED`; no cancel route; SSM SecureString only; in-process payment and shipment simulators; default profile does not seed stock; profile `local` seeds `STOCK#SKU-1` quantity 10.

**Consideration.** An option table without a v1 pick will be implemented as whichever option the agent prefers. This file has a pick.

### `specs/frontend/`

#### `specs/frontend/PRD.md`

Place an order, send `Idempotency-Key`, show `Order accepted` on **202**, poll until a terminal status. Show problem `detail` on **400** or **409**. No cancel button.

**Consideration.** The client must not add a route. A local error string is not a new JSON field.

#### `DESIGN.md`

One column, max 40rem, paper and ink, one brass action. Status card hidden until the first **202**. Fraunces and Source Sans 3. No photographs and no dashboard charts.

**Consideration.** A second page or a progress percent breaks this file even if the posts still work.

#### `specs/frontend/TECH_STACK.md`

Node.js 24, React 19, TypeScript 5.9, Vite 6, Vitest and Testing Library. Allow-list is React, the two font packages, and the named dev tools. Vite proxies `/api` and `/actuator` to `http://localhost:8080`.

**Consideration.** Do not add a UI kit, a router, or a CORS filter on the backend. Exact pins live in `frontend/package.json`.

#### `specs/frontend/TESTING_PLAN.md`

`npm test` from `frontend/`. Fake `fetch`. No coverage percentage. Integration tests skip unless `ORDER_API_BASE` is set. Do not point that variable at an AWS host.

**Consideration.** Do not invent a frontend coverage gate to mirror JaCoCo.

### `.cursor/rules/`

Markdown with YAML frontmatter. The extension is `.mdc`.

#### `00-lifecycle.mdc`

`alwaysApply`. Short form of `AGENTS.md`: Gate 2, stage order, three retries, no invented coverage, no secrets in lineage. The client does not change the OpenAPI contract.

**Consideration.** This file is in force on every chat. A brochure cannot quietly add a path.

#### `10-backend-java.mdc`

Applies to `backend/**`. Restates Boot 4.2, package `com.yitinsun.orders`, the five key prefixes, **202** / **409** / **404**, and the test gate.

**Consideration.** This rule still says do not add springdoc. That sentence is the greenfield rule. Playbook 01 later signed springdoc. A frontend edit does not load this contract.

#### `20-frontend-react.mdc`

Applies to frontend TypeScript. Only the two OpenAPI operations. Vite proxy. Show problem `detail`. Poll until terminal. Success line is `Order accepted`.

**Consideration.** The rule is a pointer. Versions and layout live in the frontend specs.

### Skill

#### `.cursor/skills/order-fulfillment-sdlc/SKILL.md`

Opt-in checklist (`disable-model-invocation`). When attached, the agent re-reads `AGENTS.md`, the greenfield instructions, and the manifest, then obeys Gate 2. The skill does not generate `frontend/src/**`.

**Consideration.** The skill is not a second product spec. If it and `PRD.md` diverge, `PRD.md` wins and the skill should be corrected.

## 3. Important considerations

1. Separate files that generate code from files that only judge it.
2. Put the human gate in a file the agent can read, with the line `[APPROVED: …]`, before a contract change or an unlisted dependency. The current Gate 2 line is `[APPROVED: yitin]`. Do not invent another.
3. One public contract. The page does not invent a path, and a brochure does not add one.
4. Name dependencies. An unlisted library is a stop, except a signed brownfield playbook.
5. Record ambiguous phrases as a pick. Do not emit a cancel route, Secrets Manager, or a live payment client "for later."
6. Copy measurements. Do not estimate coverage. The current `jacoco.csv` sum is 743 covered and 79 missed, ratio 0.9039. Scenario 01 and scenario 02 still quote earlier runs.
7. Keep secrets in the property placeholder. Lineage names `PAYMENT_API_KEY_PARAMETER`. It does not copy the value.
8. Keep agent instructions shorter than the product spec, and point at it.
9. When `PRD.md` or `SYSTEM_DESIGN.md` changes mid-run, go back to the first stage in the manifest.
10. Accept with **202**, then fulfill on the queue. The page polls. It does not drive inventory or payment.
11. Alias DynamoDB reserved words in condition and update expressions. `status` is reserved.
12. Run Maven from `backend/`. There is no root aggregator `pom.xml`.
13. Profile `local` is the laptop loop. The default profile needs AWS resources and does not seed stock.
14. Tests must not call a live AWS account. Do not point `ORDER_API_BASE` at an AWS host.

## 4. Naming conventions here, and how other projects name the same ideas

This repo uses role names in `ALL_CAPS` for the first build. Brownfield files are numbered kebab-case names because they are a sequence of signed changes.

| File | What it holds |
| --- | --- |
| `PRD.md` | What create, read, fulfillment, errors, and health do |
| `SYSTEM_DESIGN.md` | Table keys, transactions, status machine, SQS, SNS, simulators |
| `TECH_STACK.md` | Versions and the dependency allow-list |
| `TESTING_PLAN.md` | Cases and the command |
| `INSTRUCTIONS.md` | How the agent logs and what it must not do |
| `ORCHESTRATION_MANIFEST.md` | Order and high-impact stops |
| `DESIGN.md` | Visual spec for the one page |
| `glossary.md` | Shared language |
| `openapi.yaml` | Paths, JSON fields, and status codes |
| `01-add-swagger.md` | Signed springdoc playbook |
| `02-legal-paths.md` | Signed path allow-list |
| `03-security-jsoup.md` | Signed refusal of jsoup and Spring Security |
| `04-refine.md` | Package and groupId rename |
| `01-greenfield.md` | The scenario, not a task list |
| `03-ambiguous.md` | Options, the v1 pick, and the halt |
| `00-lifecycle.mdc` | The agent rule that loads on every chat |
| `AGENTS.md` | Entry point at the repo root |
| `SKILL.md` | Entry point inside one skill folder |
| `SDD-Structure.txt` | The control tree. It wins until a human edits it |

Variations used by other documentation practices. These are naming habits, not a requirement to rename this repo.

### GitHub Spec Kit

`specs/<feature>/spec.md`, `plan.md`, `tasks.md`, sometimes `constitution.md`. This repo splits that trio into `PRD`, `SYSTEM_DESIGN`, `TECH_STACK`, and the manifest. It does not keep a `tasks.md`. A playbook is the closest thing to a task, and it still needs a signature before a contract change.

### AWS Kiro-style specs

`.kiro/specs/<feature>/requirements.md`, `design.md`, `tasks.md`. `requirements.md` corresponds to `PRD.md`. `design.md` folds together what this repo keeps apart as `SYSTEM_DESIGN.md` and `TECH_STACK.md`.

### BMAD and similar agile agent kits

`prd.md`, `architecture.md`, and one file per user story. Names are lowercase. This repo uses numbered brownfield playbooks instead of a story file.

### arc42

Numbered sections in one book, from goals through glossary. This repo numbers the greenfield scenario. Quality goals live in the PRD and the manifest. There is no latency number. The control is the outbox, the inbox, and the legal status table.

### Architecture Decision Records

`docs/adr/0001-short-title.md`. Each file is one decision. This repo's `03-ambiguous.md` is the decision log. `GATE2_APPROVAL.txt` is a signature, not an ADR.

### Diátaxis

Tutorials, how-to, reference, explanation. `README.md` is the how-to for the two processes. `AWS-Engineer-App-Guidelines.md` is the how-to for the page. `TECH_STACK.md` and `openapi.yaml` are reference. `SYSTEM_DESIGN.md` is explanation plus reference. There is no tutorial folder.

### C4

Context, container, component, code. The container picture is `SYSTEM_DESIGN.md` plus the local ports: the Vite page, the service on 8080, and the AWS services named by environment variables. A hosted instance adds nginx on port 80 in front of the jar on 8080.

### Contract-first HTTP

The path list is the spec and a long design note is optional. This repo is dual: `PRD.md` and `openapi.yaml` must match. DynamoDB conditions, outbox claim, and inbox duplicates do not fit a JSON schema cleanly, which is why `SYSTEM_DESIGN.md` exists.

### Agent entrypoints

`AGENTS.md` at the root and `SKILL.md` in `.cursor/skills/order-fulfillment-sdlc/`. Cursor rules use `.mdc` and YAML frontmatter (`description`, `globs`, `alwaysApply`). `.md` is for humans and generators. `.mdc` is for the editor to load on a glob.

### What to keep stable in this repo

Do not rename `PRD.md` or `openapi.yaml` without a re-plan. The gates cite these paths. A new product playbook should be the next number and a kebab-case verb phrase, and it needs a human signature before a contract change. A new decision that is not a task belongs in `specs/scenarios/`, not in a new `tasks.md`.

## 5. Common issues and what to do

| Issue | What to do |
| --- | --- |
| The agent starts changing paths or key prefixes before anyone has approved the design. | Refuse until `GATE2_APPROVAL.txt` has a line `[APPROVED: …]`. The current line is `[APPROVED: yitin]`. Matching the current contract is allowed. Do not invent a new signature. |
| A new library is small and not on the allow-list. | Stop. Do not add the dependency first. springdoc was added only after playbook 01 was signed. |
| Someone asks for a cancel route, Secrets Manager, RDS, Kafka, Spring Security, jsoup, or a static access key. | Record the refusal. The v1 pick is no cancel route, SSM SecureString, and the default credentials chain. |
| Scenario Outputs quote a coverage ratio that JaCoCo did not produce. | Copy the line counts from `backend/target/site/jacoco/jacoco.csv` after `mvn clean test`. The current CSV sum is 743 covered and 79 missed. If the csv is missing, run the tests. Do not invent the ratio. |
| The audit log contains the payment key or a credential-bearing URL. | Redact the value. Name `PAYMENT_API_KEY_PARAMETER` only. Append a note that does not repeat the value. |
| Rewriting `SDLC_AUDIT_LOG.json` reorders keys. | Append with a precise edit before the closing bracket. |
| `mvn clean test` fails. | Fix the code. Do not add `@Disabled` or `@Ignore`. Stop after three failed repairs. Do not lower the 0.80 bar. |
| `mvn spring-boot:run` cannot find the project. | Run it from `backend/`. There is no root aggregator pom. |
| The default profile starts and then fails on missing settings. | Set `ORDER_TABLE_NAME`, `ORDER_QUEUE_URL`, `ORDER_STATUS_TOPIC_ARN`, `PAYMENT_API_KEY_PARAMETER`, and `AWS_REGION`. Do not print the parameter value. |
| An order stays `PENDING` on AWS. | Read the consumer log. A DynamoDB `ValidationException` on the reserved word `status` means the update expression needs the `#status` alias. |
| Messages sit in `orders-dlq.fifo`. | Fix the handler, then redrive. The inbox makes a second apply of the same `eventId` a no-op. |
| `SKU-1` ends `FAILED` on profile `local`. | Profile `local` seeds `STOCK#SKU-1` quantity 10. Confirm the process was started with that profile. |
| `SKU-1` ends `FAILED` on the default profile. | The default profile does not seed stock. Insert the stock item first. |
| Swagger UI says it failed to load remote configuration. | Allow `GET /v3/api-docs/swagger-config`. A 404 on that path produces that message. |
| Place order on an HTTP hosted page does nothing. | `crypto.randomUUID` is missing outside a secure context. The client falls back to `crypto.getRandomValues`. Hard-refresh the script. |
| Port 8080 is already in use. | A previous backend is still listening. Stop that process before starting another. |
| The page cannot call the API in local Vite. | Keep the Vite proxy for `/api` and `/actuator`. Do not add a CORS filter as a substitute. |
| Two specs disagree on a path or a JSON field. | Re-plan if `PRD.md` or `SYSTEM_DESIGN.md` changed. Otherwise treat `openapi.yaml` and the PRD as the contract and fix the drift before more code. |
| A note still names `com.example.orders`. | Follow `com.yitinsun.orders`. Update the note in a documentation edit so the next agent does not revive the old package. |
| Greenfield `TECH_STACK.md` says springdoc is out of v1, and the running app serves Swagger UI. | Greenfield v1 excluded it. Signed playbook 01 added it. Follow the signed playbook for the current tree. |

## 6. Short reading order

| If you want | Read |
| --- | --- |
| A first look | `AGENTS.md`, then `README.md`, then this file |
| How to use the page | `.assets/AWS-Engineer-App-Guidelines.md` |
| How the page is laid out | `specs/frontend/PRD.md` and `specs/frontend/DESIGN.md` |
| Why the API is shaped this way | `specs/greenfield/PRD.md` and `specs/contracts/openapi.yaml` |
| Why fulfillment is shaped this way | `specs/greenfield/SYSTEM_DESIGN.md` |
| What may be installed | `specs/greenfield/TECH_STACK.md`, `specs/brownfield/01-add-swagger.md`, and `specs/frontend/TECH_STACK.md` |
| What "done" means | The two `TESTING_PLAN.md` files and `ORCHESTRATION_MANIFEST.md` |
| What was refused | `specs/scenarios/03-ambiguous.md` |
| What the signed later changes were | `specs/brownfield/` and `specs/scenarios/02-brownfield.md` |
| What the agent must log | `specs/greenfield/INSTRUCTIONS.md` |
