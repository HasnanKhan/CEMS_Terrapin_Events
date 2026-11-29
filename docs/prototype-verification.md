# Traceability and prototype verification

The course demo uses fictional records on the live Next.js, Spring Boot, and Neon deployment. This page links each scoped workflow and design decision to its implementation, tests, and open acceptance checks.

[Architecture matrix](#architecture-conformance) · [Functional requirements](#functional-requirements) · [Quality requirements](#nonfunctional-requirements) · [Latest test evidence](#test-plan-and-evidence) · [PA5 submission checks](#final-baseline-checks)

- **Verified demo flows** cover approval and organizer notices, registration and waitlisting, cancellation and FIFO promotion, inbox access, and restricted rosters.
- **Open acceptance checks** include nightly production backups, hosted registration latency, participant timing, and manual accessibility. An encrypted disposable restore passed.
- **Deployment evidence** covers Vercel ingress on the live site and the SAD's Nginx and two-instance topology in local Compose.

## Uploaded document conformance

The audit uses the prototype boundary in SRS §1.2 and Table 3. Of 63 functional requirements, 29 are included, three are included with simulated delivery, four are included in part, and 27 are specified for the full system. All 36 prototype rows appear below. An SRS test case ID identifies the documented acceptance case. The evidence column identifies the check implemented in this repository.

| Source | Finding |
| --- | --- |
| PA1 Project Management Plan §§1.4, 3.1, 4.3, and 5 | The repo supplies the limited prototype, setup instructions, tests, coverage, and PR reviews. The plan's earlier scope deferred approval. The later SRS and SADD include submission, the queue, and publishing. Team milestone sign-off, weekly progress tracking, and the final presentation require separate course records. WBS 5.3 still needs resolution of the design deviations below. |
| PA2 Software Requirements Specification §§1.2, 3.1–3.4, and 6 | The three prototype workflows are implemented. The tables below record remaining acceptance evidence for individual requirements and misuse cases. |
| PA3 Software Architecture Document §§3.2, 5, and 6 | The hosted MVP runs a private Spring Boot container behind the Next.js application on Vercel. Neon PostgreSQL stores application state. Docker Compose provides local Nginx and two-instance failover evidence. |
| PA4 Software Architecture and Detailed Design Tables 2, 10, and 15 and §§3–5, 9–10 | The Java packages implement the scoped backend workflows. Next.js exposes the registration, cancellation, and roster REST contracts. The matrix below maps the implemented classes and SQL to SADD components and calls out the session, interface, and outbox differences. |

### Screenshot checklist

| Requested change | Implementation and evidence |
| --- | --- |
| Split event, approval, registration, roster, catalog, venue, and notification responsibilities | [Spring feature packages](../backend/src/main/java/edu/umd/cems/) and [Next.js service adapters](README.md#follow-a-feature-from-the-ui-to-spring) separate these responsibilities. The event row supplies the shared seat lock. |
| REST registration and roster routes for P-1 and P-3 | `POST /api/events/{id}/registrations` and `GET /api/events/{id}/roster` share services with the UI. [The API acceptance specs](../tests/browser/mvp-api.spec.js) cover both protocols within prototype scope. |
| Daily housekeeping | [Vercel configuration](../vercel.json) declares daily cleanup at 09:00 UTC. The [cron integration tests](../tests/cleanup-cron.test.js) verify authorization, bounded cleanup, locking, and history preservation. The protected demo verified rejection of unauthenticated requests. Scheduled production runs and delivered-outbox cleanup have separate evidence requirements. |
| Retained cancelled registrations | [The schema](../lib/schema.sql) requires a cancellation timestamp and limits the uniqueness constraint to active entries. The [migration test](../tests/registration-migration.test.js) covers preexisting data. The [REST cancellation test](../tests/browser/mvp-api.spec.js) verifies that a stale registration ID cannot cancel a replacement entry. |

The follow-up screenshot items appear in the matrix. [Authorization and dependency rules](#application-structure-and-access) · [Indexes, locking, approval, and inbox](#data-and-event-workflows) · [Nightly backups](#deployment-and-recovery)

## Test plan and evidence

### November 29 feature baseline

Source baseline [`1f5a1ec`](https://github.com/HasnanKhan/CEMS_Terrapin_Events/commit/1f5a1ec29ebe48c678a96dda32cb9fc5215711ec) contains the four event indexes, one-second event lock, approval notice, centralized action policy, architecture checks, and opt-in encrypted backup workflow.

| Check | Result |
| --- | --- |
| Node and PostgreSQL | 68 passed, with 98.07% measured statement coverage. The input and password unit run passed 7 tests. Dependency-cruiser passed. [CI run](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46275930104) |
| Spring Boot and PostgreSQL | 54 passed, including the two ArchUnit rules. JaCoCo coverage gate passed. [CI run](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46275930099) |
| Browser | 24 passed and 4 skipped in the standard Chromium configuration. Spring-backed CI passed 15 full-stack checks and 3 targeted checks across separate runs. [Node CI](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46275930104) · [Spring CI](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46275930099) |
| Live smoke | After the Neon migration, both demo logins, event details, My events, Inbox, approval queue, scoped roster, and sign-out passed. The migration verified all four event indexes and preserved the event, registration, and notification counts. |
| Encrypted backups | A disposable restore recovered the test record, indexes, and role grants. The production job skipped as configured. [Restore evidence](recovery-verification.md#scheduled-logical-backups) · [Workflow run](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46276108166) |

The live smoke check used existing demo accounts. The approval, registration, and cancellation writes were exercised against disposable databases. Use the [README test commands](../README.md#prototype-verification) to rerun checks.

### Submission preflight

On November 29, 2026, the live sign-in and sign-out checks passed for the Demo Coordinator, Event Administrator, Student, and System Administrator. The coordinator reached the Create event form. The event administrator reached Approvals and rosters, and the student reached My Events and Inbox. The event administrator was denied Accounts. The system administrator reached Accounts, while Organize and Approvals were restricted. The live System Administrator grant took effect in the signed-in session and wrote a role-change audit record. [Demo walkthrough](live-demo.md#live-workflow) · [Role grant, removal, and deactivation tests](../tests/browser/account-access.spec.js)

The coordinator also created and submitted one fictional fallback event for the presentation. The event administrator saw it in Approvals, and the public event page was unavailable to a guest while it was pending.

<details>
<summary>Earlier acceptance runs and the Spring production rollout</summary>

- Unit tests exercise password handling, form validation, client IP handling, and the readiness error response. CI measures statement coverage for the input and password modules in a dedicated run without PostgreSQL.
- PostgreSQL integration tests exercise access control, persisted event state, audit entries, concurrent registration, waitlist ordering, and notification writes.
- Chromium checks the organizer, administrator, attendee, and guest flows through the built application.
- Acceptance checks measure response times and first-time usability, verify accessibility and application security, and rehearse recovery. Record the environment, run date, observed result, and linked evidence for each check.

On November 22, 2026, the acceptance run used Node.js 22.12 and Java 21 with disposable loopback PostgreSQL 18.7. All 38 Node tests passed with 98.94% statements covered across the measured backend files. The separate input and password run passed seven tests with 100% statement coverage for both modules. All 11 Spring tests passed with 40 of 44 Java source lines covered (90.91%) and all 20 measured branches covered. Chromium passed all 14 standard checks with the restricted database role and passed the two Spring catalog checks in separate running and outage tests. The authenticated workspace scans found zero violations from the selected axe WCAG A and AA rules. A hosted Preview readiness check verified database isolation with a unique fixture marker. A hosted 100-user burst preserved registration integrity. Browse, search, and detail stayed under their p95 targets, while registration reached 2,207 ms against a 2,000 ms target. See the [hosted measurements](load-verification.md#hosted-preview).

On November 27, the Vercel demo passed 23 hosted checks with fictional accounts. Coverage included mobile discovery, registration and waitlist promotion, event approval, roster permissions, account updates, and session revocation. The follow-up cancellation change passed the production build, 46 Node and PostgreSQL tests with 98.06% measured statement coverage, and 19 Chromium checks with a restricted local database login.

On November 28, separate production smoke checks passed for the guest, student, and event administrator using the fictional demo accounts. Registration, approval, role changes, and other writes were rerun on disposable databases. The released code passed 46 Node and PostgreSQL tests with 98.37% measured statement coverage, 22 standard Chromium checks, 15 Java tests with the coverage gate, and 12 Spring-enabled browser checks. Production readiness and HTTPS passed. The scheduled cleanup was configured and rejected an unauthenticated request.

On November 29, 2026, the [production Spring rollout](https://github.com/HasnanKhan/CEMS_Terrapin_Events/pull/59) moved the public site to Vercel Services at source baseline `4415d05`. Production health, both fictional logins, event details, My events, Inbox, the approval queue, roster role checks, and sign-out passed. The full write journey including signup, publishing, FIFO promotion, account role changes, throttling, and authenticated cleanup passed first on a protected Spring preview with an isolated Neon database. [Production deployment](https://vercel.com/hasnankhans-projects/cemsterrapinevents/FGWAAMzGPafgSDWg9SdM2NBJHiU7) · [Spring CI](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46270199969) · [Node and Chromium CI](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46270199928)

At that baseline, CI passed 65 Node and PostgreSQL tests, 24 standard Chromium checks, 52 Java and PostgreSQL tests with the coverage gate, and 15 full-stack Chromium checks with Spring active. Four standard-browser cases were skipped under that configuration. The Spring workflow ran dedicated catalog and registration outage checks. [Spring test run](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46270199969) · [Node and Chromium test run](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46270199928)

</details>

## Functional requirements

Test links identify where the evidence lives. **Partial evidence** means the test covers a subset of the requirement's acceptance criteria. **Prototype subset** records an explicit scope limit in SRS Section 3.1.

### Accounts and access

| SRS ID | SRS test cases | Evidence | Status |
| --- | --- | --- | --- |
| FR-1 | TC-01 | Browser signup with name, email, and password. [Chromium workflow](../tests/browser/mvp.spec.js) | Verified |
| FR-2 | TC-02 | Invalid domain and duplicate email are rejected with a reason. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-3 | TC-03 | Password-rule boundaries and signup rejection are tested. [Validation specs](../tests/input.test.js) · [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-4 | TC-04 | Incorrect login fails and correct login creates a readable session. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-5 | TC-05 | Five failed attempts set a 15-minute lock. An expired lock permits another attempt. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-6 | TC-06 | Sessions start with a 30-minute idle expiry and an additional 12-hour cap. Tests exercise sign-out, idle expiry, and the absolute cap. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-7 | TC-01 | New accounts receive only the Attendee role. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-8 | TC-07 | PostgreSQL tests apply all eight combinations of optional roles and exercise deactivation and reactivation. Chromium verifies that Organizer grants and removals take effect and deactivation invalidates the session. The app preserves at least one active system administrator. [Browser access specs](../tests/browser/account-access.spec.js) · [PostgreSQL workflows](../tests/prototype.test.js) | Verified with the last-administrator safeguard |
| FR-9 | TC-08, TC-09, TC-70 | Chromium checks all six protected workspaces across six access cases. Integration tests check role and ownership denials. The action policy rejects unknown actions and records a fixed audit entry. [Browser role matrix](../tests/browser/role-visibility.spec.js) · [Action policy test](../tests/action-policy.test.js) | Verified for the listed MVP actions |

### Drafts and approval

| SRS ID | SRS test cases | Evidence | Status |
| --- | --- | --- | --- |
| FR-11 | TC-11 | Organizer creates a draft with the required event fields. [Chromium workflow](../tests/browser/mvp.spec.js) | Verified |
| FR-12 | TC-12 | Missing required fields, malformed dates, past starts, equal start and end times, zero or fractional capacity, and a deadline after start are rejected. [PostgreSQL workflows](../tests/prototype.test.js) | Verified for the listed prototype validation rules |
| FR-13 | TC-13 | Organizer saves and edits a draft before submission. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-14 | TC-14 | Six simultaneous submissions admit five and leave the sixth in draft. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-15 | TC-15 | Approval queue orders submissions oldest first and filters by organizer. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-16 | TC-16 | Administrator publishes a pending event and registration opens. Spring verifies that approval creates one organizer notice and one audit entry. [Chromium workflow](../tests/browser/mvp.spec.js) · [Spring approval test](../backend/src/test/java/edu/umd/cems/ApprovalHttpTest.java) | Verified |

### Explore and event details

| SRS ID | SRS test cases | Evidence | Status |
| --- | --- | --- | --- |
| FR-21 | TC-21 | Published event appears in the public list. [Chromium workflow](../tests/browser/mvp.spec.js) | Prototype subset, list view |
| FR-24 | TC-24 | Chromium checks the title, description, host, category, venue, start and end times, deadline, capacity, seats remaining, and waitlist counts before and after registration. [Chromium workflow](../tests/browser/mvp.spec.js) | Verified |
| FR-25 | TC-25 | Chromium checks direct links and Explore search for draft, pending, and published events across six role and ownership cases. [Browser role matrix](../tests/browser/role-visibility.spec.js) | Verified for the three prototype states. Completed and Cancelled lifecycle transitions are full-system work. |

### Registration, waitlist, and rosters

| SRS ID | SRS test cases | Evidence | Status |
| --- | --- | --- | --- |
| FR-26 | TC-26 | An attendee confirms a seat for a published event before its deadline. [Chromium workflow](../tests/browser/mvp.spec.js) | Verified |
| FR-27 | TC-27 | An isolated 50-attendee last-seat test calls the REST registration route, then checks the persisted seat count, waitlist order, and roster. [P-1 API test](../tests/browser/mvp-api.spec.js) | Verified for the MVP REST workflow |
| FR-28 | TC-28 | Duplicate confirmed and waitlist entries are rejected. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-29 | TC-29 | Full event accepts a waitlist entry and stores each member’s join timestamp. [Chromium workflow](../tests/browser/mvp.spec.js) · [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-30 | TC-29 | Waitlist positions are assigned and the next position updates after promotion. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-31 | TC-30 | Confirmed and waitlist cancellation work before the event through the UI and the same-origin REST route. PostgreSQL retains the cancelled registration and timestamp. Re-registration creates a new row, and retrying cancellation on the old ID leaves the new registration active. [Chromium workflow](../tests/browser/mvp.spec.js) · [API acceptance specs](../tests/browser/mvp-api.spec.js) · [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-32 | TC-31, TC-33 | Cancelling a confirmed seat promotes the first waitlisted attendee. [PostgreSQL workflows](../tests/prototype.test.js) · [Chromium workflow](../tests/browser/mvp.spec.js) | Verified |
| FR-33 | TC-32 | Registration after the deadline and for draft and pending events is rejected. [PostgreSQL workflows](../tests/prototype.test.js) | Verified for the prototype states |
| FR-34 | TC-33 | Capacity increase promotes a waitlisted attendee. Changes exceeding venue capacity or falling below the confirmed count are rejected. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-35 | TC-34 | Administrator can open a draft, pending, or published roster. Organizers are restricted to their own events. Guests and other users are denied. [PostgreSQL workflows](../tests/prototype.test.js) · [Chromium workflow](../tests/browser/mvp.spec.js) | Verified for authorization and roster contents used by the test |
| FR-37 | TC-36 | My Events shows current status and waitlist position, groups past events, and explains the cancellation cutoff. [Chromium workflow](../tests/browser/mvp.spec.js) | Verified for the browser scenarios |

### Inbox, venues, and audit

| SRS ID | SRS test cases | Evidence | Status |
| --- | --- | --- | --- |
| FR-39 | TC-37 | Registration creates a confirmation entry. [PostgreSQL workflows](../tests/prototype.test.js) | Verified for simulated delivery |
| FR-40 | TC-38 | Waitlist notices contain the assigned position, and promotion notices reach the promoted attendee. Both contents are checked in PostgreSQL and Chromium. [PostgreSQL workflows](../tests/prototype.test.js) · [Chromium workflow](../tests/browser/mvp.spec.js) | Verified for simulated delivery |
| FR-45 | TC-42 | PostgreSQL checks message type, recipient, creation and delivery times. Chromium checks recipient isolation and REST tests confirm private inbox writes for cancellation and promotion, as shown in SADD Figure 11. [PostgreSQL workflows](../tests/prototype.test.js) · [API acceptance specs](../tests/browser/mvp-api.spec.js) · [Chromium workflow](../tests/browser/mvp.spec.js) | Verified for the simulated inbox scenarios |
| FR-46 | TC-43 | Catalog seeded with sample venues. [Schema](../lib/schema.sql) | Prototype subset, sample data |
| FR-48 | TC-45 | Organizer selects a venue in the event form. [Chromium workflow](../tests/browser/mvp.spec.js) | Prototype subset, venue selection |
| FR-52 | TC-49 | Draft capacity above the venue limit is rejected. [PostgreSQL workflows](../tests/prototype.test.js) | Verified |
| FR-62 | TC-57 | Audit tests check account and roster actions, allowed and denied outcomes, and trusted source IP attribution. [PostgreSQL workflows](../tests/prototype.test.js) | Prototype subset, partial evidence for the full audit matrix |

Rejection, resubmission, published event cancellation and completion, month and week calendars, resource management, check-in, reporting, and live notification delivery are full-system work. Keyword search is available in the deployed prototype as an enhancement.

### SAD prototype evaluation protocols

| Protocol | Result and evidence |
| --- | --- |
| P-1 · TC-27 | Passed the 50-attendee last-seat protocol against the registration API. One confirmed registration and 49 FIFO waitlist entries matched persisted registrations, roster, and simulated notices. [API acceptance specs](../tests/browser/mvp-api.spec.js) |
| P-2 · TC-59 and TC-60 | Local bursts passed response and integrity targets. The November 28 hosted retest passed browse, search, detail, and integrity. Registration p95 was 2,618 ms against a 2,000 ms target. The sustained, two-instance protocol remains open. [Measurements](load-verification.md#november-28-2026-retest) |
| P-3 · TC-70 | Passed the roster portion of the protocol. Guests and unauthorized roles received 401 or 403, audit rows were present, and registrations were unchanged. Reports and the audit viewer belong to the full system. [API acceptance specs](../tests/browser/mvp-api.spec.js) |
| P-4 · TC-68 | At 360 and 1,280 pixels, axe scans cover three public views and twelve populated workflow views, including filtered results, event detail, registration and waitlist controls, organizer forms, inbox, and an admin roster. All 30 local scans reported zero detected A/AA violations. CI saves the JSON results as `accessibility-reports`. The full keyboard, contrast, and screen-reader protocol still requires manual verification. [Accessibility checks](../tests/browser/accessibility.spec.js) · [CI workflow](../.github/workflows/tests.yml) |

## Nonfunctional requirements

| SRS ID | SRS test cases | Current evidence | Remaining acceptance check |
| --- | --- | --- | --- |
| NFR-1–2 | TC-59, TC-60 | The November 28 100-user local retest met the SRS p95 thresholds. Hosted browse, search, and detail met their targets. Hosted registration p95 was 2,618 ms. [Retest measurements](load-verification.md#november-28-2026-retest) | Bring hosted registration p95 to 2,000 ms or less and run the sustained workloads with two instances and browser-rendered timing. |
| NFR-3 | TC-61 | An uncached database readiness endpoint is live. Spring has separate liveness and readiness checks. | Record availability over the acceptance period, the maintenance window and advance notice, and recovery from an application instance failure within 15 minutes with no lost confirmations. |
| NFR-6 · Should | TC-62 | **Partial.** Two isolated Neon restore drills reached app readiness. A separate PostgreSQL 18 drill verified encrypted dump, restore, and grant preservation. [Recovery verification](recovery-verification.md#scheduled-logical-backups) | Nightly production backups are disabled for the fictional demo. A live archive and restore with the four-hour and 24-hour targets still require verification before real use. |
| NFR-4–5 | TC-27, TC-31 | Each of four 100-user bursts produced 20 confirmed, 80 waitlisted, and three FIFO promotions, with zero overbookings or missing or duplicate registrations. [Controlled load verification](load-verification.md) | A hosted 100-user burst also preserved capacity, uniqueness, and FIFO order. Repeat under sustained traffic on the specified deployment. [Hosted measurements](load-verification.md#hosted-preview) |
| NFR-7 | TC-37, TC-38 | Simulated notices are written in the registration transaction. The database test checks the stored timestamps, which share the transaction clock. Chromium checks inbox visibility after the action. [PostgreSQL workflows](../tests/prototype.test.js) · [Chromium workflow](../tests/browser/mvp.spec.js) | Measure trigger-to-visible time independently across a representative sample and verify 99% delivery within five minutes. |
| NFR-8 | TC-40 | Change and cancellation notices correspond to FR-42 and FR-43, which Table 3 places beyond the prototype. The SADD still specifies a retrying outbox for simulated prototype messages. | The full-system check requires 99% delivery within 15 minutes and at least three retries. Verify the simulated outbox separately when it is implemented. |
| NFR-9 | TC-63 | New hashes use Argon2id. The production demo audit confirmed zero legacy hashes after upgrading the bootstrap account. [Password tests](../tests/password.test.js) | Review password handling if the identity model changes. |
| NFR-10 | TC-64 | Production redirected HTTP with status 308 and returned HTTP 200 over a connection constrained to TLS 1.2. HSTS was present in the header audit. | Confirm the minimum allowed protocol in the deployment policy and retain the evidence. |
| NFR-11 | TC-08, TC-09, TC-57 | Vercel Production uses restricted Spring PostgreSQL roles. A 366-day-old synthetic audit entry and append-only runtime grants survived both restore rehearsals. [Recovery verification](recovery-verification.md) | Verify coverage of all access denials and an operating one-year retention and restore procedure. |
| NFR-12 | TC-65 | Dependency audit, browser isolation headers, role and input checks, and a passive ZAP sample of five public responses with zero high and four medium alerts. [Security verification](recovery-verification.md#passive-web-security-evidence) | Review the content security policy findings and complete authenticated and defensive input and cross-origin verification. |
| NFR-13 | TC-66 | Dependency-cruiser and ArchUnit enforce acyclic dependencies and presentation-to-persistence boundaries. Isolated fixtures confirmed that forbidden dependencies fail both checkers. [Next.js rules](../.dependency-cruiser.cjs) · [Spring rules](../backend/src/test/java/edu/umd/cems/ArchitectureTest.java) | Record QA-07 change-isolation evidence for the remaining cross-module interfaces. |
| NFR-14 | TC-67 | The browser suite exercises the registration path and status changes. | Run the participant protocol below. At least 90% must find and register for the event within two minutes. |
| NFR-15 | TC-68 | Chromium checks mobile layout, keyboard skip navigation, and focus after server-side errors and cancellation. The [workflow spec](../tests/browser/mvp.spec.js) checks horizontal keyboard scrolling of a populated roster. [Axe scans](../tests/browser/accessibility.spec.js) cover public and populated workflow views at 360 and 1,280 pixels. | Verify all screens manually with keyboard and assistive technology, review contrast, and record WCAG 2.1 AA results. |
| NFR-16 | TC-69 | Vercel executes the stateless app. Sessions and request limits use PostgreSQL. | Measure scaling to 500 concurrent users if this optional target is pursued. |
| NFR-17 | TC-70 | Chromium verifies that the populated roster shows the attendee name, email, registration time, and status to the owning organizer and approver. Guest, attendee, non-owning organizer, and system administrator without approval privileges see only the public event details. [Browser role matrix](../tests/browser/role-visibility.spec.js) | Define and approve field-level access and handling for any additional student data used in a real-user pilot. |
| NFR-18 | TC-71 | Tests verify the 20-login and 10-registration limits, concurrency, and rolling-window expiry. [Rate-limit tests](../tests/rate-limit.test.js) | Keep the trusted client IP regression in CI. |
| NFR-19 | TC-72 | Node CI enforces 80% statement coverage per backend file across unit and PostgreSQL integration tests, with a separate 80% unit-only statement check for input and passwords. Maven enforces 80% aggregate Java line coverage across its tests, and Spring CI uploads HTML and XML reports. [Verification commands](../README.md#prototype-verification) | Expand standalone unit coverage beyond input and passwords and attach the results for the submitted commit. Finish open Must checks within the scoped prototype. |

## Security and misuse cases

| SRS case | Verified behavior and remaining evidence |
| --- | --- |
| AC-1 · TC-09 | Chromium checks workspace and event read access for six role and ownership cases. PostgreSQL integration tests verify permission denials and actor, action, target, outcome, and source IP on the corresponding audit records. The Spring-enabled browser suite repeats the role matrix. |
| AC-2 · TC-05, TC-63, TC-71 | Lockout, adaptive password hashing, failure logging, and login limits have regression tests. Preserve these when migrating authentication. |
| AC-3 · TC-70 | The [P-3 roster API test](../tests/browser/mvp-api.spec.js) checks HTTP 401/403, denial audit rows, and allowed roster fields. The report and audit-log endpoints in the full protocol belong to the full-system scope. |
| AC-4 · TC-02, TC-28, TC-60, TC-71 | Duplicate emails and registrations are rejected, and test users are rate limited. Sustained load evidence remains open. |
| AC-5 · TC-65 | Server validation, parameterized PostgreSQL queries, framework request controls, and a passive scan cover parts of the case. The full defensive form verification set remains open. |
| AC-6 · TC-27, TC-31 | Registration tests and the controlled load harness verify capacity, uniqueness, and FIFO promotions on the current implementation. |
| AC-7 · TC-58 | The runtime role is append-only for audit entries. The full-system audit viewer is deferred, and denial coverage and one-year retention evidence remain open. |
| AC-8 · TC-14, TC-50 | Concurrent submissions enforce the five-pending-event limit, and the queue filters by organizer. Booking release for rejected and cancelled events is full-system scope. |

## Participant usability and manual accessibility

Use consenting first-time student participants and fictional accounts in an isolated demo. Start each participant on Explore with a test account already signed in. Give one task: find the named event and register. Start timing when the task is given and stop when the participant reaches the confirmation. Record completion, elapsed seconds, and where they hesitated. Count all attempts when evaluating whether at least 90% completed in under two minutes.

For manual accessibility, use a keyboard at 360 px and desktop widths and repeat key tasks with a screen reader. Check the skip link, registration and waitlist labels, approval form error focus, status announcements, and cancellation confirmation. Verify contrast and zoom on the homepage, attendee views, and admin views. Record the browser, assistive technology, and result for each check. Browser automation provides repeatable regression evidence. Participant timing and screen-reader observations are still open.

## Architecture conformance

This matrix traces scoped implementation decisions to SRS requirements, SAD components, SADD elements, code, and verification. The [functional](#functional-requirements) and [nonfunctional](#nonfunctional-requirements) tables retain requirement-level details. **Conforms** refers to the scoped architectural element in its row. **Partial**, **Deviation**, and **Not Implemented** record gaps against the documented design.

### Application structure and access

| SRS | SAD component or decision | SADD design | Source | Verification | Status and implication |
| --- | --- | --- | --- | --- | --- |
| NFR-13 | D1 · Modular monolith | One Spring deployable with feature packages | [Spring entry point](../backend/src/main/java/edu/umd/cems/TerrapinEventsApplication.java) | [ArchUnit](../backend/src/test/java/edu/umd/cems/ArchitectureTest.java) | **Conforms** for the MVP backend. CI rejects cycles between Spring feature packages. |
| NFR-10, NFR-13 | D2 · Three-tier layers | Presentation, application, and data tiers | [Server actions](../app/actions.js) · [Spring packages](../backend/src/main/java/edu/umd/cems/) | [Next.js dependency rules](../.dependency-cruiser.cjs) · [ArchUnit](../backend/src/test/java/edu/umd/cems/ArchitectureTest.java) | **Partial.** Next.js provides presentation and Spring provides application services. CI checks downward dependencies and controller boundaries. |
| FR-1–9, NFR-9, NFR-18 | Authentication & Access Control, D6 · Stateless instances and shared sessions | AuthenticationService, SessionConfig, password encoder, access filter | [Authentication service](../backend/src/main/java/edu/umd/cems/identity/AuthenticationService.java) · [Password verification](../backend/src/main/java/edu/umd/cems/identity/StoredPasswords.java) · [Session grants](../backend/sql/identity-grants.sql) · [Rate limiter](../backend/src/main/java/edu/umd/cems/ratelimit/RateLimitService.java) | [Authentication tests](../backend/src/test/java/edu/umd/cems/AuthenticationHttpTest.java) · [Rate limit tests](../backend/src/test/java/edu/umd/cems/RateLimitHttpTest.java) · [Browser role matrix](../tests/browser/role-visibility.spec.js) | **Partial.** Instances share sessions and counters in PostgreSQL. The implementation uses application-managed JDBC sessions and Argon2id with legacy scrypt verification. The SADD specifies Spring Session JDBC and bcrypt. |
| FR-9, FR-62 | QA-03 · Access control and audit | SADD Table 6 · Intercepting Filter and fail-safe defaults | [Action policy](../app/action-policy.js) · [Spring route restrictions](../backend/src/main/java/edu/umd/cems/security/) · [Audit SQL](../backend/sql/audit-grants.sql) | [Action policy test](../tests/action-policy.test.js) · [Spring audit test](../backend/src/test/java/edu/umd/cems/IngressAuditHttpTest.java) | **Conforms** for protected MVP actions. Unknown actions are denied and audited with a fixed label. Spring and PostgreSQL check permissions at their own boundaries. |
| FR-26, FR-31, FR-35, NFR-15 | D7 · React SPA and REST/JSON | Feature pages, API client and DTOs | [React pages](../app/page.js) · [Server actions](../app/actions.js) · [Public REST routes](../app/api/) | [API contract tests](../tests/browser/mvp-api.spec.js) · [Accessibility checks](../tests/browser/accessibility.spec.js) | **Deviation.** Next.js server-rendered pages and server actions handle most interactions. Registration, cancellation, and roster have public REST contracts. Browser clients depend on those routes and the server-rendered UI. |
| FR-62–63, NFR-11 | Audit Logger | Append-only AuditLogService and administrator audit viewer | [Audit service](../backend/src/main/java/edu/umd/cems/audit/AuditService.java) · [Ingress audit grants](../backend/sql/audit-grants.sql) · [Approval audit write](../backend/sql/approval-grants.sql) | [Audit integration](../backend/src/test/java/edu/umd/cems/IngressAuditHttpTest.java) · [Recovery evidence](recovery-verification.md) | **Partial.** The MVP records its authentication, approval, role, and access-control actions. A system-administrator log viewer and production retention evidence remain open. |

### Data and event workflows

| SRS | SAD component or decision | SADD design | Source | Verification | Status and implication |
| --- | --- | --- | --- | --- | --- |
| FR-21, FR-24–25 | Calendar & Search, D3 · PostgreSQL | CatalogController, EventSearchService, published-list cache, read DTOs | [Catalog repository](../backend/src/main/java/edu/umd/cems/catalog/CatalogRepository.java) · [Catalog grants](../backend/sql/catalog-grants.sql) · [Event access SQL](../backend/sql/event-reads.sql) | [Catalog HTTP tests](../backend/src/test/java/edu/umd/cems/CatalogHttpTest.java) · [Event read tests](../backend/src/test/java/edu/umd/cems/EventReadHttpTest.java) | **Partial.** The catalog uses Spring Data JPA with restricted views. Other modules use SQL functions. The application-level 60-second list cache and portions of the SADD entity model remain open. |
| NFR-1 | D3 · PostgreSQL, response-time tactic | SADD Table 6 · Event indexes | [Event indexes](../lib/schema.sql) | [Index change and verification](https://github.com/HasnanKhan/CEMS_Terrapin_Events/pull/62) · [Load results](load-verification.md) | **Partial.** The deployed schema indexes status and start, category, venue, and owner and status. The SADD also lists host. Hosted latency still needs a post-migration retest. |
| FR-11–16, FR-48, FR-52 | Event Management and Venue & Resource | EventService, ApprovalService, VenueService, venue-capacity check | [Event service](../backend/src/main/java/edu/umd/cems/event/EventService.java) · [Venue service](../backend/src/main/java/edu/umd/cems/venue/VenueService.java) · [Approval SQL](../backend/sql/approval-grants.sql) | [Event management tests](../backend/src/test/java/edu/umd/cems/EventManagementHttpTest.java) · [Approval tests](../backend/src/test/java/edu/umd/cems/ApprovalHttpTest.java) | **Partial.** Draft, submission, approval, venue selection, and capacity checks are implemented. Publishing also writes one notice for the organizer in the same transaction. Venue administration, resource requests, and conflict handling remain outside the implemented prototype. |
| FR-26–35, FR-37, NFR-4–5 | Registration & Waitlist, D4 · Pessimistic locking | RegistrationService, EventSeatRepository, WaitlistPromotionPolicy, RosterService | [Registration package](../backend/src/main/java/edu/umd/cems/registration/) · [Lock and promotion SQL](../backend/sql/registration-grants.sql) · [Schema](../lib/schema.sql) | [Spring registration tests](../backend/src/test/java/edu/umd/cems/RegistrationHttpTest.java) · [P-1 and P-3 REST checks](../tests/browser/mvp-api.spec.js) | **Partial.** The event row provides the lock and a partial unique index prevents duplicate active registrations. FIFO promotion runs in SQL. The shared event row replaces the separate seat entity, and the promotion policy is fixed. |
| NFR-2, NFR-4–5 | D4 · Pessimistic locking | SADD Table 8 · Bounded seat lock | [Spring seat transaction](../backend/sql/registration-grants.sql) · [Local event lock](../lib/event/seat-lock.js) | [REST contention check](../tests/browser/mvp-api.spec.js) | **Deviation.** Event-row waits time out after 1 second with an explicit busy message. Table 8 specifies 1.5 seconds. The shorter wait lets the user retry sooner after confirmed contention. |
| FR-39–40, FR-45, NFR-7–8 | Notifications, D5 · Transactional outbox | NotificationService, OutboxMessage, worker and retry policy | [Transaction notification writes](../backend/sql/registration-grants.sql) · [Inbox service](../backend/src/main/java/edu/umd/cems/notification/InboxService.java) | [Browser promotion and inbox](../tests/browser/mvp.spec.js) · [Inbox tests](../backend/src/test/java/edu/umd/cems/InboxHttpTest.java) | **Partial.** Approval and seat changes commit with simulated in-app notifications. The page calls the inbox service, which delegates to Spring in production. A durable outbox, asynchronous retries, and delivered-outbox retention remain open. |
| FR-1–6, FR-39–40, FR-45 | D8 · External service adapters | IdentityProvider, NotificationChannel, simulated delivery adapter | [Local credential service](../backend/src/main/java/edu/umd/cems/identity/AuthenticationService.java) · [In-app channel](../lib/notification/channel.js) · [Delivery function](../lib/schema.sql) | [Channel unit test](../tests/notification-channel.test.js) · [Spring approval test](../backend/src/test/java/edu/umd/cems/ApprovalHttpTest.java) | **Partial.** Spring and local Node operations share the same transactional in-app delivery function. Java provider interfaces and external delivery remain open. |
| FR-55–61 | Check-In and Reporting | CheckInService, ReportService, and CsvExporter | Outside the scoped prototype | No prototype verification | **Not Implemented.** These features remain in the full-system scope. |

### Deployment and recovery

| SRS | SAD component or decision | SADD design | Source | Verification | Status and implication |
| --- | --- | --- | --- | --- | --- |
| NFR-3, NFR-10, NFR-16 | SAD §3.2.4 · HTTPS entry point and two application instances | Nginx, Docker Compose, PostgreSQL | [Compose topology](../compose.demo.yml) · [Nginx upstreams](../deploy/compose/nginx.conf) · [Demo script](../scripts/compose-demo.sh) | [Docker verification instructions](../backend/README.md#docker-compose-demo) | **Conforms** for the local prototype. Both Spring containers served traffic, one continued serving after the other stopped, and both served again after restart. This is a local failover check. |
| NFR-3, NFR-10, NFR-16 | SAD §3.2.4 · Hosted entry point and data tier | Nginx HTTPS and PostgreSQL | [Vercel manifest](../vercel.json) · [Spring Dockerfile](../backend/Dockerfile) · [Readiness route](../app/api/health/route.js) | [Production deployment](https://vercel.com/hasnankhans-projects/cemsterrapinevents/FGWAAMzGPafgSDWg9SdM2NBJHiU7) · [Spring deployment spec](../tests/browser/spring-deployment.spec.js) | **Deviation.** Vercel terminates public TLS and uses a private service binding for Spring. Neon manages PostgreSQL. The providers operate ingress and the database. Failover for two app instances was verified in local Compose. |
| NFR-18 | Scheduler and request limits | SADD Table 6 · Daily housekeeping | [Vercel schedule](../vercel.json) · [Spring cleanup SQL](../backend/sql/maintenance-grants.sql) | [Spring cleanup test](../backend/src/test/java/edu/umd/cems/CleanupHttpTest.java) | **Partial.** The daily Vercel job removes expired sessions and stale counters through Spring. Delivered-outbox cleanup remains open. |
| NFR-6 · Should | SAD QA-09 · Nightly backups to separate storage | SADD recovery from nightly backup | [Backup workflow](../.github/workflows/db-backup.yml) · [Encrypted dump script](../scripts/create-db-backup.sh) | [Disposable restore](recovery-verification.md#scheduled-logical-backups) · [Disabled production run](https://github.com/HasnanKhan/CEMS_Terrapin_Events/actions/runs/46276108166) | **Partial.** The encrypted restore passed with fictional records. The production schedule is disabled for the course demo. |

Record the team’s approval of significant design changes in the submission packet.

### Design principles

| Principle | What the source supports |
| --- | --- |
| Single Responsibility | [RegistrationController](../backend/src/main/java/edu/umd/cems/registration/RegistrationController.java) handles HTTP mapping. [RegistrationService](../backend/src/main/java/edu/umd/cems/registration/RegistrationService.java) handles the operation and [RegistrationRepository](../backend/src/main/java/edu/umd/cems/registration/RegistrationRepository.java) calls the database function. |
| Open/Closed | The service boundary is explicit. The FIFO selection remains fixed in [registration SQL](../backend/sql/registration-grants.sql), so the SADD's pluggable promotion policy is a design gap. |
| Liskov Substitution | The scoped implementation relies on composition. The SADD's optional identity and notification provider substitutions have no implemented pair to demonstrate. |
| Interface Segregation | Separate [registration and roster controllers](../backend/src/main/java/edu/umd/cems/registration/) and [role-specific SQL capabilities](../backend/sql/) give callers narrow operations. |
| Dependency Inversion | [CatalogService](../backend/src/main/java/edu/umd/cems/catalog/CatalogService.java) depends on the [CatalogRepository interface](../backend/src/main/java/edu/umd/cems/catalog/CatalogRepository.java). The identity and notification adapter interfaces from the SADD remain open. |

The major patterns demonstrated are repository, controller/service separation, Spring Security filter chains, pessimistic locking, and transactional updates. The matrix identifies portions of the design that remain partial, including the durable outbox and interchangeable adapters.

## Final baseline checks

| PA5 item | Available evidence |
| --- | --- |
| Deployed app and representative demonstration | [Live site](https://cemsterrapinevents.vercel.app) · [Presentation guide](live-demo.md) · Production smoke checks recorded above |
| Source, backend, configuration, and README | [Public GitHub repository](https://github.com/HasnanKhan/CEMS_Terrapin_Events) · [Repository map](../README.md#repository-map) |
| Traceability and test evidence | [Architecture matrix](#architecture-conformance) · [Requirements results](#functional-requirements) · [Quality results](#nonfunctional-requirements) |
| Code dependencies, generated files, and managed services | [Dependency and provenance notes](README.md#dependencies-and-generated-files) · [Vercel routing](../vercel.json) · [Neon configuration](../neon.ts) |
| Architecture and detailed design documents | [SAD (PDF)](SAD.pdf) · [SADD (PDF)](SADD.pdf). See the [architecture matrix](#architecture-conformance) for differences between the documented design and the hosted implementation. |
| Grading attachments and submission | Confirm the separate Canvas rubric and outline, presentation materials, and upload. The repository-access PDF identifies the public GitHub commit and its verification runs. |

## Defect and follow-up log

| Finding | Disposition |
| --- | --- |
| Administrator roster access covered published events only. | Added a role-checked directory that includes all event statuses. |
| One demo account retained a legacy scrypt hash. | Verified the existing bootstrap password and upgraded its hash in production Neon. Confirmed zero legacy hashes afterward. |
| Event-card links had mismatched visible and accessible names. | Fixed and verified through a browser regression and follow-up automated scan. |
| A stale My Events form could cancel a replacement registration or release a newly promoted seat under the old waitlist label. | The UI now cancels by registration ID and verifies the displayed status under the event lock. Chromium checks that both stale requests leave the current seat intact. [Regression test](../tests/browser/mvp-api.spec.js) |
| The load verifier rejected the cancellation form's new hidden status field. | The verifier now submits the browser's native form data, including the status, and still checks each FIFO promotion. [Load verifier](../scripts/load-test.mjs) |
| Homepage color contrast requires manual review. | Open in the accessibility acceptance checks. |
| Operational retention, restore, and application security evidence are incomplete. | Open in the nonfunctional acceptance checks. |
| A failed sign-in cleared the email field and made retrying unnecessarily tedious. | Validation now preserves email and signup name while clearing the password. [Browser verification](../tests/browser/action-feedback.spec.js) |
| Going back from a roster detail lost the administrator's place, and the roster heading could intercept clicks on the back link. | Roster links carry the originating page through to the back link, and the heading has separate spacing. [Browser verification](../tests/browser/role-visibility.spec.js) |
| Restricted workspaces and unavailable event or roster pages lacked a top-level heading. | Standalone messages use a level-one heading, and messages under workspace titles use the appropriate lower level. [Browser verification](../tests/browser/role-visibility.spec.js) |
