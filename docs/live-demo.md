# Live presentation guide

[Open Terrapin Events](https://cemsterrapinevents.vercel.app) · [Live workflow](#live-workflow) · [Find source files](README.md) · [Traceability matrix](prototype-verification.md#architecture-conformance)

Use the live site as the main demo. Keep the administrator and attendee in separate browser profiles so their sessions stay distinct. Share a window after signing in. Use the fictional credentials distributed privately by the team.

## 30-minute presentation

| Time | Show |
| --- | --- |
| 3 min | Explain the campus event problem, target roles, and prototype scope. Point out that notifications are simulated through the in-app inbox. |
| 5 min | Walk through the hosted request path and the SAD deployment diagram. Explain where Vercel, Next.js, Spring Boot, and Neon fit. |
| 9 min | Run the administrator and attendee workflows below. Trace one transition to the implementation. |
| 7 min | Open the conformance matrix and demonstrate the tests behind concurrency, access control, and failover. Explain what each test establishes and where it ran. |
| 4 min | Discuss the design trade-offs, significant deviations, and lessons learned. |
| 2 min | Reserve time for questions. |

## Live workflow

Complete these checks before presenting.

- Check the health endpoint and sign in with both fictional demo accounts in separate browser profiles. [Health](https://cemsterrapinevents.vercel.app/api/health) · [Sign-in page](https://cemsterrapinevents.vercel.app/?view=login)
- Confirm that Approvals contains a pending event with an open deadline. Have an organizer submit a fictional draft if the queue is empty. Save it for the demo. [Approval queue](https://cemsterrapinevents.vercel.app/?view=queue)
- Pick a published event with a seat that the attendee can register for if you need a fallback. Rehearse writes against isolated data.

| On screen | Explain |
| --- | --- |
| As the administrator, open **Approvals** and publish the prepared fictional event. | FR-16 moves the event from Pending to Published. Spring checks the reviewer’s role. PostgreSQL commits the status, organizer’s inbox notice, and audit record together. [Approval service](../backend/src/main/java/edu/umd/cems/event/ApprovalService.java) · [Approval function](../backend/sql/approval-grants.sql) |
| Find the published event in **Explore**. As the student, register and open **My events** and **Inbox**. | FR-26–30, FR-37, FR-39 and FR-45. The Next.js adapter calls Spring. PostgreSQL locks the event row and writes the registration and simulated notification in the same transaction. [Registration service](../backend/src/main/java/edu/umd/cems/registration/RegistrationService.java) · [Registration SQL](../backend/sql/registration-grants.sql) |
| As the administrator, open the event roster. Show the student view of the same event. | The roster returns attendee data only to an administrator or the owning organizer. Show the role-and-ownership test for the full access matrix. [Roster service](../backend/src/main/java/edu/umd/cems/registration/RosterService.java) · [Browser role matrix](../tests/browser/role-visibility.spec.js) |

If the approval queue is empty, use a published event for the attendee workflow and show the draft-to-published transition with the [Spring approval integration test](../backend/src/test/java/edu/umd/cems/ApprovalHttpTest.java). Keep the [waitlist promotion workflow](../tests/browser/mvp.spec.js) available for the cancellation and promotion sequence.

## Architecture and validation to show alongside the site

- **Hosted request path.** The browser reaches Vercel over HTTPS. Next.js renders the UI and calls a private Dockerized Spring Boot service. Spring reads and writes Neon PostgreSQL. Use the [Vercel manifest](../vercel.json) and [Spring Dockerfile](../backend/Dockerfile) as deployment evidence.
- **Concurrency and authorization.** Open the [registration integration test](../backend/src/test/java/edu/umd/cems/RegistrationHttpTest.java) and the [role-visibility browser test](../tests/browser/role-visibility.spec.js). Explain the event lock, active-registration uniqueness, FIFO promotion, and server-side ownership checks.
- **Local failover.** Show the [Compose topology](../compose.demo.yml), [Nginx upstreams](../deploy/compose/nginx.conf), and [recorded conformance evidence](prototype-verification.md#architecture-conformance). The local test stopped one Spring instance, confirmed the other kept serving requests, and verified both rejoined after restart. Present this as local evidence and describe the hosted routing separately.
- **Recovery evidence.** The encrypted backup and restore passed on a disposable database. Nightly production uploads are disabled for the fictional course demo. [Backup and restore record](recovery-verification.md#scheduled-logical-backups)
- **Design principles and trade-offs.** Use the [design and conformance notes](prototype-verification.md#design-principles) to explain what the code demonstrates and identify where the design’s interfaces or patterns differ.

## Repository evidence for submission

Pin the exact GitHub commit or release tag in the separately submitted repository-access PDF. Link the CI runs for that commit, the conformance matrix, and the live URL. The final package and repository instructions also call for the approved SAD and SADD. Verify instructor access and the Canvas upload separately. The [final baseline checks](prototype-verification.md#final-baseline-checks) record what can be verified from the repository.
