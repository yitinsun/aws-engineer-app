# 03 — Security boundary (filename kept)

Brownfield playbook. Run only after Gate 4 is green. The filename stays `03-security-jsoup.md` because `.assets/SDD-Structure.txt` lists it. The order API has no HTML field.

**Do not add jsoup.** **Do not add Spring Security form login or HTTP basic.**

Signed work in this playbook, if a human still wants a security pass, is limited to:

* Confirming the task role named in `SYSTEM_DESIGN.md` is the only AWS credential path described in `application.yml`.
* Confirming liveness does not call DynamoDB or SQS.
* Confirming logs do not print the SSM parameter value.

If the requested change is a new filter, a new dependency, or HTML sanitization, halt and re-plan. This playbook does not edit `backend/pom.xml` by itself.
