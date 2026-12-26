# Scenario 02 — Brownfield

Evaluation index for changes after Gate 4. This file does not generate code.

Playbooks, in order:

1. `specs/brownfield/01-add-swagger.md`
2. `specs/brownfield/02-legal-paths.md`
3. `specs/brownfield/03-security-jsoup.md`
4. `specs/brownfield/04-refine.md`

## Outputs

Record the playbook filename and the signature line after each one is approved and applied. Leave the list empty until then.

* Applied:
  * `specs/brownfield/01-add-swagger.md` — `[APPROVED: yitin]`. `org.springdoc:springdoc-openapi-starter-webmvc-ui` 3.3.0. `mvn dependency:tree` shows that one webmvc UI artifact. Actuator stays hidden (`springdoc.show-actuator: false`).
  * `specs/brownfield/02-legal-paths.md` — `[APPROVED: yitin]`. `LegalPathFilter` returns 404 for any path outside the signed table. `OrderLocalFlowTest.unknownPathIsNotFound` requests `GET /api/v1/unknown` and expects 404.
  * `specs/brownfield/03-security-jsoup.md` — `[APPROVED: yitin]`. jsoup and Spring Security were not added, and this playbook did not edit `backend/pom.xml`. `AwsConfig` uses `DefaultCredentialsProvider`. Liveness includes `livenessState` only. `ParameterStoreConfig` does not log the SSM value.
  * `specs/brownfield/04-refine.md` — `[APPROVED: yitin]`. Java package is `com.yitinsun.orders`. Maven `groupId` is `com.yitinsun`.
  * Swagger UI remote config: `GET /v3/api-docs/swagger-config` is allowed. `LegalPathFilter` was returning 404 for that path, which is the "Failed to load remote configuration" error.
  * Exit check: `mvn clean test` from `backend/` on 2026-12-17 passed. 30 tests, 0 failures, 0 skipped. JaCoCo line totals from `jacoco.csv`: 744 covered, 85 missed, ratio 744/829 = 0.8975. No `@Disabled` or `@Ignore`. No live AWS.
