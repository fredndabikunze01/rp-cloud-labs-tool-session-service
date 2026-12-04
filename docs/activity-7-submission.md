# Activity 7 — Team Coordination and Submission Evidence

Repository: `fredndabikunze01/rp-cloud-labs-tool-session-service`  
Feature: `POST /sessions` with PostgreSQL, Redis, and Kafka

## 1. Team roles

This is a proposed role allocation based on the work visible in the repository's
pull requests. Confirm it with all six group members before submitting; change
the role column if the group assigned different roles. GitHub records code
authors and reviewers, but does not by itself prove that a member accepted a
class role.

| Class role / contribution | GitHub member | Evidence or responsibility |
| --- | --- | --- |
| Project manager and integration coordinator | `fredndabikunze01` | Maintains the repository, contributed API tests in PR #6, and reviewed PR #12. |
| Backend developer | `gakurupierre` | Implemented Flyway migrations in PR #11 and the session workflow in PR #12. |
| Tester | `fredndabikunze01` | API/controller test work in PR #6; reviewed PR #12. |
| DevOps engineer | `Prinxe41` | Packaged the API with Docker in PR #10. |
| Frontend/API integration developer | `Mizeroit` | Configured the React-to-API connection in PR #9. |
| Frontend developer | `Diane0780078723` | Student interface work in PR #8. |
| Frontend developer | `ikirezichance` | Student interface work in PR #7. |

There are six learners, so the coordinator and tester roles are shared by one
member in this proposal. Record any lecturer-approved group-size exception if
the class activity is limited to 3–5 learners.

## 2. Task-board entries

The following entries map the completed work to its actual PR owner. Add these
as repository issues and add the issues to the team's GitHub Project. Use the
Project fields `Assignees`, `Priority`, and `Status`; set the statuses to `Done`
after confirming the PRs are merged. Link each issue to its PR.

| Task | Owner | Priority | Status | Evidence |
| --- | --- | --- | --- | --- |
| Define the session API and controller tests | `fredndabikunze01` | High | Done | [PR #6](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/6) |
| Create PostgreSQL tables and Flyway migrations | `gakurupierre` | High | Done | [PR #11](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/11) |
| Validate student account and registered college; create session | `gakurupierre` | High | Done | [PR #12](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/12) |
| Cache and atomically reserve per-college capacity in Redis | `gakurupierre` | High | Done | [PR #12](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/12) |
| Record and publish `SessionRequested` through the Kafka outbox | `gakurupierre` | High | Done | [PR #12](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/12) |
| Package and run the API with Docker Compose dependencies | `Prinxe41` | High | Done | [PR #10](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/10), [PR #12](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/12) |
| Configure the frontend-to-API connection | `Mizeroit` | Medium | Done | [PR #9](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/9) |
| Build the student request interface | `ikirezichance`, `Diane0780078723` | Medium | Done | [PR #7](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/7), [PR #8](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/8) |
| Document `POST /sessions`, Redis, Kafka, and local startup | `gakurupierre` | High | Done | README updated in PR #12 |

### Add the tasks to GitHub Projects

1. Open the repository and select **Projects** → **New project**. Choose a
   board view for the Activity 7 team board.
2. Add or show the fields **Assignees**, **Status**, and **Priority**. Add a
   single-select **Class role** field with `Developer`, `Tester`, `DevOps`, and
   `Project manager` if you want roles visible on the board. Use
   statuses `Todo`, `In Progress`, `In Review`, and `Done`; use priorities
   `High`, `Medium`, and `Low`.
3. Create one repository issue for each task above. Copy the task name into the
   issue title, add its acceptance/evidence details to the issue body, and
   assign the listed GitHub username.
4. Add each issue to the Project. Link the corresponding PR and set its
   priority and status. The implementation PRs are merged, so their completed
   tasks should be `Done`.
5. During future work, each owner creates a branch from updated `main`, commits
   their change, opens a PR, requests a teammate review, addresses feedback,
   and updates the issue status. Close the issue after its PR is merged.

## 3. Pull-request history and review

The Activity 7 feature is in [PR #12](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/12).
GitHub records an approval from `fredndabikunze01`; the PR is closed and its
commit is included in `main`. The database migration dependency was handled in
[PR #11](https://github.com/fredndabikunze01/rp-cloud-labs-tool-session-service/pull/11),
before the session/outbox implementation was merged. Keep these PRs visible as
the review history; do not create substitute reviews or attribute commits to
someone who did not make them.

## 4. Coordination risks and methods

Use these evidence-based examples in the group report, and confirm that the
team agrees they reflect its actual coordination:

1. **Outbox table missing when the Kafka publisher starts.** The publisher and
   session service depend on the Flyway-created outbox table. The schema work
   was merged in PR #11 before the outbox publisher in PR #12, and Compose waits
   for Flyway to complete before starting the API. **Method:** task dependency
   sequencing and pull-request review.
2. **Two simultaneous requests overbooking the college license capacity.**
   Two calls could otherwise read the same old count and both claim the last
   seat. The implementation uses an atomic Redis script; the team also checked
   the capacity boundary by observing the counter reach five and the next
   request return HTTP 409. **Method:** code review and an end-to-end manual
   boundary test.

## 5. Verification and API documentation

The Maven test run completed with 3 tests passing. During the manual check, the
team observed successful session records, non-null outbox `published_at`
values, two messages consumed from the `session-requested` Kafka topic, Redis
`college:2:active-sessions` increasing from 2 to 5, and HTTP 409 when capacity
was full. The API request, response codes, Redis key, Kafka topic, and event
fields are documented in the README's Tool-Session API section.

The manual Kafka console consumer printed the messages, then timed out waiting
for more; it had processed the two available records. The current automated
tests do not cover a full PostgreSQL/Redis/Kafka integration scenario.
