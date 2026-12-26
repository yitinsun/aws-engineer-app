# Building and running a Spring Boot project on an AWS Free Tier account

Building and running a Spring Boot project on an AWS Free Tier account is a practical way to move from local backend engineering to AWS cloud engineering, if you design around the current Free Tier and treat the project like a small production system.

## 1. Understand the Current AWS Free Tier Model First

Accounts opened on or after July 15, 2025 use a credit-based Free Tier. A new customer receives **$100 in credits at sign-up** and can earn **up to $100 more** by completing activities in the Explore AWS widget, for **up to $200**. On the **Free plan**, the account runs until the credits are exhausted or until **six months** after it was opened, whichever comes first, and AWS does not bill that usage. When the Free plan ends, AWS suspends the account and keeps the data for **90 days**. Upgrade to the Paid plan in that window to restore it; otherwise AWS deletes the account and its contents. Credits that remain after an upgrade to the Paid plan keep applying until **12 months** after the account was created.

Accounts opened before July 15, 2025 stay on the legacy program: 12-month free-usage trials for specific services, short-term trials, and Always Free offers. **Always Free** monthly allowances still apply to every account, including Lambda, DynamoDB, SQS, SNS, and baseline CloudWatch metrics, alarms, and logs. Usage past those allowances draws on credits. On the Paid plan, usage past the credits is billed.

Choose the sign-up path before you create anything:

* **Sign up for AWS (advanced) and select the Free plan** for this project. That path creates a root user and lets you manage IAM, VPC, and service configuration yourself, which is the work an AWS engineer portfolio needs to show. Enable MFA on the root user, leave root access keys uncreated, and do daily work with short-lived credentials from least-privilege IAM roles. Keep those credentials out of source control.
* **Sign up for AWS (new)** fits a quick experiment with preconfigured projects and a Builder ID login. There is no root user; protect the Builder ID with MFA in AWS Settings. People you invite get the admin role AWS assigns to the project. IAM users and roles you create are for programmatic access only, the service list is shorter, and resources stay in the single Region AWS assigns. Activating advanced features later is permanent and ends the Free plan, so use the advanced sign-up from the start when you need IAM and networking control.

Spend and lifetime limits:

* **Watch the credit burn rate.** EC2, RDS, Fargate, and load balancers consume credits for every hour they exist. A NAT gateway is one of the fastest ways to empty the balance, and the Free plan withholds services that would consume it immediately. Run one small instance in a single Availability Zone, and stop it when you are not testing.
* **Watch the balance before it hits zero.** An empty credit balance suspends a Free plan account. Check the credit balance and days remaining in the console, create an AWS Budget with email alerts, and set a monthly spend limit before you upgrade to the Paid plan.

## 2. Architect the Spring Boot Project for Cloud Engineering Depth

Build a small production-style service, such as a task, order, or notification API, with asynchronous work and state stored outside the process:

* **Stateless application design.** Keep session state out of in-memory JVM maps so an instance can be stopped, replaced, or scaled.
* **Externalize configuration.** Inject settings with environment variables. Store secrets in SSM Parameter Store. Use standard parameters, or SecureString when the value must be encrypted. Secrets Manager fits a stricter secret lifecycle, and each secret draws on credits, so use it when that lifecycle is the thing you are practicing.
* **Health and observability.** Expose Actuator health at `/actuator/health`. With probes enabled, liveness is `/actuator/health/liveness` and readiness is `/actuator/health/readiness`. Send structured logs and only a few custom metrics to CloudWatch so you stay inside the Always Free allowances.
* **Asynchronous work.** Put the REST API in front of SQS or SNS, and use DynamoDB for key-value state. All three have Always Free monthly allowances, so they cost less than a database instance that runs all month. Design the consumer for retries and idempotent handling of duplicate messages.

## 3. Choose a Deployment Path That Matches Your Learning Goal

Learn one runtime well enough to explain its cost and failure modes.

* **EC2, systemd, and TLS.** This is the path that fits a Free plan budget. Launch one small instance in a public subnet, with a public IP and no NAT gateway. Run the JAR under systemd and cap the heap with `-XX:MaxRAMPercentage` (for example `75`) so the JVM leaves RAM for the operating system. Restrict SSH to your IP, open only the application port, and terminate TLS on the instance. Stop the instance when the session is over.
* **Containers with ECR and ECS.** Build a multi-stage image, push it to Amazon ECR, and run it as an Amazon ECS service. App Runner is closed to new customers. ECS Express Mode can stand up the service, an Application Load Balancer, and the network from one image and two IAM roles; you pay for those underlying resources the whole time they exist. Scale the service to zero tasks or delete it when you stop testing, and delete the load balancer with it. A load balancer left running spends more credits than the Spring Boot process.

Add RDS only when the lesson is a relational database. A small single-AZ instance plus storage spends credits for every hour it is available, so stop it between sessions. DynamoDB or SQS covers most of the same portfolio story inside Always Free limits.

## 4. Practice Infrastructure as Code, CI/CD, and Teardown Discipline

* **Define infrastructure in code.** Use CloudFormation, CDK, or Terraform for the security groups, IAM roles, queues, and the one compute resource you chose. Keep NAT gateways and idle load balancers out of the template.
* **Automate build, test, and deploy.** A GitHub Actions workflow can run `./mvnw test` or `./gradlew test`, build the JAR or image, and deploy by assuming a least-privilege role through OIDC, using short-lived credentials. That role is straightforward on the advanced sign-up, where you control IAM.
* **Practice failure and teardown.** Read CloudWatch logs when a deploy fails. Remove one required IAM action, confirm the call is denied, and restore it. Keep a destroy path in the same template or script. Copy out anything you want to keep before the Free plan ends: a suspended account is deleted after 90 days if you do not upgrade.

## How to Turn This Into an AWS Engineer Portfolio

In the repository README, record the sign-up path and plan, an architecture decision record for the runtime you chose, the IAM policy, what failed and how you recovered, and the credit balance at the start and end of each test session. The portfolio signal is that you can explain why a service was worth its credit cost, how credentials and the security group were scoped, and how you shut the environment down.

## The guide now separates the two sign-up paths

Sign up for AWS (advanced) plus the Free plan is the one that gives you a root user, IAM, and VPC control. Sign up for AWS (new) has no root user, programmatic-only IAM, and one Region. Turning on advanced features later ends the Free plan for good.

## Deployment advice follows the same limits

1. Run one small EC2 instance in a public subnet, stop it when you are done, and skip NAT gateways and idle load balancers.
2. Deploy containers with ECR and ECS. App Runner is closed to new customers, and ECS Express Mode’s load balancer keeps spending credits while it exists.
3. Prefer SQS, SNS, and DynamoDB, which have Always Free allowances. Use RDS only when the lesson is a relational database.
4. Split Actuator probes into /actuator/health, /actuator/health/liveness, and /actuator/health/readiness.
5. Store secrets in SSM Parameter Store, and use Secrets Manager only when you are practicing that lifecycle, because each secret draws on credits.

