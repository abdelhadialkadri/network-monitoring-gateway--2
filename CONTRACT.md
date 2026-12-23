# NetWatch — Phase 0 Shared Contract

> **Status:** proposed by Student B. Both students must review and agree before either starts coding.
> Once merged into `main`, this contract can only be changed by agreement of both students (open a PR and tell the other).

This document is the written form of `NETWATCH_TEAM_SPLIT.md` section 2 ("Phase 0: the shared contract"), aligned with `NETWATCH_AGENT_SPEC.md`. Where the two source documents disagreed or left a detail open, a decision was made and recorded in section 13. Resolve those decisions with Student A before coding.

---

## 1. Ownership and workflow

| Area | Student A | Student B |
|---|---|---|
| Packages / files | `config/NetWatchProperties`, `config/SchedulingConfig`, `model/`, `repository/`, `dto/`, `service/` (incl. `AlertRules`, `service/event`), `exception/` (advice, `ErrorResponse`, `ErrorWriter`), all `controller/` **except** `AuthController`, `application.yml`, `monitoring-service/pom.xml` | `device-simulator/` (whole project), `security/` **except** `ApiKeyHasher`, `websocket/`, `monitoring/`, `config/WebSocketConfig`, `config/WebMvcConfig`, `controller/AuthController`, `live/index.html`, `nginx/`, `SecurityProperties` (see D-03) |

- Branches: `studentA/<feature>`, `studentB/<feature>`. Merge through pull requests; the other student reviews.
- `git pull` before working. Never change the other student's file without telling them first.
- One folder `netwatch/`, two separate Maven projects (`monitoring-service`, `device-simulator`), no shared module or shared code.
- All measurements are run on one computer.

---

## 2. Data model (exactly 3 tables)

The assignment allows at most three tables, so the current command lives in the `device` row. A device has at most one command in progress. Command history is not stored.

### 2.1 `device`

| Java field | Column | Type | Notes |
|---|---|---|---|
| `id` | `id` | `String` (PK) | chosen by the device, e.g. `NODE-001` |
| `name` | `name` | `String` | display name |
| `apiKeyHash` | `api_key_hash` | `String` | SHA-256 hex of the API key; the plain key is never stored |
| `status` | `status` | `DeviceStatus` | `ONLINE`, `OFFLINE`, `DISCONNECTED` |
| `registeredAt` | `registered_at` | `Instant` | set at registration |
| `lastSeen` | `last_seen` | `Instant` | refreshed on every authenticated device request |
| `commandId` | `command_id` | `Long` (nullable) | 1-based per-device counter; stays set after the command finishes |
| `commandType` | `command_type` | `CommandType` (nullable) | `GET_STATUS`, `RESTART_SIMULATION` |
| `commandStatus` | `command_status` | `CommandStatus` (nullable) | `PENDING`, `SENT`, `DONE`, `FAILED` |
| `commandCreatedAt` | `command_created_at` | `Instant` (nullable) | when the command was issued |

Class: `edu.netwatch.model.Device`. Getters used by B: `getId()`, `getName()`, `getApiKeyHash()`, `getStatus()`, `getLastSeen()`.

### 2.2 `measurement`

| Java field | Column | Type | Notes |
|---|---|---|---|
| `id` | `id` | `Long` (PK, generated) | |
| `deviceId` | `device_id` | `String` | owning device |
| `measuredAt` | `measured_at` | `Instant` | time of the sample |
| `cpuPercent` | `cpu_percent` | `double` | 0..100 |
| `memoryPercent` | `memory_percent` | `double` | 0..100 |
| `bytesReceived` | `bytes_received` | `long` | >= 0 |
| `bytesSent` | `bytes_sent` | `long` | >= 0 |

**Composite index** on (`device_id`, `measured_at`) — name `idx_measurement_device_time`. It supports the history query (`WHERE device_id = ? AND measured_at BETWEEN ? AND ? ORDER BY measured_at DESC LIMIT ?`). The index must be created by JPA (`@Table(indexes = ...)` or `@Index`) so `ddl-auto: update` creates it. Deleting a device deletes its measurements.

### 2.3 `alert`

| Java field | Column | Type | Notes |
|---|---|---|---|
| `id` | `id` | `Long` (PK, generated) | |
| `deviceId` | `device_id` | `String` | owning device |
| `rule` | `rule` | `AlertRule` | `CPU_HIGH`, `MEMORY_HIGH`, `DEVICE_OFFLINE` |
| `value` | `value` | `Double` (nullable) | the reading; `null` for `DEVICE_OFFLINE` |
| `raisedAt` | `raised_at` | `Instant` | |
| `acknowledged` | `acknowledged` | `boolean` | starts `false`; stays open until acknowledged |
| `acknowledgedBy` | `acknowledged_by` | `String` (nullable) | username from JWT `sub` |
| `acknowledgedAt` | `acknowledged_at` | `Instant` (nullable) | |
| `version` | `version` | `Long` | `@Version` optimistic lock; not exposed in JSON |

Deleting a device deletes its alerts.

---

## 3. State machines and business rules

### 3.1 Device status

| Event | Status change | Event published |
|---|---|---|
| Device registers | sets `ONLINE`, `lastSeen = registeredAt` (D-04) | none |
| Any authenticated device request (heartbeat, measurements, batch, commands/next, result) | `lastSeen = now`; if status was `OFFLINE` or `DISCONNECTED`, set `ONLINE` | `DeviceStatusEvent(id, previous, "ONLINE")` only when status actually changed |
| `POST .../disconnect` | sets `DISCONNECTED` | `DeviceStatusEvent(id, previous, "DISCONNECTED")` when previous was not already `DISCONNECTED` |
| `@Scheduled` check every `netwatch.heartbeat-check-interval` | every device with status `ONLINE` and `lastSeen < now - heartbeat-timeout` becomes `OFFLINE`; raise **one** `DEVICE_OFFLINE` alert for that transition | `DeviceStatusEvent(id, "ONLINE", "OFFLINE")` and `AlertRaisedEvent(id, "DEVICE_OFFLINE", null)` |

- `DISCONNECTED` devices are never turned `OFFLINE` by the scheduler and get no OFFLINE alert.
- An `OFFLINE`/`DISCONNECTED` device that sends again becomes `ONLINE` again (D-04).
- Duplicate OFFLINE alerts across two nodes are out of scope; document the limitation in the README.

### 3.2 Command lifecycle

`commandId` is a per-device counter starting at `1`; it never decreases and is not reused (D-07).

```
(no command) --ADMIN sends--> PENDING --device polls--> SENT --device reports SUCCESS--> DONE
                                                             \--device reports FAILED---> FAILED
                                                                   (then a new command may be sent)
```

- "In progress" means `PENDING` or `SENT`. A new command while one is in progress is rejected with **409**.
- Only `PENDING` is returned by `GET .../commands/next`; it becomes `SENT` in the same atomic operation. If there is no `PENDING` command, return **204** with no body.
- The result endpoint changes `SENT -> DONE` (rewired from device result `SUCCESS`) or `SENT -> FAILED` in one atomic conditional UPDATE.
- Result rules (D-14): `commandId` must equal the device's current `commandId`, otherwise **404**. If it matches but the command is `SENT`, it succeeds (**204**). If it matches but is `PENDING`, `DONE` or `FAILED`, it is **409** (in particular, reporting the same command twice is 409).
- `CommandDoneEvent` is published only on the successful `SENT -> DONE/FAILED` transition, with `status` = `SUCCESS` or `FAILED`.
- Sending, polling and reporting must each be **one atomic conditional UPDATE** (or `@Version` equivalent) so parallel requests have exactly one winner. `Alert` acknowledge also relies on `@Version`: two concurrent acknowledgements give one **200** and one **409**.

### 3.3 Alerts

- Raised when `cpuPercent > netwatch.cpu-threshold` (CPU_HIGH) or `memoryPercent > netwatch.memory-threshold` (MEMORY_HIGH). **Strictly greater**: a reading exactly at the threshold raises nothing.
- One measurement may raise both alerts; a case where only memory is high raises only MEMORY_HIGH.
- Each offending measurement raises one alert per offending rule; later acknowledgement does not suppress future alerts (D-06).
- `DEVICE_OFFLINE` alerts have `value = null`; CPU/MEMORY alerts have `value` = the offending reading.
- Alert stays unacknowledged until an operator acknowledges it.

---

## 4. Endpoints

All JSON over HTTP. Request/response bodies use camelCase field names. Timestamps are ISO-8601 UTC strings (e.g. `2026-12-22T10:15:30Z`).

### 4.1 Device-facing (header `X-Device-Key`, except register)

| Method | Path | Request body | Success | Errors |
|---|---|---|---|---|
| POST | `/api/device/register` | `{deviceId, name}` | **201** + `Location: /api/devices/{deviceId}`, body `{deviceId, apiKey}` | 400, 409 |
| POST | `/api/device/{id}/heartbeat` | none | **204** | 401 |
| POST | `/api/device/{id}/measurements` | `{cpuPercent, memoryPercent, bytesReceived, bytesSent, measuredAt?}` | **201**, body `{stored: 1}` | 400, 401 |
| POST | `/api/device/{id}/measurements/batch` | `{measurements: [...]}` | **201**, body `{stored: n}` | 400, 401 |
| GET | `/api/device/{id}/commands/next` | none | **200** `{commandId, command}` or **204** | 401 |
| POST | `/api/device/{id}/commands/{commandId}/result` | `{status: "SUCCESS"\|"FAILED"}` | **204** | 400, 401, 404, 409 |
| POST | `/api/device/{id}/disconnect` | none | **204** | 401 |

Details:

- **Register:** `deviceId` and `name` non-blank (`deviceId` max 64 chars, `name` max 100 chars; invalid -> 400). Duplicate `deviceId` -> 409. `apiKey` is a long random key (Base64 of 32 random bytes) returned once in the response; only its SHA-256 hash is stored.
- **Batch:** `1 <= measurements.size() <= netwatch.max-batch-size` (default 100), otherwise 400. One `@Transactional` unit: if any measurement is invalid (CPU or memory outside 0..100, bytes < 0, missing required fields), the whole batch is rejected with 400 and nothing is stored.
- **`measuredAt`:** optional ISO-8601 `Instant`; when absent/null the server uses the current time. Simulator sends it.
- **Validation error body:** common error JSON (section 5), listing the offending validation message(s) in `message`.
- **`commands/next`:** response 200 body is `{"commandId": 41, "command": "GET_STATUS"}` (`command` is the command type); 204 has no body.
- **Device authentication:** all device endpoints except register must carry `X-Device-Key`. A missing, blank, wrong, or another device's key, or an unknown device ID, gives **401** from `DeviceKeyFilter` before the controller runs (D-02). The 404 listed for heartbeat in the spec is therefore defensive only (the controller may still throw 404 if reached directly in a test).

### 4.2 Operator-facing (header `Authorization: Bearer <jwt>`)

| Method | Path | Role | Success | Errors |
|---|---|---|---|---|
| POST | `/api/auth/login` | public | **200** `{token, expiresIn, role}` | 400, 401 |
| GET | `/api/devices?status=` | OPERATOR, ADMIN | **200** array | 400, 401, 403 |
| GET | `/api/devices/{id}` | OPERATOR, ADMIN | **200** | 401, 403, 404 |
| GET | `/api/devices/{id}/measurements?from=&to=&limit=` | OPERATOR, ADMIN | **200** array, newest first | 400, 401, 403, 404 |
| GET | `/api/alerts?open=true` | OPERATOR, ADMIN | **200** array | 401, 403 |
| POST | `/api/alerts/{id}/acknowledge` | OPERATOR, ADMIN | **200** | 401, 403, 404, **409** |
| POST | `/api/devices/{id}/commands` | **ADMIN** | **202** | 400, 401, 403, 404, **409** |
| DELETE | `/api/devices/{id}` | **ADMIN** | **204** | 401, 403, 404 |
| GET | `/api/stats` | OPERATOR, ADMIN | **200** | 401, 403 |

Details and shapes (D-08):

- **Login** request `{username, password}`; missing field -> 400; wrong credentials -> 401. Response `{token, expiresIn, role}` where `expiresIn` is the lifetime in seconds (e.g. `3600`) and `role` is `OPERATOR` or `ADMIN`.
- **Device list item:** `{id, name, status, registeredAt, lastSeen}`. Optional `status` query must be a valid `DeviceStatus`, otherwise 400. Newest registered first (or any stable order; A documents it).
- **Device detail:** `{id, name, status, registeredAt, lastSeen, latestMeasurement: {...}|null, command: {...}|null}` where
  - `latestMeasurement` = `{measuredAt, cpuPercent, memoryPercent, bytesReceived, bytesSent}` (latest by `measuredAt`),
  - `command` = `{commandId, command, status, createdAt}` (the current/last command stored on the device row; `command` = command type, `status` = command status), or `null` if never issued.
- **History:** `from`/`to` are optional ISO-8601 instants; if both given and `from > to` -> 400. `limit` optional; default **100**, values `<= 0` -> 400, values above `netwatch.max-history-limit` are capped to it. Unknown device -> 404. Response items `{id, measuredAt, cpuPercent, memoryPercent, bytesReceived, bytesSent}`, ordered `measuredAt DESC`. (If equal timestamps are possible, order by `measuredAt DESC, id DESC`.)
- **Alerts list:** `?open=true` returns unacknowledged alerts only; without it all alerts. Item: `{id, deviceId, rule, value, raisedAt, acknowledged, acknowledgedBy, acknowledgedAt}`. Ordered `raisedAt DESC`.
- **Acknowledge:** sets `acknowledged=true`, `acknowledgedBy=<jwt sub>`, `acknowledgedAt=now`; returns the updated alert JSON. Unknown alert -> 404; already acknowledged or lost optimistic lock -> 409. Acknowledged alerts stay in the table.
- **Send command:** request `{command: "GET_STATUS" | "RESTART_SIMULATION"}`; invalid value -> 400. Response 202 `{commandId, command, status: "PENDING"}`. One in progress -> 409; unknown device -> 404.
- **Delete device:** 204; also deletes that device's measurements and alerts; unknown -> 404.
- **Stats:** exactly this shape, all keys always present (zeros when empty):
  ```json
  {
    "devices": { "ONLINE": 0, "OFFLINE": 0, "DISCONNECTED": 0 },
    "measurements": 0,
    "openAlerts": 0,
    "commands": { "PENDING": 0, "SENT": 0, "DONE": 0, "FAILED": 0 }
  }
  ```
  `commands` counts devices grouped by their stored `command_status` (devices with no command are not counted); command history is not kept. All numbers are DB queries, never stored counters.

### 4.3 Public paths

`POST /api/device/register`, `POST /api/auth/login`, `GET /actuator/health`. Static `/live/` is served by nginx, not the app. Everything else requires either a device key (device endpoints) or a valid JWT (operator endpoints, `/actuator/metrics/**`). `/ws/**` is permitted at the HTTP filter chain and protected by the WebSocket handshake interceptor (section 6).

---

## 5. Error JSON (one format everywhere)

Used by `@RestControllerAdvice`, `DeviceKeyFilter`, `JsonAuthenticationEntryPoint`, `JsonAccessDeniedHandler`, and the WebSocket handshake rejection.

```json
{ "status": 409, "error": "Conflict", "message": "Alert already acknowledged", "path": "/api/alerts/7/acknowledge", "timestamp": "2026-12-22T10:15:30Z" }
```

- Fields exactly: `status` (int), `error` (HTTP reason phrase, e.g. `"Bad Request"`, `"Unauthorized"`, `"Forbidden"`, `"Not Found"`, `"Conflict"`, `"Internal Server Error"`), `message` (human-readable, no stack trace, no internal class names), `path` (request URI), `timestamp` (ISO-8601 UTC instant string).
- `Content-Type: application/json`.
- Never include a stack trace, exception class, or SQL in any response. 500 uses a generic message.
- Shared classes owned by **A** in `edu.netwatch.exception`:
  ```text
  public record ErrorResponse(int status, String error, String message, String path, String timestamp) {}

  public final class ErrorWriter {
      public static void write(HttpServletResponse response, int status, String message, String path) throws IOException { ... }
  }
  ```
  `ErrorWriter.write` sets the status, content type and UTF-8 encoding on the servlet response and writes one `ErrorResponse` with `timestamp = Instant.now().toString()`. B reuses both in the device filter and security handlers.

---

## 6. Security

### 6.1 Devices — `DeviceKeyFilter` (B)

- Servlet filter on `/api/device/**`, excluding `/api/device/register`. `/api/devices/**` (plural, operator API) is **not** filtered by it.
- Extract device ID from the path, load `Device` with `DeviceRepository.findById(id)`.
- If the device is absent, `X-Device-Key` is missing/blank, or `ApiKeyHasher.matches(key, device.getApiKeyHash())` is false -> write **401** common error JSON via `ErrorWriter` and do not continue the filter chain. Path traversal/ID tricks never reach a controller.
- If valid -> continue the chain. The filter does not create sessions and does not change Spring Security authentication (controller relies on the path device ID only).
- Spring Security permits `/api/device/**` (the filter protects it) and `/api/device/register` is public.

### 6.2 Operators — Spring Security (B)

- `SecurityFilterChain`: `SessionCreationPolicy.STATELESS`, CSRF disabled, no form login, no HTTP session.
- `POST /api/auth/login`: verify username/password against the fixed users in `netwatch.users` (in-memory `UserDetailsService`, `PasswordEncoder` supporting `{noop}`/delegating encoder). Wrong credentials -> 401 common JSON; missing input -> 400.
- Successful login returns `{token, expiresIn, role}`. JWT is **HS256** signed with `netwatch.jwt.secret` and valid for `netwatch.jwt.expires-in`. Claims: `sub` = username, `role` = `OPERATOR` or `ADMIN`, `iat`, `exp` (D-01/D-03). The same secret on both nodes means a token issued by node A is accepted by node B.
- Resource server validates Bearer JWT; maps `role` claim to authority `ROLE_<role>`.
- Authorization rules (order matters, more specific first):
  - `POST /api/device/**`, `POST /api/auth/login`, `GET /actuator/health`, `/ws/**` -> permitAll at HTTP level (device filter / handshake interceptor protect the first and last)
  - `POST /api/devices/*/commands`, `DELETE /api/devices/*` -> `hasRole("ADMIN")`
  - `GET /api/devices/**`, `GET /api/alerts/**`, `POST /api/alerts/*/acknowledge`, `GET /api/stats`, `/actuator/metrics/**` -> `hasAnyRole("OPERATOR","ADMIN")`
  - everything else -> authenticated
- Missing/invalid/expired token -> **401** common JSON (`JsonAuthenticationEntryPoint`). Valid token with wrong role -> **403** common JSON (`JsonAccessDeniedHandler`).

### 6.3 WebSocket handshake (B)

- Endpoint `/ws/events?token=<jwt>` (through nginx: `wss://<host>/ws/events?token=...`).
- `JwtHandshakeInterceptor` reads the `token` query parameter; if missing, malformed, expired or signature-invalid it writes 401 common JSON and refuses the handshake (`return false`). Valid token -> accept and upgrade. Both OPERATOR and ADMIN tokens are accepted.
- Token is in the query string because browsers cannot set an `Authorization` header on a WebSocket handshake; note this tradeoff (tokens can appear in access logs) in the README.

---

## 7. Live events

Spring events are plain records in `edu.netwatch.service.event`, published by **A** from inside the transaction that performs the change (so rolled-back changes never produce an event):

```text
public record AlertRaisedEvent(String deviceId, String rule, Double value) {}       // rule = CPU_HIGH|MEMORY_HIGH|DEVICE_OFFLINE; value null for offline
public record DeviceStatusEvent(String deviceId, String from, String to) {}        // status names
public record CommandDoneEvent(String deviceId, long commandId, String status) {}   // status = SUCCESS|FAILED
```

**B** listens with `@TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)` in `EventBroadcastListener` and sends one JSON text message per event to every open operator session within one second (D-10). WebSocket JSON shapes (exactly these keys):

```json
{ "type": "ALERT_RAISED",  "deviceId": "NODE-007", "rule": "CPU_HIGH", "value": 93.4 }
```

```json
{ "type": "DEVICE_STATUS", "deviceId": "NODE-012", "from": "ONLINE", "to": "OFFLINE" }
```

```json
{ "type": "COMMAND_DONE",  "deviceId": "NODE-003", "commandId": 41, "status": "SUCCESS" }
```

- For a `DEVICE_OFFLINE` alert, `value` is `null` (key still present).
- `EventsWebSocketHandler` keeps sessions in a thread-safe set, serializes sends per session, removes closed sessions on close and on send failure.
- No replay of missed events. Sessions are in-memory per instance, so an operator connected to node A does not receive events raised on node B (documented limitation; Bonus 2 fixes it).
- Devices poll for commands; they do not open WebSockets.

---

## 8. Shared Java interfaces

| Class / interface | Owner | Contract |
|---|---|---|
| `edu.netwatch.security.ApiKeyHasher` | **A** writes it first, B reads/uses only | Spring bean. `String generateKey()` -> random key (Base64 of 32 bytes from a secure RNG); `String hash(String key)` -> lowercase hex SHA-256 of the UTF-8 key (64 chars); `boolean matches(String key, String hash)` -> constant-time comparison (`MessageDigest.isEqual`) of the recomputed hash |
| `edu.netwatch.repository.DeviceRepository` | **A** | `extends JpaRepository<Device, String>`; `findById(String)` returns `Optional<Device>` |
| `edu.netwatch.exception.ErrorResponse`, `ErrorWriter` | **A** | See section 5 |
| `edu.netwatch.service.event.*Event` records | **A** | See section 7 |
| `edu.netwatch.config.NetWatchProperties` (`netwatch.*` except `jwt`/`users`) | **A** | `heartbeatTimeout` (Duration), `heartbeatCheckInterval` (Duration), `cpuThreshold` (double), `memoryThreshold` (double), `slowMs` (long), `maxBatchSize` (int), `maxHistoryLimit` (int) |
| `edu.netwatch.security.SecurityProperties` (`netwatch.jwt`, `netwatch.users`) | **B** | `@ConfigurationProperties("netwatch")` with nested `Jwt {String secret; Duration expiresIn;}` and `List<User> users` where `User {String username; String password; String role;}`. Separate class from `NetWatchProperties` to avoid shared-file conflicts (D-03) |
| Other entities | **A** | `edu.netwatch.model.{Measurement, Alert}` and enums `DeviceStatus`, `CommandType`, `CommandStatus`, `AlertRule` with exactly the names in section 2 |

---

## 9. Configuration reference (`application.yml`)

A owns the file; final content must include these keys and defaults:

```yaml
server:
  port: 8081
  address: 127.0.0.1
  forward-headers-strategy: framework
  tomcat:
    threads:
      max: 200
spring:
  datasource:
    url: jdbc:h2:file:./data/netwatch;AUTO_SERVER=TRUE;LOCK_TIMEOUT=10000
    username: sa
    password: ${DB_PASSWORD:}
  jpa:
    hibernate:
      ddl-auto: update
management:
  endpoints:
    web:
      exposure:
        include: health,metrics
netwatch:
  heartbeat-timeout: 15s
  heartbeat-check-interval: 5s
  cpu-threshold: 90
  memory-threshold: 90
  slow-ms: 200
  max-batch-size: 100
  max-history-limit: 1000
  jwt:
    secret: change-me-at-least-32-bytes-long-secret
    expires-in: 1h
  users:
    - { username: operator, password: "{noop}operator123", role: OPERATOR }
    - { username: admin,    password: "{noop}admin123",    role: ADMIN }
```

- Node B is started with `--server.port=8082` from the **same working directory** as node A (so both use the same `./data/netwatch` file).
- No limit, timeout, threshold or credential is hard-coded in Java; everything above is bound with `@ConfigurationProperties` (`@ConfigurationPropertiesScan` or `@EnableConfigurationProperties`).
- `netwatch.jwt.secret` must be at least 32 bytes (HS256).

---

## 10. Error codes, HTTP conventions and layering

- `controller -> service -> repository`; a controller never calls a repository. Constructor injection only.
- `@Valid` on request bodies/params; errors handled centrally and rendered as the common error JSON.
- Statuses used: 200, 201 (+ `Location`), 202, 204 (no body), 400, 401, 403, 404, 409, 500.
- Success responses use `Content-Type: application/json` except 204.
- Never return entities directly: controllers use DTO records from `edu.netwatch.dto` (A).

---

## 11. Testing split (touching this contract)

- A: `AlertRulesTest` unit tests (below/at/above threshold, memory-only-high), `@WebMvcTest` for the device-facing controller group, parallel-request tests (same alert acknowledge; two commands to one device; duplicate result).
- B: `@WebMvcTest` for the login/operator group (`@WithMockUser`, 200/401/403/error body), device-filter 401 test, WebSocket rejected/accepted handshake test.
- Together: one `@SpringBootTest(RANDOM_PORT)` integration test: register device (key), send measurement above threshold (alert), acknowledge twice -> 200 then 409; plus heartbeat-timeout and live-event checks on one instance.

---

## 12. Handoff points

1. **A** pushes the `monitoring-service` skeleton, entities, repositories, index, `NetWatchProperties`, `ApiKeyHasher`, `ErrorResponse`/`ErrorWriter`, error advice. -> B can write `DeviceKeyFilter`.
2. **A** pushes a running device API (register/heartbeat/measurements/commands/replies/disconnect, temporarily `permitAll`). -> B runs the simulator end-to-end against it.
3. **B** merges security (filter + JWT + login + roles + 401/403 handlers, `/ws/**` permitAll + handshake). -> A switches off any temporary `permitAll` overrides (device endpoints stay permitted at Spring Security level because the filter protects them) and re-runs tests.
4. Both: everything on `main` (integration test, security end to end) before experiments, Wireshark, README.

---

## 13. Decisions and items to confirm with Student A

These resolve contradictions/open points in `NETWATCH_AGENT_SPEC.md` and `NETWATCH_TEAM_SPLIT.md`. **Mark agreed or change before coding.**

| # | Topic | Decision | Why |
|---|---|---|---|
| D-01 | Result status naming | Wire (device result body and `COMMAND_DONE` event `status`) uses `SUCCESS` / `FAILED`. Stored `commandStatus` uses `PENDING` / `SENT` / `DONE` / `FAILED`; `SUCCESS` maps to `DONE`. | Spec section 5/FR-07 says DONE/FAILED, but the fixed WebSocket JSON and the result endpoint body in both documents use SUCCESS. Keeping the stored state machine as specified and mapping on the wire. |
| D-02 | Device auth failures | Missing/blank/wrong key, another device's key, and unknown device ID all return **401** from the filter. 404 for device endpoints is defensive only. | Does not leak which IDs exist; simpler filter; the spec explicitly allows choosing 401 or 403 for cross-device keys. |
| D-03 | `jwt`/`users` properties | B owns a separate `SecurityProperties` bound to `netwatch` for `jwt` and `users`; A's `NetWatchProperties` binds the rest. `application.yml` is A's file and must contain section 9 keys. | Avoids both students editing the same Java class; split's "B adds the jwt and users parts" to A's class is a merge conflict risk. |
| D-04 | Initial / re-activated status | Registration starts `ONLINE` with `lastSeen = registeredAt`. A `DISCONNECTED` or `OFFLINE` device that sends any authenticated request becomes `ONLINE` and publishes `DeviceStatusEvent`. | "ONLINE = sent something recently"; registration is a device request. Re-activation mirrors the spec's OFFLINE heartbeat rule. |
| D-05 | OFFLINE check | Only `ONLINE` devices can time out. One transition -> one `DEVICE_OFFLINE` alert + status event. `DISCONNECTED` is never changed by the scheduler. | Matches "one OFFLINE alert when an online device times out". |
| D-06 | Alert frequency | One alert per offending measurement per rule (a single sample can raise CPU_HIGH and MEMORY_HIGH); acknowledge does not block future alerts. | Simple, testable rule; no dedupe requirement in the spec. |
| D-07 | Command IDs / history | `commandId` is a per-device counter starting at 1, incremented in the same atomic UPDATE as the new command; the device row keeps only the last command; history not stored. | Matches the three-table constraint and the split's entity design. |
| D-08 | History query defaults | `limit` default 100; `<=0` -> 400; above `max-history-limit` -> capped. `from > to` -> 400. Order `measuredAt DESC, id DESC`. | Not specified in source docs; predictable behavior. |
| D-09 | Actuator access | `/actuator/health` public; `/actuator/metrics/**` requires any valid JWT (OPERATOR/ADMIN). | Spec lists only health as public. |
| D-10 | Transactions/events | A publishes events inside the transaction; B listens with `@TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)` and broadcasts after commit. `value` is `null` for `DEVICE_OFFLINE`. | Spec section 10 assumption; avoids broadcasting rolled-back data. |
| D-11 | Security chain details | `POST /api/auth/login` 400 for missing input, 401 for wrong credentials. JWT claims `sub`, `role` (`OPERATOR`/`ADMIN`), `iat`, `exp`. `/ws/**` is permitAll in HTTP security and validated by the handshake interceptor. `expiresIn` is seconds. | Needed so authentication, authorization and WebSocket handshake agree. |
| D-12 | Success bodies | Single/batch measurement return 201 with `{"stored": n}`; register returns 201 `{deviceId, apiKey}` with `Location: /api/devices/{id}`; command next 200 `{commandId, command}`. | Source docs specify codes and a few fields; these fill the gaps for the simulator and WebSocket/live page. |
| D-13 | Error format details | `error` is the standard HTTP reason phrase; `timestamp` is `Instant.now().toString()` (UTC, `...Z`); 500 message is generic. | Keeps filters, advice and handlers identical. |
| D-14 | Result reporting rules | Wrong/old `commandId` -> 404; current command not in `SENT` (`PENDING`, `DONE`, `FAILED`) -> 409. | Satisfies "reported twice -> 409" and state machine enforcement. |

**Also confirm with Student A:** the endpoint list and role matrix in section 4, the index name, and the `@WebMvcTest` groups (A tests device-facing controllers, B tests login/operator controllers).
