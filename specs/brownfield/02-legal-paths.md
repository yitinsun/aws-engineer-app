# 02 — Legal HTTP paths

Brownfield playbook. Run only after Gate 4 is green, and only after `01-add-swagger.md` if that playbook was signed. This playbook adds no dependency.

The process may serve only:

| Method | Path | Role |
| --- | --- | --- |
| `POST` | `/api/v1/orders` | Create, **202** or problem |
| `GET` | `/api/v1/orders/{orderId}` | Read |
| `GET` | `/actuator/health` | Aggregate health |
| `GET` | `/actuator/health/liveness` | Process only |
| `GET` | `/actuator/health/readiness` | Process plus DynamoDB and SQS |
| `GET` | `/v3/api-docs`, `/v3/api-docs/swagger-config`, `/swagger-ui.html`, `/swagger-ui/**` | Only when playbook 01 is signed |

Any other path returns **404**. Do not add `/api/v1/orders/{orderId}/cancel`. Do not expose actuator env or heap dumps.

A test in `backend/` requests one unknown path and expects **404**. `mvn clean test` stays the gate.
