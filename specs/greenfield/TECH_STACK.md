# Tech stack: backend v1

Module root: `backend/`. React is specified only under `specs/frontend/` and is not a backend dependency.

## Language and framework

| Item | Choice |
| --- | --- |
| Java | 21 or 25 |
| Spring Boot | 4.2.x parent |
| Maven | 3.9+ |
| JSON | Jackson 3 (`tools.jackson.databind.json.JsonMapper`), customized with `JsonMapperBuilderCustomizer` |
| Packaging | Jar started from `backend/` |

## Dependencies allowed in `backend/pom.xml`

* `spring-boot-starter-web`
* `spring-boot-starter-actuator`
* `spring-boot-starter-validation`
* `spring-boot-starter-test` (test scope)
* `software.amazon.awssdk:dynamodb`
* `software.amazon.awssdk:sqs`
* `software.amazon.awssdk:sns`
* `software.amazon.awssdk:ssm`
* JaCoCo Maven plugin, line coverage minimum **0.80**

AWS SDK version is the current 2.x line aligned with the BOM the Boot parent does not manage. Pin one 2.x version in `pom.xml` at Gate 2 and do not float it later without a signature.

## Explicitly not in v1

Secrets Manager SDK, ElastiCache, RDS drivers, Kafka clients, springdoc, Resilience4j, Spring Security, Lombok, a payment HTTP client, and a checked-in AWS access key. `PaymentClient` and shipment confirmation are in-process simulators (`SYSTEM_DESIGN.md`). The payment circuit breaker is the small in-process breaker in `PaymentClient`, not a new library.

## Runtime flags

* `spring.threads.virtual.enabled=true`
* `spring.main.keep-alive=true`
* `server.shutdown=graceful`
* `spring.lifecycle.timeout-per-shutdown-phase=30s`
* Structured JSON logs on the console (`logging.structured.format.console=ecs`)

## Tests

JUnit 5 via `spring-boot-starter-test`. DynamoDB, SQS, SNS, and SSM are in-memory. Gate 4 does not require network access to AWS, Docker, LocalStack, or Testcontainers. Those tools are not v1 dependencies.

## Local process

The default profile reads `ORDER_TABLE_NAME`, `ORDER_QUEUE_URL`, `ORDER_STATUS_TOPIC_ARN`, `PAYMENT_API_KEY_PARAMETER`, and `AWS_REGION` from the environment. Credentials come from the default provider chain (the EC2 or ECS task role in AWS).

Profile `local` does not use that chain. It wires in-memory clients, seeds `STOCK#SKU-1` with quantity 10, and polls the relay and consumer about once a second. Names in `application-local.yml` are fixed local strings (`orders`, `http://local/orders.fifo`, `arn:local:order-status`, `local-payment-parameter`). The SSM stand-in returns the non-secret value `local-unused`. The payment simulator does not send it. Do not put a real key in that file.
