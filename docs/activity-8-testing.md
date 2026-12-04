# Activity 8 — Testing `POST /sessions` and Automating Testing in CI

## 1. Test Plan Extract (`POST /sessions`)

### Scope — What Will Be Tested
- **Request validation**: Required fields (`studentId`, `college`, `tool`), positive numeric `studentId` parsing, and matching the requested `college` to the student's registered college (`400 Bad Request`).
- **Entity lookup**: Student existence in `students` and learning tool existence in `tools` (`404 Not Found`).
- **Account validation gate**: Rejecting `PENDING` and `SUSPENDED` student accounts while allowing `VALIDATED` accounts (`409 Conflict`).
- **License capacity enforcement**: Enforcing each college's configured concurrent session limit (`5` to `100` sessions) via PostgreSQL counts (`REQUESTED`, `APPROVED`, `ACTIVE` statuses only; excluding `COMPLETED` and `REJECTED`) and atomic Redis reservation (`college:<collegeId>:active-sessions`).
- **Transactional persistence & rollback**: Persisting new rows in `tool_sessions` (`status = 'REQUESTED'`) and `session_event_outbox` (`payload` JSONB), and releasing the Redis reservation on transaction rollback.
- **Database constraints**: Verifying Flyway V3 check constraint `chk_college_license_capacity` (`BETWEEN 5 AND 100`).

### Out of Scope — What Will Not Be Tested
- **Asynchronous Kafka publishing**: `SessionEventOutboxPublisher` (`@Profile("!test")`, `@Scheduled`) delivery to the `session-requested` Kafka topic and downstream consumer deduplication.
- **Frontend UI**: React form rendering and browser interactions in `frontend/`.
- **Tool container provisioning**: Launching actual hosted tool sessions (e.g., MATLAB, AutoCAD, ArchiCAD) after a request is accepted.
- **Authentication & authorization**: Caller identity tokens (JWT/OAuth2/SSO), which are not yet implemented on `POST /sessions`.
- **Load/stress testing**: High-concurrency throughput benchmarking beyond functional atomic reservation checks.

### Test Environment (Containers)
- **PostgreSQL (`postgres:17`)**: Runs on port `5432` (`rp_cloud_labs`), initialized with Flyway migrations `V1`–`V4`.
- **Flyway (`redgate/flyway:10`)**: Applies SQL schema migrations from `db/migration` before tests run.
- **Redis (`redis:7-alpine`)**: Runs on port `6379` for atomic Lua script capacity reservation (`RESERVE_CAPACITY`).
- **Application / Test Runner**: Java 21 + Spring Boot 4.1.2 running JUnit 5 tests via Maven Surefire (`mvn test` for unit/WebMvc tests) and Maven Failsafe (`mvn verify` for integration tests against containerized PostgreSQL & Redis) inside GitHub Actions (`ubuntu-latest`).

### Entry and Exit Criteria
- **Entry Criterion**: `api` compiles cleanly, Docker Compose starts healthy `postgres` and `redis` containers, and Flyway migrations `V1`–`V4` complete with exit code `0`.
- **Exit Criterion**: All automated unit tests (`*Tests`) and container-backed integration tests (`*IT`) pass (`0` failures, `0` errors, `0` skipped assertions) in CI (`mvn -B verify`), and a deliberate test-breaking change is confirmed to fail the pipeline (red) before being reverted (green).

---

## 2. Testing Strategy

### Testing Levels
| Level | Applied? | Scope & Rationale |
| --- | --- | --- |
| **Unit Testing** | **Yes** | Tests `ToolSessionController` + `ApiExceptionHandler` (`ToolSessionControllerTests`) and `ToolSessionService` (`ToolSessionServiceTests`) in isolation using mocked `JdbcTemplate` and `StringRedisTemplate`. Provides fast (<2 s) verification of validation logic, decision rules, boundary values, and rollback registration without requiring containers. |
| **Integration Testing** | **Yes** | Tests the real `POST /sessions` HTTP endpoint via `@SpringBootTest` + `MockMvc` (`ToolSessionEndpointIT`) wired to real PostgreSQL (Flyway schema) and Redis containers. Necessary because `ToolSessionService` relies on PostgreSQL-specific SQL (`RETURNING session_id`, `?::jsonb`), DB check constraints (`BETWEEN 5 AND 100`), and Redis Lua scripting (`RESERVE_CAPACITY`) that H2/mocks cannot faithfully validate. |
| **System Testing** | **Partial (Smoke)** | CI builds the full API Docker image and boots `postgres`, `redis`, `kafka`, `flyway`, and `api` together via `docker compose up -d`. Full end-to-end UI + Kafka + hosted-tool system testing is deferred until tool-host consumers and authentication exist. |

### Testing Types
| Type | Applied? | Rationale |
| --- | --- | --- |
| **Functional Testing** | **Yes (Primary)** | Directly verifies the business specification of `POST /sessions`: valid session requests (`200`), malformed/mismatched payloads (`400`), missing entities (`404`), unvalidated accounts (`409`), and license capacity limits (`409`). |
| **Security Testing** | **Minimal (Input checks)** | Verifies input sanitization/validation (rejecting malformed `studentId` and college-spoofing mismatches). Full authentication, authorization, and penetration testing are deferred until auth is implemented. |
| **Performance Testing** | **No (Deferred)** | Redis Lua caching avoids repeated PostgreSQL `COUNT(*)` queries on cache hits, which is verified functionally; formal concurrency/load testing (e.g., JMeter/k6) is deferred to a dedicated performance milestone. |

---

## 3. Test Cases for `POST /sessions`

| Test Case ID | Description | Preconditions | Input (`POST /sessions` JSON) | Expected Result |
| --- | --- | --- | --- | --- |
| **TC-01** | Valid session request for a validated student within college license capacity | College `College of Science and Technology` exists (`license_capacity = 5`); student `20240001` exists with `account_status = 'VALIDATED'` in that college; tool `MATLAB` exists; active sessions count is `0` (`< 5`). | `{"studentId":"20240001","college":"College of Science and Technology","tool":"MATLAB"}` | HTTP `200 OK`; JSON `{"success":true,"status":"REQUESTED","message":"Your session request has been received."}`; new `tool_sessions` row (`REQUESTED`) and `session_event_outbox` row created; Redis counter incremented to `1`. |
| **TC-02** | Reject malformed or non-numeric `studentId` | Service is running. | `{"studentId":"abc-123","college":"College of Science and Technology","tool":"MATLAB"}` | HTTP `400 Bad Request`; JSON `{"success":false,"status":"REJECTED","message":"Student ID must be a positive number."}`; no DB row or Redis change. |
| **TC-03** | Reject request when requested college does not match student's registered college | Student `20240001` is registered to `College of Science and Technology` (`VALIDATED`); `College of Business and Economics` also exists. | `{"studentId":"20240001","college":"College of Business and Economics","tool":"MATLAB"}` | HTTP `400 Bad Request`; JSON `{"success":false,"status":"REJECTED","message":"The requested college does not match the student's registered college."}`. |
| **TC-04** | Reject request for an unknown student ID | No student exists with `student_id = 99999999`. | `{"studentId":"99999999","college":"College of Science and Technology","tool":"MATLAB"}` | HTTP `404 Not Found`; JSON `{"success":false,"status":"REJECTED","message":"Student account was not found."}`. |
| **TC-05** | Reject request for an unknown learning tool | Student `20240001` is `VALIDATED`; no tool named `UnknownTool` exists in `tools`. | `{"studentId":"20240001","college":"College of Science and Technology","tool":"UnknownTool"}` | HTTP `404 Not Found`; JSON `{"success":false,"status":"REJECTED","message":"Learning tool was not found."}`. |
| **TC-06** | Reject request when student account is not validated (`PENDING` / `SUSPENDED`) even with capacity available | Student `20240002` exists with `account_status = 'PENDING'`; college has capacity `5` and `0` active sessions. | `{"studentId":"20240002","college":"College of Science and Technology","tool":"MATLAB"}` | HTTP `409 Conflict`; JSON `{"success":false,"status":"REJECTED","message":"The student account is not validated."}`; no session inserted; Redis counter unchanged. |
| **TC-07** | Reject request when college concurrent-session capacity is exhausted | Student `20240001` is `VALIDATED`; college has `license_capacity = 5` and already has `5` sessions in `REQUESTED`/`APPROVED`/`ACTIVE` statuses. | `{"studentId":"20240001","college":"College of Science and Technology","tool":"MATLAB"}` | HTTP `409 Conflict`; JSON `{"success":false,"status":"REJECTED","message":"The college has no remaining license capacity."}`; no new session inserted. |
| **TC-08** | Allow request when `COMPLETED` / `REJECTED` sessions exist and capacity-consuming sessions are below limit | Student `20240001` is `VALIDATED`; college has `license_capacity = 5` with `4` `ACTIVE` sessions and `3` `COMPLETED`/`REJECTED` sessions. | `{"studentId":"20240001","college":"College of Science and Technology","tool":"MATLAB"}` | HTTP `200 OK`; JSON `{"success":true,"status":"REQUESTED",...}`; active count increments from `4` to `5`. |

---

## 4. Equivalence Partitioning (EP) & Boundary Value Analysis (BVA)

Each college license allows between **5 and 100** concurrent sessions (`chk_college_license_capacity CHECK (license_capacity BETWEEN 5 AND 100)`).

### 4A. Equivalence Partitions for College Concurrent-Session Limit & Count

| Parameter | Partition ID | Range / Condition | Classification | Expected Behavior |
| --- | --- | --- | --- | --- |
| Configured `license_capacity` | **EP-1** | `< 5` (e.g., `<= 4`) | Invalid | Rejected by PostgreSQL constraint `chk_college_license_capacity` |
| Configured `license_capacity` | **EP-2** | `5 .. 100` | Valid | Accepted by PostgreSQL; enforced by `POST /sessions` |
| Configured `license_capacity` | **EP-3** | `> 100` (e.g., `>= 101`) | Invalid | Rejected by PostgreSQL constraint `chk_college_license_capacity` |
| Active concurrent sessions (`activeCount`) | **EP-4** | `< 0` | Invalid | Impossible under `COUNT(*)` / monotonic Redis counter; never valid |
| Active concurrent sessions (`activeCount`) | **EP-5** | `0 <= activeCount < license_capacity` (e.g., `0..4` for cap `5`, `0..99` for cap `100`) | Valid (capacity available) | `POST /sessions` succeeds (`200 OK`, `REQUESTED`) and increments count by `1` |
| Active concurrent sessions (`activeCount`) | **EP-6** | `activeCount >= license_capacity` (e.g., `>= 5` for cap `5`, `>= 100` for cap `100`) | Invalid / Exhausted | `POST /sessions` rejected (`409 Conflict`: `"The college has no remaining license capacity."`) |

### 4B. Boundary Value Analysis (BVA) — Lower (`5`) & Upper (`100`) Boundaries

| Boundary | Test Value | Context | Expected Result | Automated Test Coverage |
| --- | --- | --- | --- | --- |
| Below min (`5 - 1`) | **`4`** | `license_capacity = 4` in PostgreSQL | DB rejects insert/update (`chk_college_license_capacity` violation) | `ToolSessionEndpointIT` |
| Below min (`5 - 1`) | **`4`** | `activeCount = 4` when `license_capacity = 5` | `POST /sessions` succeeds (`200 OK`); count becomes `5` | `ToolSessionServiceTests`, `ToolSessionEndpointIT` |
| At min (`5`) | **`5`** | `license_capacity = 5` in PostgreSQL | DB accepts `license_capacity = 5` | `ToolSessionEndpointIT` |
| At min (`5`) | **`5`** | `activeCount = 5` when `license_capacity = 5` | `POST /sessions` fails (`409 Conflict` — capacity exhausted) | `ToolSessionServiceTests`, `ToolSessionEndpointIT` |
| Above min (`5 + 1`) | **`6`** | `license_capacity = 6` with `activeCount = 5` | `POST /sessions` succeeds (`200 OK`); count becomes `6` | `ToolSessionServiceTests`, `ToolSessionEndpointIT` |
| Above min (`5 + 1`) | **`6`** | `activeCount = 6` when `license_capacity = 5` | `POST /sessions` fails (`409 Conflict` — capacity exhausted) | `ToolSessionServiceTests` |
| Below max (`100 - 1`) | **`99`** | `activeCount = 99` when `license_capacity = 100` | `POST /sessions` succeeds (`200 OK`); count becomes `100` | `ToolSessionServiceTests`, `ToolSessionEndpointIT` |
| At max (`100`) | **`100`** | `license_capacity = 100` in PostgreSQL | DB accepts `license_capacity = 100` | `ToolSessionEndpointIT` |
| At max (`100`) | **`100`** | `activeCount = 100` when `license_capacity = 100` | `POST /sessions` fails (`409 Conflict` — capacity exhausted) | `ToolSessionServiceTests`, `ToolSessionEndpointIT` |
| Above max (`100 + 1`) | **`101`** | `license_capacity = 101` in PostgreSQL | DB rejects insert/update (`chk_college_license_capacity` violation) | `ToolSessionEndpointIT` |
| Above max (`100 + 1`) | **`101`** | `activeCount = 101` when `license_capacity = 100` | `POST /sessions` fails (`409 Conflict` — capacity exhausted) | `ToolSessionServiceTests` |

---

## 5. Decision Table

Conditions evaluated by `POST /sessions` for a valid request payload (existing student, matching college, existing tool):
1. **Account validated?** (`Yes` = `account_status == 'VALIDATED'`; `No` = `PENDING` or `SUSPENDED`)
2. **College has capacity?** (`Yes` = `active_count < license_capacity`; `No` = `active_count >= license_capacity`)

| Rule | Account validated? | College has capacity? | Expected Result | HTTP Status | Response Body & Side Effects |
| --- | --- | --- | --- | --- | --- |
| **R1** | **Yes** | **Yes** | **Allow (`REQUESTED`)** | `200 OK` | `{"success":true,"status":"REQUESTED","message":"Your session request has been received."}`; Redis counter incremented; `tool_sessions` and `session_event_outbox` rows inserted. |
| **R2** | **Yes** | **No** | **Reject (No Capacity)** | `409 Conflict` | `{"success":false,"status":"REJECTED","message":"The college has no remaining license capacity."}`; no DB rows inserted. |
| **R3** | **No** | **Yes** | **Reject (Unvalidated Account)** | `409 Conflict` | `{"success":false,"status":"REJECTED","message":"The student account is not validated."}`; Redis is not queried/incremented; no DB rows inserted. |
| **R4** | **No** | **No** | **Reject (Unvalidated Account)** | `409 Conflict` | `{"success":false,"status":"REJECTED","message":"The student account is not validated."}`; account check executes before capacity check, failing fast with no DB/Redis writes. |
