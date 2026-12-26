# 01 — Swagger UI (springdoc)

Brownfield playbook. Run only after Gate 4 is green. Adding this dependency is **high impact**: it is not in `specs/greenfield/TECH_STACK.md`. Wait for a new human signature before editing `backend/pom.xml`.

Swagger publishes the HTTP API that already exists. It does not change status codes, the DynamoDB keys, or the SQS consumer. The written contract stays `specs/contracts/openapi.yaml`.

**Library:** `org.springdoc:springdoc-openapi-starter-webmvc-ui` **3.3.0** (Maven Central, 2026-12-12, Spring Boot 4.2.x line). Do not use Springfox or a 2.x starter built for Boot 3.

| Item | Value |
| --- | --- |
| Module | `backend/` |
| Spring Boot | 4.2 |
| Java | 21 or 25 |
| Root package | `com.yitinsun.orders` |
| Create | `POST /api/v1/orders` → **202** |
| Read | `GET /api/v1/orders/{orderId}` |

After enablement: `http://localhost:8080/swagger-ui.html` and `http://localhost:8080/v3/api-docs`.

Hide actuator paths from the UI. Do not document a cancel route.

## Check

From `backend/`: `mvn clean test` still passes, and `mvn -q dependency:tree` shows a single springdoc 3.x webmvc UI artifact.
