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

## Next version — UI and account onboarding (2026-12-31)

- Objective. Refresh the inventory interface and add owner and staff signup and sign-in.
- Codex model. GPT-6. The exact variant, reasoning effort, and selection rationale were unavailable.
- Decisions. Preserve one shared store per deployment. Require distinct operator-configured signup codes for owner and staff. Persist usernames and BCrypt password hashes in PostgreSQL, and preserve previously configured demo credentials.
- Fix. An integration test caught a legacy sign-in regression on the second request. Spring Security erased credentials from the reused user object. The account service now recreates that object from the stored hash for each authentication.
- Verification. Angular production build passed. Maven verify passed all eight tests against isolated local PostgreSQL, including wrong-role code rejection, duplicate usernames, hashed password storage, and successful sign-in for both signup roles. Browser interaction and hosted deployment remain unverified.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Staff sign-in and sign-out follow-up (2026-12-31)

- Codex model. GPT-6. The reasoning setting was unavailable.
- Changes. Added inline account validation, kept sign-in errors on the form, and moved Sign out to the workspace header.
- Verification. Angular production build passed. In the running local browser, a staff account signed in, reached Overview, opened Movements, and signed out. An incorrect password kept the sign-in form visible with an error. No inventory writes were submitted. The original transient error did not recur.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Inventory workspace UX and dashboard charts (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Decision. Use the existing dashboard response for the chart of expiring units and the breakdown of products by stock threshold. Use compact desktop actions and larger touch targets for coarse pointers.
- Verification. The Angular production build and `git diff --check` passed. A local staff browser session opened Products, Batches, Movements, and Expiry alerts. The 14-day filter displayed the second expected batch. Browser verification caught and confirmed the fix for a date-only chart label showing one day early. No inventory changes were submitted during this walkthrough.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Account profiles and staff directory (2026-12-31)

- Objective. Add personal details for each signed-in account and a read-only staff directory for owners.
- Codex model. GPT-6. The exact variant, reasoning effort, and rationale were unavailable.
- Decisions. Profile fields are optional and stored separately from credentials. Updates use the authenticated username. The directory returns staff profiles only and is restricted to owners. Existing signup accounts and configured local accounts start with empty profiles.
- Verification. Angular production build and Maven verify passed. All nine tests passed against isolated PostgreSQL, including Flyway migration, profile persistence, account isolation, and owner-only directory access. Browser interaction and hosted deployment were not verified for this change.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Reduced profile fields (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Decision. Remove address from the profile and directory UI and API. Keep the previously migrated database column to preserve existing data and avoid changing an applied migration. Display the existing staff username as the staff ID.
- Verification. Angular production build, Maven verify with all nine PostgreSQL-backed and unit tests, and `git diff --check` passed. The profile regression test confirms the API omits address.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Profile navigation and staff table (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Decision. Open personal profiles from the header. Show saved details by default and use a separate edit mode with save and cancel. Present the owner-only staff directory as a table.
- Verification. Angular production build and `git diff --check` passed. Browser interactions were not reverified for this frontend change.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Header account menu (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Decision. Group Profile and Sign out under the name and avatar using a native disclosure with keyboard support.
- Verification. Angular production build and `git diff --check` passed. Browser interaction was not reverified for this change.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Owner-managed staff onboarding (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Decisions. Replace public staff signup with owner-only account creation from the directory. Capture name, designation, and contact number when creating an account. Store credentials and profile atomically. Staff can view their details after sign-in. Owners can update their own details and view the staff directory.
- Verification. Angular production build, Maven verify with nine tests on isolated PostgreSQL, and `git diff --check` passed. The integration tests cover rejected public and staff creation, required details, duplicate IDs, successful staff sign-in, read-only staff details, and owner profile updates. Browser interaction was not reverified for this change.
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Session refresh, password change, and local account reset (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Decisions. Use an HTTP-only server session to restore sign-in across reloads. Require staff to replace their starter password before accessing the workspace. Staff can later change their password from their read-only profile page. Password changes revoke older sessions and return the user to sign-in.
- Verification. Angular production build and Maven verify passed with all ten tests. A packaged local HTTP walkthrough verified owner signup, staff provisioning, the password-change requirement, read-only staff profile, session cookie use, and logout. An isolated staff browser session survived refresh, then stayed signed out after a second refresh.
- Authorized local reset. Deleted two account records and confirmed zero accounts and profile records. Before and after counts matched for products (2), batches (2), and stock movements (6).
- Commit reference. Base `95e4553`. Changes are uncommitted.

## Version 2 release verification (2026-12-31)

- Codex model. GPT-6. The exact variant and reasoning effort were unavailable.
- Objective. Publish the updated inventory workspace, profiles, owner-managed staff accounts, password changes, and browser sessions as `v2.0.0`.
- Verification. Angular production build, Maven verify with all ten tests against isolated PostgreSQL, and `git diff --check` passed. Git excludes local environment files and generated build output.
- Commit reference. Version 1 base `95e4553`. The `v2.0.0` tag identifies the release commit.
