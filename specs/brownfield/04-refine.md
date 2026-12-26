# 04 — Refine

Brownfield playbook. Run only after Gate 4 is green, and after any earlier signed playbook in this folder.

Allowed without a new API or a new DynamoDB prefix:

* Rename a private method.
* Add a test above the mandatory matrix in `TESTING_PLAN.md`.
* Adjust log field order. Keep `orderId` and `eventId` off metric dimensions.
* Move the Java package from `com.example.orders` to `com.yitinsun.orders`, as specified below.

Not allowed here:

* A cancel route.
* A change to **202** / **409** / **404**.
* A new `pom` dependency.
* A new `pk` prefix.

`mvn clean test` from `backend/` is still the exit check. Record the result in `specs/scenarios/02-brownfield.md` only after the command has run.

## Package rename

Move every main and test type from `com.example.orders` to `com.yitinsun.orders`. Keep the subpackages: `api`, `application`, `config`, `domain`, `health`, `messaging`, `persistence`.

* Move `backend/src/main/java/com/example/orders/` to `backend/src/main/java/com/yitinsun/orders/`.
* Move `backend/src/test/java/com/example/orders/` to `backend/src/test/java/com/yitinsun/orders/`.
* Replace the package declaration and every `com.example.orders` import in those trees.
* The application class becomes `com.yitinsun.orders.OrdersApplication`.
* Update the same package string in `AGENTS.md`, `.cursor/rules/10-backend-java.mdc`, `specs/greenfield/ORCHESTRATION_MANIFEST.md`, `specs/brownfield/01-add-swagger.md`, and every `.assets/*.txt` that names the package or the source path.

The Maven `groupId` is `com.yitinsun`. Leave HTTP paths, status codes, DynamoDB key prefixes, queue and topic names, and `application.yml` placeholders as they are. No new dependency.
