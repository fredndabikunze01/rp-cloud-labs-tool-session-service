# RP-Cloud Labs — Tool-Session Service

## Project Overview

RP-Cloud Labs is a platform proposed by Rwanda Polytechnic to provide students and lecturers with browser-based access to hosted learning tools without requiring local software installation.

The Tool-Session Service is responsible for processing student requests for learning tools, validating student accounts, checking available college software license capacity, and recording tool sessions.

## Objectives

- Enable students to request access to hosted learning tools.
- Validate student accounts before granting access.
- Check college license capacity before approving requests.
- Record and track tool sessions.
- Support consistent access to learning tools across different colleges.

## Scope

This project focuses on developing, testing, deploying, and maintaining the Tool-Session Service as part of RP-Cloud Labs.

## Technologies and Tools

- GitHub and GitHub Actions
- Docker
- Kubernetes
- Redis
- Apache Kafka
- Flyway
- A suitable backend framework and database

## Team Collaboration

Team members will work on separate feature branches. Changes will be submitted through pull requests and reviewed before merging into the main branch.

## Expected Outcome

A working Tool-Session Service that processes tool-session requests and checks license availability reliably.

## Tool-Session API

### `POST /sessions`

Creates a tool-session request when the student account is validated and the
student's college has an available license.

```http
POST /sessions
Content-Type: application/json
```

```json
{
  "studentId": "20240001",
  "college": "College of Science and Technology",
  "tool": "MATLAB"
}
```

A successful request returns HTTP `200` with status `REQUESTED`. Missing or
malformed fields return `400`; unknown students or tools return `404`;
unvalidated accounts and exhausted license capacity return `409`. The request's
college must match the student's registered college. The student and tool must
already exist in the database.

Capacity is consumed by sessions in `REQUESTED`, `APPROVED`, or `ACTIVE` status.
Configured college capacity must be between 5 and 100 sessions.

### Redis and Kafka

Redis stores the per-college count under
`college:<collegeId>:active-sessions`. The service reads the count from
PostgreSQL only when that Redis key is missing, then uses an atomic Redis script
to reserve capacity and increment the cached count. Cache hits avoid repeating
the database count query on every request. If the database insert fails after a
reservation, the service decrements the counter before returning the error.

Each successful session insert and its `SessionRequested` event are recorded
in the same PostgreSQL transaction using the outbox table. A scheduled
publisher sends pending event JSON to the `session-requested` Kafka topic and
marks it published. Events include `studentId`, `collegeId`, `sessionId`, and an
ISO-8601 `timestamp`. Outbox delivery is at-least-once, so consumers should
deduplicate by `sessionId`.

The local Compose configuration provides the database, Redis, and Kafka
endpoints. Database credentials are development defaults and must be replaced
with managed secrets before deployment. This endpoint currently validates the
database account status but does not authenticate the caller; authentication
and authorization remain necessary before production use.

## Activity 7 Coordination

Suggested work items for the group's task board:

| Work item | Priority | Status |
| --- | --- | --- |
| Implement account and college validation | High | In progress |
| Add atomic Redis capacity reservation | High | In progress |
| Add transactional session event outbox and Kafka publisher | High | In progress |
| Add endpoint and integration tests | High | Planned |
| Review migrations, API contract, and deployment configuration | High | Planned |

Assign an owner and update status in the group's actual task board. The key
coordination risks to review are overlapping edits to the database/API contract
and merging Redis/Kafka changes before their dependencies are ready. A shared
task board plus pull-request review can surface both early. Record the actual
reviewers, owners, and risks prevented from your team's work; this repository
does not fabricate PR reviews or group activity evidence.
