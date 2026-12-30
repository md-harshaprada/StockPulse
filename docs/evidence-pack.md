# Codex Evidence Pack

Record each development stage here as it happens. Include the date, objective, model and reasoning effort actually used, rationale, prompt or task summary, result, verification, and commit reference.

## Stage 1 — Planning

StockPulse was proposed as a batch inventory and expiry management application. The planned first release covers products, batches, stock movements, expiry insights, and waste reporting.

Model and reasoning effort have not been recorded yet. Add them from the actual session settings when available.

## Stage 2 — Design prototype (2026-12-30)

- Objective and task. Create a Figma-ready overview and a clickable prototype covering the seven core features before implementing the application.
- Codex model. GPT-6. The exact variant and reasoning effort were unavailable, so the selection rationale could not be verified.
- Decision. Supply an editable dashboard SVG and a browser prototype because Figma authoring was unavailable in this workspace. Use fictional inventory and temporary browser state to review the workflow before database and authentication work.
- Verification. Node parsed the prototype script, Python parsed the dashboard SVG, and `git diff --check` passed for the changes checked at the time. Interactive browser testing and Figma import are unverified.
- Commit reference. Base `a7a2dbf`. Prototype changes are uncommitted.

## Stages 3–5 — First implementation and local verification (2026-12-30)

- Objective and task. Build the seven approved features using Spring Boot, Angular, PostgreSQL, REST, JUnit, Mockito, Testcontainers, Docker, and GitHub Actions. Prepare the project for Render.
- Codex model. GPT-6. The exact variant and reasoning effort were unavailable, so the selection rationale could not be verified.
- Decisions. Target Java 17 because a complete Java 17 compiler was available. Serve Angular and the API from the same origin. Use one configured account per role for the contest build. Use PostgreSQL row locks, a nonnegative stock constraint, and one unique reversal per sale. Snapshot batch cost for historical waste valuation.
- Fixes. Maven initially selected a compiler that did not support release 21. Targeting Java 17 resolved the toolchain mismatch. Compilation also exposed an unsupported JDBC result method. The API test caught a Spring Security password encoder mismatch, fixed by configuring BCrypt for both provisioning and validation. The initial Angular 20 dependency audit reported build-tool advisories. The Angular 22.3.2 upgrade compiled and npm reported zero known vulnerabilities at install time.
- Backend verification. Maven verify passed with 7 tests and zero failures against an isolated PostgreSQL 16.16 instance. This covered concurrent sales, sale cancellation retries, expiry boundaries, write-offs, and owner/staff access. Docker was unavailable, so the tests used the external PostgreSQL option. GitHub Actions is configured to run the Testcontainers path.
- Frontend and HTTP verification. Angular production compilation passed. A local smoke run loaded the built Angular assets, created and edited a product, received two batches, checked the expiry windows, rejected an oversell, and confirmed that a repeated cancellation restored stock once. The estimated 7-day risk changed from ₹1,000 to ₹800 and back to ₹1,000.
- Deployment. Docker and GitHub Actions configuration and Render instructions were added. A Docker build, hosted Render deployment, and GitHub Actions run remain unverified.
- Commit reference. Base `a7a2dbf`. Implementation changes are uncommitted.
