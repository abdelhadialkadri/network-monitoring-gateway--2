# NetWatch (Project 2)

Spring Boot monitoring service with two instances behind nginx.

The shared team contract is in [`CONTRACT.md`](CONTRACT.md).

## Device simulator

Plain Java 21 (no Spring). Build:

```bat
cd device-simulator
mvnw.cmd clean package
```

Run (against the service directly or through nginx):

```bat
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 50 1 https://localhost 60
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar --devices 200 --rate 1 --url https://localhost --duration 60
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 10 1 https://localhost 60 --silent NODE-003,NODE-007
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar --help
```

Arguments: number of devices, send rate (samples/s per device), base URL, optional duration in seconds
(0/omitted = run until Ctrl+C), optional `--silent` list.

Each device (`NODE-001`, `NODE-002`, ...) runs on its own virtual thread and shares one `HttpClient`:
registers once -> sends a heartbeat every 5 s -> sends measurements at the given rate -> polls for commands
every 2 s, executes them (`GET_STATUS`, `RESTART_SIMULATION`) and reports `SUCCESS`/`FAILED` -> on shutdown
sends the goodbye (`disconnect`). Devices listed in `--silent` register and then send nothing (they stay
OFFLINE for the timeout test). The final line prints requests, errors, requests/s, p50 and p99.

Notes:

- HTTPS uses a **test-only** trust-all `SSLContext` for nginx's self-signed certificate. Use `https://localhost`
  (certificate CN=localhost). Never copy this into production code.
- Device IDs are fixed (`NODE-001`...). The H2 file database persists devices, so a second run against the same
  database gets `409` on duplicate registration (counted as errors). Reset `data/` or delete the devices first.
- **Simulator connection guards:** all device virtual threads share one `HttpClient`, whose TLS
  connection setup runs through a single selector. `ApiClient` limits registrations to **8 in
  flight** and all HTTP requests (register, heartbeat, measurements, command poll/result,
  disconnect) to **24 in flight** using semaphores. Without these bounds, 200 devices starting
  together queued their first TLS handshakes past the 5 s request timeout, and a 200-request
  disconnect burst at shutdown could do the same. Those were client-side timeouts: the server
  requests were fast and nginx logged no 5xx. The bounds only pace keep-alive connection warm-up;
  at ~330 requests/s steady state needs far fewer than 24 concurrent requests, nothing is dropped
  or retried, and every device still sends 1 sample/s from its own virtual thread. With the guards,
  all 13 load runs in the results below completed with **0 errors (0.00%)**. Simulator error lines on stderr include an `HH:mm:ss` timestamp.

## nginx and TLS (Student B)

`nginx/nginx.conf` is the only public entry point. It terminates TLS on **port 443** and
redirects plain HTTP on port 80 to HTTPS, preserving the path and query string.

### Certificate

The self-signed certificate is in `nginx/certs/netwatch.crt` (CN/SAN `localhost`). Its private
key `nginx/certs/netwatch.key` is **not committed** (`.gitignore`). To regenerate both locally:

```bat
openssl req -x509 -newkey rsa:2048 -nodes ^
  -keyout nginx\certs\netwatch.key -out nginx\certs\netwatch.crt ^
  -days 365 -subj "/CN=localhost" ^
  -addext "subjectAltName=DNS:localhost,IP:127.0.0.1"
```

The simulator accepts this self-signed certificate only through its clearly-marked test-only
trust-all `SSLContext`; `curl` needs `-k` (or `--cacert nginx/certs/netwatch.crt`).

### Start order

Both monitoring-service nodes must run from the **same working directory** so they share the same
`./data/netwatch` H2 file. Start in this order:

1. **Node A** (port 8081): from `monitoring-service/`, `java -jar target\monitoring-service-0.0.1-SNAPSHOT.jar`
2. **Node B** (port 8082): from the same `monitoring-service/` directory,
   `java -jar target\monitoring-service-0.0.1-SNAPSHOT.jar --server.port=8082`
3. **nginx**: run with `nginx/` as its prefix so `certs/`, `logs/`, `temp/` and `../live/` resolve correctly:

   ```bat
   C:\laragon\bin\nginx\nginx-1.27.3\nginx.exe -p nginx/ -c nginx.conf
   ```

   (Use whichever `nginx.exe` is installed; the Laragon Windows build is the one used here.)
   Check syntax without starting: add `-t`. Stop: replace `-c nginx.conf` with `-c nginx.conf -s quit`.
4. **Simulator** (from `device-simulator/`): `java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 50 1 https://localhost 60`

If port 443 is unavailable on the machine, change `listen 443 ssl;` to `listen 8443 ssl;` and
change the port-80 redirect to `https://$host:8443$request_uri`; then use `https://localhost:8443`
everywhere (simulator URL, live page, curl).

### Fresh start (clean rerun after a demo)

A full reset means: stop all running processes, delete the shared H2 file database, then restart
node A, node B and nginx in that order. Use **PowerShell** syntax (not CMD): `rmdir /s /q` and
`start "name" ...` are CMD commands and fail in PowerShell.

```powershell
$root = "C:\Users\LOQ\Desktop\network-monitoring-gateway--2"   # adjust to your checkout

# 1) Stop nginx
& "C:\laragon\bin\nginx\nginx-1.27.3\nginx.exe" -p "$root/nginx/" -c nginx.conf -s quit

# 2) Stop any running node A / node B (8081, 8082).
#    Use taskkill if Stop-Process reports "Access is denied" (different/elevated process owner).
foreach ($port in 8081,8082) {
  Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue |
    ForEach-Object { taskkill /PID $_.OwningProcess /T /F }
}

# 3) Delete the H2 database so NODE-001.. are free again (DEVICE, MEASUREMENT, ALERT).
#    Users (operator/admin) live in application.yml and are NOT affected.
Remove-Item "$root\monitoring-service\data" -Recurse -Force -ErrorAction SilentlyContinue
```

> If `mvnw.cmd clean package` fails with *"The process cannot access the file ... jar"*, an
> older node is still running — do step 2 first, then rebuild.

Start in **three separate terminals** (node A before node B; both from the same
`monitoring-service/` directory so they share `./data/netwatch`):

```powershell
# Terminal 1 — node A (8081)
cd "$root\monitoring-service"
java -jar .\target\monitoring-service-0.0.1-SNAPSHOT.jar
```

```powershell
# Terminal 2 — node B (8082)
cd "$root\monitoring-service"
java -jar .\target\monitoring-service-0.0.1-SNAPSHOT.jar --server.port=8082
```

```powershell
# Terminal 3 — nginx, then verify
cd $root
& "C:\laragon\bin\nginx\nginx-1.27.3\nginx.exe" -p nginx/ -c nginx.conf
curl.exe -k https://localhost/actuator/health      # expect {"status":"UP"}
```

Now open `https://localhost/live/` (accept the self-signed certificate warning), log in with
`admin` / `admin123` (or `operator` / `operator123`), and start the simulator from
`device-simulator/`:

```powershell
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 10 1 https://localhost 50   # quick demo
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 200 1 https://localhost 60  # NFR-05 load
```

To stop everything after the demo, run steps 1 and 2 above again.

**Rerun the simulator without wiping the whole DB:** the simulator always uses `NODE-001`,
`NODE-002`, ... and registration returns `409` when those IDs already exist. Instead of deleting
`data/`, remove only those specific devices via the admin API (this also deletes their
measurements and alerts and leaves other devices/alerts untouched):

```powershell
[System.Net.ServicePointManager]::ServerCertificateValidationCallback = { $true }
$base  = "https://localhost"
$count = 10
$admin = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" `
  -ContentType "application/json" -Body '{"username":"admin","password":"admin123"}'
$headers = @{ Authorization = "Bearer $($admin.token)" }
1..$count | ForEach-Object {
  $id = "NODE-{0:D3}" -f $_
  try {
    Invoke-RestMethod -Method Delete -Uri "$base/api/devices/$id" -Headers $headers -ErrorAction Stop | Out-Null
    Write-Host "removed $id"
  } catch { }   # 404 = device did not exist
}
```

### What the configuration does

- **Upstream:** `upstream netwatch` round-robins `127.0.0.1:8081` and `127.0.0.1:8082`, each with
  `max_fails=2 fail_timeout=10s`.
- **Forwarded headers:** every proxied request gets `Host`, `X-Real-IP`,
  `X-Forwarded-For` (appending the client) and `X-Forwarded-Proto` (`https`). The monitoring service's
  `server.forward-headers-strategy: framework` registers Spring's `ForwardedHeaderFilter`, which
  consumes those headers and rewrites `request.getRemoteAddr()` / scheme before Student B's
  interceptor runs, so `clientIp` in the log is the nginx-forwarded client (loopback `127.0.0.1`
  in local testing). The raw `forwardedFor` log field is `-` when the wrapper has already removed
  the header.
- **Security surface:** `/api/device/**` is protected by the device-key filter, `/api/**` operator
  endpoints by JWT roles, and `/ws/**` by the WebSocket handshake JWT check (all inside the app);
  nginx only terminates TLS and forwards. `/live/` is served as a static file by nginx.
- **WebSocket:** `/ws/` proxies with HTTP/1.1, `Upgrade`/`Connection: upgrade`, and
  `proxy_read_timeout 3600s` so long-lived `/ws/events` connections stay open through nginx.
- **Live page:** with prefix `nginx/`, `root ..;` under `/live/` maps `/live/` to
  `<repo>/live/index.html`; `/live` redirects to `/live/`.

### How nginx detects a failed instance

The open-source nginx used here uses **passive health checks**, not `/actuator/health` (active
health checks require NGINX Plus, which is not part of this project). nginx counts failed
connection attempts per upstream server (`connect() failed`, timeouts, and responses covered by
`proxy_next_upstream`; default is `error timeout`). When an instance reaches `max_fails=2` failures
within `fail_timeout=10s`, nginx marks it unavailable for the next `fail_timeout=10s`: during that
window requests go only to the surviving instance. After the timeout nginx tries the failed
instance again; if it is still down, the cycle repeats. On a connection failure nginx can retry the
next upstream within the same request (`proxy_next_upstream`), so only requests that fail before
being sent or that hit the last available instance surface an error. This is why stopping one
instance during a simulator run produces a short burst of errors at the switch, not a permanent
outage; the availability experiment will count the failed requests during that switch.

### Why plain HTTP behind nginx is acceptable here — and when it is not

TLS ends at nginx, so the client ↔ nginx leg is encrypted, while nginx → `127.0.0.1:8081/8082` is
plain HTTP on the loopback interface. That is acceptable **here** because both instances bind to
`127.0.0.1` only (`server.address: 127.0.0.1`) and run on the same machine as nginx; loopback
traffic never leaves the host, and external clients cannot reach ports 8081/8082 directly.

It would **not** be acceptable if the instances ran on another machine or across an untrusted
network (loopback isolation no longer applies, and traffic/session tokens could be sniffed), in a
multi-host or container deployment spanning hosts, or where a compliance policy requires
end-to-end encryption. In those cases the nginx ↔ instance leg would also need TLS (or a
protected private network / mutual TLS). For the Wireshark proof, the client → nginx capture shows
encrypted TLS records while the loopback capture shows the decrypted HTTP request/response on the
plain HTTP leg.

## HTTP and WebSocket API

All application errors use the same JSON body (including 400/401/403/404/405/406/409/415/500):

```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Alert already acknowledged: 41",
  "path": "/api/alerts/41/acknowledge",
  "timestamp": "2026-12-24T10:15:30.123Z"
}
```

**Device-facing endpoints** use the `X-Device-Key` header. `DeviceKeyFilter` checks it against the
stored hash of the device in the path and returns **401** before the controller for a missing,
blank, wrong or other device's key, an unknown device ID, or a malformed/traversal ID.

| Method | Path | Caller | Success | Error codes |
|---|---|---|---|---|
| POST | `/api/device/register` | public (no key) | **201** + `Location: /api/devices/{id}` + one-time `apiKey` | 400 validation/malformed JSON; 409 duplicate ID |
| POST | `/api/device/{id}/heartbeat` | device key | **204** | 401 missing/invalid key; 404 if deleted between filter and service (race) |
| POST | `/api/device/{id}/measurements` | device key | **201** `{"stored":1}` | 400 invalid ranges/body; 401; 404 race |
| POST | `/api/device/{id}/measurements/batch` | device key | **201** `{"stored":N}` | 400 empty/over `max-batch-size`/invalid item; 401; 404 race |
| GET | `/api/device/{id}/commands/next` | device key | **200** next command, or **204** when none | 401; 404 race |
| POST | `/api/device/{id}/commands/{commandId}/result` | device key | **204** | 400 invalid `status`/body; 401; 404 command ID does not match; 409 command not `SENT` or already completed |
| POST | `/api/device/{id}/disconnect` | device key | **204** | 401; 404 race |

**Operator-facing endpoints** use `Authorization: Bearer <JWT>` from `POST /api/auth/login`.
`SecurityConfig` is stateless (`SessionCreationPolicy.STATELESS`, no HTTP session); missing or
invalid/expired tokens give **401**, and a valid token with the wrong role gives **403**, both in
the common JSON format.

| Method | Path | Caller | Success | Error codes |
|---|---|---|---|---|
| POST | `/api/auth/login` | public | **200** `{token, expiresIn, role}` | 400 missing/blank credentials or malformed JSON; 401 wrong username/password |
| GET | `/api/devices?status=` | OPERATOR, ADMIN | **200** list (optional status filter) | 400 invalid status; 401; 403 |
| GET | `/api/devices/{id}` | OPERATOR, ADMIN | **200** detail + latest measurement + current command | 401; 403; 404 |
| GET | `/api/devices/{id}/measurements?from=&to=&limit=` | OPERATOR, ADMIN | **200** newest first; omitted `limit` uses `default-history-limit` (100), result capped by `max-history-limit` | 400 bad date, `from > to`, `limit <= 0`; 401; 403; 404 |
| POST | `/api/devices/{id}/commands` | **ADMIN** | **202** `PENDING` command | 400 unsupported command/body; 401; 403 (OPERATOR); 404; 409 command already in progress |
| DELETE | `/api/devices/{id}` | **ADMIN** | **204** (also deletes its measurements and alerts) | 401; 403; 404 |
| GET | `/api/alerts?open=true` | OPERATOR, ADMIN | **200** newest first (all, or open only with `open=true`) | 400 invalid `open`; 401; 403 |
| POST | `/api/alerts/{id}/acknowledge` | OPERATOR, ADMIN | **200** with `acknowledgedBy` = JWT subject | 400 bad ID; 401; 403; 404; 409 already acknowledged or concurrent modification |
| GET | `/api/stats` | OPERATOR, ADMIN | **200** aggregate counts | 401; 403; 406 unsupported `Accept` (returns common JSON error) |
| GET | `/actuator/health` | public | **200** `UP` (or 503 if down) | - |
| GET | `/actuator/metrics/**` | OPERATOR, ADMIN | **200** | 401; 403 |
| GET | `/ws/events?token=<JWT>` | OPERATOR, ADMIN JWT | **101 Switching Protocols** | 401 handshake rejected for missing/invalid/expired token |
| GET | `/live/` | public (static, nginx) | **200** `live/index.html`; `/live` is 301 to `/live/` | - |

Public paths at the Spring Security layer are `/api/device/**` (guarded by `DeviceKeyFilter`,
except register), `POST /api/auth/login`, `GET /actuator/health`, and `/ws/**` (guarded by the
WebSocket handshake interceptor). `POST /api/devices/*/commands` and `DELETE /api/devices/*` are
ADMIN-only. `X-Response-Time` is added to application responses by `ResponseTimeInterceptor`.

## Data model (ERD)

Three tables, created by JPA/Hibernate. Commands are embedded in `device` (one current command per
device), so there is no fourth table. Relationships are logical by `device_id`; the schema has no
foreign-key constraints and no JPA `@OneToMany` cascades.

```mermaid
erDiagram
    device ||--o{ measurement : "device_id (logical)"
    device ||--o{ alert : "device_id (logical)"

    device {
        VARCHAR64 id PK "chosen by device, e.g. NODE-001"
        VARCHAR100 name "not null"
        VARCHAR128 api_key_hash "not null; hash only, never the plain key"
        VARCHAR32 status "not null; ONLINE | OFFLINE | DISCONNECTED"
        TIMESTAMP registered_at "not null"
        TIMESTAMP last_seen "nullable until traffic"
        BIGINT command_id "nullable; current command"
        VARCHAR32 command_type "nullable; GET_STATUS | RESTART_SIMULATION"
        VARCHAR32 command_status "nullable; PENDING | SENT | DONE | FAILED"
        TIMESTAMP command_created_at "nullable"
    }

    measurement {
        BIGINT id PK "identity"
        VARCHAR64 device_id "not null; indexed"
        TIMESTAMP measured_at "not null; indexed"
        DOUBLE cpu_percent "not null; 0..100"
        DOUBLE memory_percent "not null; 0..100"
        BIGINT bytes_received "not null; >= 0"
        BIGINT bytes_sent "not null; >= 0"
    }

    alert {
        BIGINT id PK "identity"
        VARCHAR64 device_id "not null"
        VARCHAR32 rule "not null; CPU_HIGH | MEMORY_HIGH | DEVICE_OFFLINE"
        DOUBLE value "nullable; null for DEVICE_OFFLINE"
        TIMESTAMP raised_at "not null"
        BOOLEAN acknowledged "not null; default false"
        VARCHAR100 acknowledged_by "nullable; JWT subject"
        TIMESTAMP acknowledged_at "nullable"
        BIGINT version "not null; @Version optimistic lock"
    }
```

- **Index:** `measurement` has `idx_measurement_device_time` on `(device_id, measured_at)`. It
  matches history queries that filter one device and a `measured_at` range (or the latest
  measurement for that device) and sort newest first, so the engine can seek by `device_id` and
  scan the time range in index order instead of scanning all measurements. The `id` tie-breaker
  for equal timestamps is not in the index.
- **Delete behaviour:** `DeviceService.deleteDevice` explicitly deletes the device's alerts, then
  its measurements, then the device, all in one transaction. There are no database FK cascades.
- **Concurrency:** `alert.version` provides optimistic locking for acknowledgements; command
  transitions and heartbeat timeout transitions use conditional `@Modifying` updates.

## Monitoring Service

Spring Boot 3.5.16 service on Java 21 implementing the shared contract in `CONTRACT.md`.

### Persistence & Concurrency
- **Tables**: `device`, `measurement`, and `alert` managed via JPA/Hibernate.
- **Indexing**: Composite index `idx_measurement_device_time` on `measurement` (`device_id`, `measured_at`) for deterministic history queries and latest-measurement lookups.
- **Optimistic Locking**: `@Version` on `alert` plus `saveAndFlush` conflict mapping (`409 Conflict`) on concurrent acknowledgements.
- **Atomic State Transitions**: Repository `@Modifying` queries for command lifecycle (`PENDING -> SENT -> DONE/FAILED`) and heartbeat timeout transitions (`ONLINE -> OFFLINE`), preventing duplicate claims or duplicate offline alerts.

### Alerting & Heartbeat Rules
- **Thresholds**: Strict `>` comparison against configured CPU/memory thresholds (no deduplication; every violating measurement raises an alert).
- **Timeout**: Scheduled heartbeat check marks only stale `ONLINE` devices `OFFLINE` and raises `DEVICE_OFFLINE` once per transition.
- **Errors**: Consistent JSON error responses with ISO-8601 `timestamp` and no stack traces.

### Wireshark proof (NFR-01)

Two captures of the same login (`POST /api/auth/login`, body
`{"username":"operator","password":"operator123"}`) were taken on the Windows loopback adapter
with Wireshark/TShark and are committed under `captures/`:

| File | Capture filter | What it shows |
|---|---|---|
| `captures/login-client-nginx.pcapng` | `tcp port 443` on `\Device\NPF_Loopback`, then filtered to the login TCP stream before committing | 23 packets of one TCP connection `127.0.0.1:63705 -> 127.0.0.1:443`: TCP handshake, `ClientHello (SNI=localhost)`, then TLSv1.3 negotiation and encrypted Application Data records. No HTTP request line, JSON, password or JWT is visible. |
| `captures/login-nginx-instance.pcapng` | `tcp port 8081 or tcp port 8082` on loopback | 11 packets of one connection `127.0.0.1:63706 -> 127.0.0.1:8081`: plain `POST /api/auth/login HTTP/1.1` with the JSON password, followed by plain `HTTP/1.1 200` with the JWT response. |

In the client capture, TShark labels the `ClientHello` as TLSv1.2 because that is the record's
legacy version field; the `supported_versions` extension negotiates TLS 1.3, which is why the
following records are `TLSv1.3 Application Data`. Filtering the capture for `http.request` or for
the raw strings `operator123`, `api/auth/login` or `eyJhbGci` matches no packets: the request and
token exist only inside TLS records. The backend capture decodes the same request and response in
clear text because nginx proxies to the instance over plain HTTP on loopback.

This is acceptable **here** only because both instances bind to `127.0.0.1` and run on the same
host as nginx, so the plain leg never leaves the machine and cannot be reached from outside. It
would not be acceptable if the instance ran on another host/container across a network, if
loopback isolation were lost, or if a policy required end-to-end encryption; then the nginx ->
instance leg would need TLS or a protected private network / mTLS. The JWT is still protected on
the untrusted client -> nginx leg, and plain port 80 only redirects to HTTPS.

The captures can be inspected with Wireshark or with TShark, for example:

```bat
tshark -r captures\login-client-nginx.pcapng -Y "tls.handshake.extensions_server_name"
tshark -r captures\login-client-nginx.pcapng -Y "http.request"
tshark -r captures\login-nginx-instance.pcapng -Y "http" -V
```

## Security, live events and observability (Student B)

### Device authentication — `DeviceKeyFilter`

`DeviceKeyFilter` is a servlet filter installed inside the Spring Security chain for
`/api/device/**` (except `/api/device/register`). It takes the device ID from the path, loads the
device with `DeviceRepository.findById`, and checks `X-Device-Key` with
`ApiKeyHasher.matches(key, device.apiKeyHash)`. A missing/blank key, wrong key, another device's
key, an unknown device ID or a malformed/path-traversal ID all return **401** with the common JSON
error body (`status`, `error`, `message`, `path`, `timestamp`) before any controller runs. The
comparison uses the stored hash only; the plain key is never persisted or compared directly.
Spring Security permits `/api/device/**` at the HTTP layer (including `GET .../commands/next`)
because this filter authenticates those requests.

```bat
:: Example: register (public), then use the returned apiKey as X-Device-Key
curl -k -X POST https://localhost/api/device/register -H "Content-Type: application/json" -d "{\"deviceId\":\"NODE-001\",\"name\":\"Node 1\"}"
curl -k -X POST https://localhost/api/device/NODE-001/heartbeat -H "X-Device-Key: <apiKey>"
curl -k -i -X POST https://localhost/api/device/NODE-001/heartbeat
```

### Operator login, JWT and roles — `AuthController`, `SecurityConfig`

Fixed users come from `netwatch.users` in `application.yml` (development defaults:
`operator` / `operator123` = `OPERATOR`, `admin` / `admin123` = `ADMIN`; passwords use Spring's
`{noop}` delegating encoder for this exercise, and the JWT secret and credentials should be
overridden through external configuration in a real deployment). `POST /api/auth/login` accepts
`{username, password}`: missing/blank fields return **400**, wrong credentials return **401** in
the common JSON format, and success returns `{token, expiresIn, role}` where `expiresIn` is in
seconds (3600 by default).

The token is an HS256 JWT signed with `netwatch.jwt.secret` and valid for
`netwatch.jwt.expires-in`. Claims are `sub` (username), `role` (`OPERATOR` or `ADMIN`), `iat` and
`exp`. Both monitoring-service instances read the same `application.yml`/secret, so a token issued
by node A is accepted by node B. Security is fully stateless: `SessionCreationPolicy.STATELESS`,
CSRF disabled, no form login/basic login, no HTTP session, and a custom `JwtDecoder` maps the
`role` claim to `ROLE_<role>` and rejects expired tokens with zero clock skew.

| Request | Rule |
|---|---|
| `POST /api/device/**`, `POST /api/auth/login`, `GET /actuator/health`, `/ws/**` | `permitAll` at HTTP level (device filter / WebSocket handshake interceptor enforce auth) |
| `POST /api/devices/*/commands`, `DELETE /api/devices/*` | `ADMIN` only |
| `GET /api/devices/**`, `GET /api/alerts/**`, `POST /api/alerts/*/acknowledge`, `GET /api/stats`, `/actuator/metrics/**` | `OPERATOR` or `ADMIN` |
| Everything else | authenticated |

Missing or invalid/expired Bearer token gives **401** from `JsonAuthenticationEntryPoint`; a valid
token with the wrong role gives **403** from `JsonAccessDeniedHandler`; both reuse `ErrorWriter`'s
common JSON format.

```bat
curl -k -X POST https://localhost/api/auth/login -H "Content-Type: application/json" -d "{\"username\":\"operator\",\"password\":\"operator123\"}"
curl -k https://localhost/api/stats -H "Authorization: Bearer <operatorToken>"
curl -k -i -X POST https://localhost/api/devices/NODE-001/commands -H "Authorization: Bearer <operatorToken>" -H "Content-Type: application/json" -d "{\"command\":\"GET_STATUS\"}"
curl -k -i -X POST https://localhost/api/devices/NODE-001/commands -H "Authorization: Bearer <adminToken>" -H "Content-Type: application/json" -d "{\"command\":\"GET_STATUS\"}"
```

### WebSocket live events and live page

`WebSocketConfig` registers `/ws/events`; `JwtHandshakeInterceptor` reads the `token` query
parameter and rejects missing, malformed or expired/signature-invalid tokens with **401** common
JSON, while valid `OPERATOR`/`ADMIN` tokens upgrade the connection. `EventsWebSocketHandler` keeps
sessions in a thread-safe set, serializes sends per session, and removes closed/failing sessions.
`EventBroadcastListener` uses `@TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)`
so operators never see events for rolled-back transactions, and broadcasts exactly:

```json
{ "type": "ALERT_RAISED",  "deviceId": "NODE-007", "rule": "CPU_HIGH", "value": 93.4 }
{ "type": "DEVICE_STATUS", "deviceId": "NODE-012", "from": "ONLINE", "to": "OFFLINE" }
{ "type": "COMMAND_DONE",  "deviceId": "NODE-003", "commandId": 41, "status": "SUCCESS" }
```

For `DEVICE_OFFLINE`, `value` is `null` but the key is still present. There is no event replay.

Open **https://localhost/live/** (accept the self-signed certificate), log in with an operator or
admin account, and the page opens `wss://localhost/ws/events?token=<jwt>` and prepends every event
in real time. With the simulator running, events appear without refreshing the page. Because the
WebSocket carries only events (not raw samples), the page also shows a **Latest device usage** table
polled every 3 s from `GET /api/devices/{id}` (first 10 devices) so ordinary 5–80% CPU/memory
measurements are visible alongside the alert feed; an **ADMIN ONLY** command panel lets an admin
dispatch `GET_STATUS` / `RESTART_SIMULATION` directly from the page.

`MetricsGenerator` emits normal 5–80% values with a 0.5% chance per metric of a >90% spike
(≈1% of samples trigger an alert), so alerts remain demonstrable without dominating the feed.

Tradeoffs and limitations:

- **Token in the query string:** browsers cannot set an `Authorization` header on a WebSocket
  handshake, so the JWT travels as `?token=...` over TLS. URLs can leak into access logs, browser
  history or proxy logs; this nginx config logs `$uri` rather than `$request` so the query is not
  written to `nginx/logs/access.log`, and tokens are short-lived. Other deployments may prefer a
  short-lived one-time ticket or a subprotocol/cookie-based handshake.
- **Per-instance sessions:** WebSocket sessions live in one instance's memory. An operator
  connected to node A does not receive events raised on node B (and vice versa). There is no replay
  after reconnect. Fixing it would need a shared pub/sub channel (e.g. Redis Pub/Sub or a broker)
  or sticky routing plus cross-node forwarding; this is the documented multi-instance limitation.

### Observability — `TimingAspect` and `ResponseTimeInterceptor`

- **`TimingAspect`** is an `@Around` aspect on `edu.netwatch.service..*` service methods. It logs
  the class/method name and elapsed milliseconds only when the call exceeds `netwatch.slow-ms`
  (default 200 ms), e.g.
  `Slow service call edu.netwatch.service.MeasurementService.recordBatch took 245 ms (threshold 200 ms)`.
- **`ResponseTimeInterceptor`** is a Spring MVC `HandlerInterceptor` registered in `WebMvcConfig`.
  `preHandle` records `System.nanoTime()`, and `afterCompletion` adds
  `X-Response-Time: <ms>ms` and logs the HTTP method, path, status, duration and client IP.
  It resolves `clientIp` from the first `X-Forwarded-For` entry, else `X-Real-IP`, else the remote
  address, and logs the raw `X-Forwarded-For` header value as `forwardedFor` when it is still present.
  In the full application `server.forward-headers-strategy: framework` installs
  `ForwardedHeaderFilter`, which consumes `X-Forwarded-For`/`X-Real-IP` and rewrites `remoteAddr`
  before the interceptor runs; the actual log line from a request through local nginx is therefore
  e.g. `HTTP GET /api/stats completed status=200 durationMs=23 clientIp=127.0.0.1 forwardedFor=-`
  (the client in local testing is loopback; a remote client's forwarded address appears in
  `clientIp`). In standalone `MockMvc` tests the headers reach the interceptor unmodified, so the
  test sees `clientIp=203.0.113.7 forwardedFor=203.0.113.7, 127.0.0.1`.
- **`ResponseCachingFilter`** is a small helper filter registered in `WebMvcConfig`. Jackson flushes
  the response output stream while writing a `@ResponseBody`, which commits the response before
  the interceptor's `afterCompletion` runs. The filter buffers the (bounded JSON) response body
  with `ContentCachingResponseWrapper` and copies it to the real response after the chain, so the
  interceptor can still add `X-Response-Time` before commit. Actuator health/metrics are enabled
  and exposed as `health,metrics`.

To demonstrate both service timing and HTTP timing log lines together, start an instance with a
low threshold (for example `--netwatch.slow-ms=0`) and issue one authenticated request; the
response carries `X-Response-Time` and both log lines appear.

### Filter vs interceptor vs aspect

| Mechanism | Layer | Sees | Runs when | Used here for |
|---|---|---|---|---|
| Servlet **Filter** (`DeviceKeyFilter`) | Servlet container / before and after `DispatcherServlet` | Raw request/response, URI, headers, body stream; cannot see which controller method will run | Every matching request unless it short-circuits the chain | Device API key authentication (401 JSON before any controller runs) and the response-buffering helper (`ResponseCachingFilter`) |
| Spring MVC **Interceptor** (`ResponseTimeInterceptor`) | Spring MVC around the mapped handler | Handler metadata, request/response, start/end of MVC handling | Only requests handled by `DispatcherServlet` (not after a filter short-circuits, not static nginx files) | `X-Response-Time` header and forwarded client-IP logging |
| AOP **Aspect** (`TimingAspect`) | Spring bean method invocation | Method signature/arguments, return/exception, elapsed time; no HTTP request/response unless injected | Any matching Spring bean call (service layer), even outside HTTP | Slow service-call logging above `netwatch.slow-ms` |

### Student B tests

Run all monitoring-service tests with `mvnw.cmd test` (or build with `mvnw.cmd clean package`)
from `monitoring-service/` using Java 21. Student B's tests are:

- `controller.SecurityWebMvcTest` (`@WebMvcTest` for login + operator controllers): login
  success/token/role, wrong credentials 401, missing field 400, missing/garbage token 401, operator
  200 on devices/alerts/measurements/stats, operator 403 on admin-only command/delete with common
  JSON error body, admin 202/204, and `X-Response-Time` header registration.
- `controller.DeviceKeyFilterWebMvcTest`: missing/blank/wrong/other-device key and unknown device
  all give 401 JSON and never enter the controller; valid key works; register is exempt.
- `WebSocketIntegrationTest` (`@SpringBootTest(RANDOM_PORT)`): real HTTP operator call gets
  `X-Response-Time`; health public; metrics requires JWT; raw WebSocket handshake with missing or
  invalid token gets 401 common JSON; valid token connects and receives `ALERT_RAISED`,
  `COMMAND_DONE`, and `DEVICE_STATUS` events raised through the services.
- `security.JwtServiceTest`: issue/verify claims, cross-instance shared secret, tampered/wrong
  secret/garbage/expired token rejection, short-secret configuration failure.
- `websocket.EventBroadcastListenerTest`: exact JSON payloads for all three event types, including
  `value: null` for `DEVICE_OFFLINE`.
- `monitoring.TimingAspectTest` and `monitoring.ResponseTimeInterceptorTest`: slow-call logging
  threshold and `X-Response-Time` + forwarded client IP logging.

### Shared cross-half integration test

`HttpEndToEndIntegrationTest` starts the whole application on a random port (real HTTP, not MockMvc)
and crosses both halves in one test: operator login (B: JWT) -> device registration gets 201 +
`Location` + one-time API key (A) -> measurement without `X-Device-Key` gets 401 common JSON before
the controller (B filter) -> measurement with the key raises `CPU_HIGH` (A) -> alerts without a JWT
gets 401 and alerts with the operator token lists the alert (B security + A data) -> operator tries
to send a command and gets 403 common JSON (B role rule) -> first acknowledgement is 200 with
`acknowledgedBy=operator` from the JWT subject -> second acknowledgement is 409 common JSON with
exactly `status`, `error`, `message`, `path`, `timestamp` (A optimistic/conflict handling).

Regression tests added for the review fixes: `HttpEndToEndIntegrationTest` also verifies that
registering `"my node"` or `"a/b"` returns 400 on both the first and second attempt with nothing
stored while `NODE-001` still returns 201, and that `GET /api/stats` with
`Accept: application/xml` returns 406 with `Content-Type: application/json` and the common error
body; `CommandClaimConcurrencyTest` runs `sendCommand` and `claimNextCommand` concurrently 300
times and requires every poll to deliver the newly created `commandId`.

## Experiments, availability and NFR answers

### Method and environment

- **Hardware / operating system:** one Windows 11 Home machine with an AMD Ryzen 5 7235HS
  (4 cores / 8 logical processors) and about 23.7 GB RAM. nginx, the monitoring-service JVM(s),
  the shared H2 database and the simulator all ran on this one host, so CPU, disk and loopback
  are shared by every component.
- **Software:** Java 21.0.8, Spring Boot 3.5.16, H2 2.3.232 file database
  (`jdbc:h2:file:./data/netwatch;AUTO_SERVER=TRUE;LOCK_TIMEOUT=10000`), nginx 1.27.3 with
  `worker_processes 1`.
- **Load:** each simulator run sent 1 sample per device per second for **60 s** to
  `https://localhost` through nginx. A device generates one measurement/s plus a command poll
  every 2 s and a heartbeat every 5 s, so steady traffic is about 1.7 requests per device per
  second plus one-time registration and shutdown disconnect. Requests/s below counts all HTTP
  requests handled by the service, not only measurements.
- **Isolation and reuse:** `monitoring-service/data/` was reset before every run and all
  Java/nginx processes were stopped between runs. One-instance runs temporarily removed the
  `127.0.0.1:8082` upstream from nginx; two-instance runs used the committed `nginx/nginx.conf`
  and started node B with `--server.port=8082`. Tomcat's limit was set with
  `--server.tomcat.threads.max=NN`.
- **Where the numbers come from:** requests, errors, requests/s, p50 and p99 are the simulator's
  final summary, computed from every recorded request latency. Errors are non-expected HTTP
  statuses, timeouts or I/O failures. A run is reused across experiments only when device count,
  duration, Tomcat thread limit and instance count are identical (noted in the tables).

### Experiment 1 — more devices (1 instance, 200 Tomcat threads, 60 s, 3 runs each)

| Devices | Tomcat threads | Instances | Run | Requests | Errors | Requests/s | p50 (ms) | p99 (ms) | Duration (s) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 50 | 200 | 1 | 1 | 5103 | 0 (0.00%) | 85.04 | 7 | 138 | 60.0 |
| 50 | 200 | 1 | 2 | 5097 | 0 (0.00%) | 84.93 | 7 | 164 | 60.0 |
| 50 | 200 | 1 | 3 | 5123 | 0 (0.00%) | 85.37 | 6 | 103 | 60.0 |
| 100 | 200 | 1 | 1 | 10162 | 0 (0.00%) | 169.31 | 6 | 194 | 60.0 |
| 100 | 200 | 1 | 2 | 10146 | 0 (0.00%) | 169.04 | 7 | 169 | 60.0 |
| 100 | 200 | 1 | 3 | 10153 | 0 (0.00%) | 169.15 | 7 | 171 | 60.0 |
| 200 | 200 | 1 | 1 | 19971 | 0 (0.00%) | 332.79 | 8 | 283 | 60.0 |
| 200 | 200 | 1 | 2 | 19888 | 0 (0.00%) | 331.42 | 9 | 550 | 60.0 |
| 200 | 200 | 1 | 3 | 20023 | 0 (0.00%) | 333.61 | 8 | 641 | 60.0 |

**Explanation.** Throughput scales almost linearly with device count: about 85 requests/s for
50 devices, 169 for 100 and 332-334 for 200 (roughly doubling each step). That is expected
because each extra device contributes the same steady ~1.7 requests/s (measurement + heartbeat +
command poll), and the service is not saturated at 200 devices: p50 stays at 6-9 ms and Node A's
interceptor logs showed about 1.77 ms average server-side duration for non-register/disconnect
requests. p99 rises from 103-164 ms at 50 devices to 283-641 ms at 200 because the tail sees more
concurrent work on the shared host (and varies run to run from JVM/GC/OS scheduling), while the
typical request remains fast. All runs had 0 errors.

### Experiment 2 — do more Tomcat threads help? (200 devices, 1 instance, 60 s)

| Tomcat threads | Devices | Instances | Run | Requests | Errors | Requests/s | p50 (ms) | p99 (ms) | Duration (s) | Source |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| 10 | 200 | 1 | 1 | 19858 | 0 (0.00%) | 330.90 | 8 | 790 | 60.0 | new run |
| 10 | 200 | 1 | 2 | 20022 | 0 (0.00%) | 333.57 | 8 | 460 | 60.0 | new run |
| 200 | 200 | 1 | 1 | 19971 | 0 (0.00%) | 332.79 | 8 | 283 | 60.0 | reused from Experiment 1 |
| 200 | 200 | 1 | 2 | 19888 | 0 (0.00%) | 331.42 | 9 | 550 | 60.0 | reused from Experiment 1 |
| 200 | 200 | 1 | 3 | 20023 | 0 (0.00%) | 333.61 | 8 | 641 | 60.0 | reused from Experiment 1 |

**Explanation.** Reducing `server.tomcat.threads.max` from 200 to 10 made no meaningful
difference: 330.90-333.57 requests/s and p50 8 ms with 10 threads versus 331.42-333.61 requests/s
and p50 8-9 ms with 200 threads. At about 333 requests/s and ~1.77 ms of server work per
request, average Tomcat thread occupancy is only about `333 x 0.00177 = 0.59` busy threads, so
10 threads are far more than enough; the workload is not blocked waiting for a large thread pool.
More threads cannot create extra offered load: throughput is bounded by the simulator's fixed
1 sample/s per device and by shared CPU/H2/disk on this single machine, not by Tomcat threads.
The p99 differences (460-790 ms at 10 threads versus 283-641 ms at 200) are tail noise on a
shared host; p50 is unchanged and both configurations completed with 0 errors.

### Experiment 3 — does a second instance help? (200 devices, 200 Tomcat threads, 60 s)

| Instances | Devices | Tomcat threads | Run | Requests | Errors | Requests/s | p50 (ms) | p99 (ms) | Duration (s) | Source |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| 1 | 200 | 200 | 1 | 19971 | 0 (0.00%) | 332.79 | 8 | 283 | 60.0 | reused from Experiment 1 |
| 1 | 200 | 200 | 2 | 19888 | 0 (0.00%) | 331.42 | 9 | 550 | 60.0 | reused from Experiment 1 |
| 1 | 200 | 200 | 3 | 20023 | 0 (0.00%) | 333.61 | 8 | 641 | 60.0 | reused from Experiment 1 |
| 2 | 200 | 200 | 1 | 18904 | 0 (0.00%) | 314.99 | 10 | 1416 | 60.0 | new run |
| 2 | 200 | 200 | 2 | 19027 | 0 (0.00%) | 317.01 | 12 | 1826 | 60.0 | new run |

**Explanation.** The second instance did **not** improve throughput on this machine. With two
instances, throughput was about 5% lower (315-317 vs 332-334 requests/s), total requests were
lower (18,904/19,027 vs 19,888-20,023; missed 1 s simulator slots), and latency was worse
(p50 10-12 ms vs 8-9 ms, p99 1,416-1,826 ms vs 283-641 ms). The reason is shared resources:
both JVMs use the same H2 file database (`AUTO_SERVER=TRUE`), the same 4-core/8-thread CPU and
disk, one nginx worker, and the same simulator on one host. Two JVMs add GC/heap and
context-switch overhead and contend for H2/file locks; nginx cannot give more total capacity
than the host's database and CPU provide. The second instance is therefore useful for
**availability/failover** (NFR-03), not for scaling throughput in this single-host setup. With
separate hosts and a client/server database, adding instances could scale capacity.

### p50, p99 and why not the average

`p50` is the median request: half of all requests finish faster than it, so it describes the
normal user experience. `p99` is the 99th percentile: 1% of requests are slower than it, so it
shows how long unlucky users wait during queueing or pauses. In these runs p50 stayed at 6-9 ms
(one instance) and 10-12 ms (two instances), while p99 moved from 103-641 ms to 1,416-1,826 ms.
Averages hide that tail: a few slow requests are diluted by thousands of fast ones, so an
average alone would not reveal the overload/pause. The simulator reports p50 and p99 rather than an average for that reason. Note
that server-side interceptor work averaged ~1.77 ms, while client p99 includes connection
scheduling, retries and end-to-end waiting on the shared host.

### Errors

For the final load results, **every one of the 13 distinct load runs had 0 errors (0.00%)**;
simulator stderr was empty, node logs contained no `ERROR`/`Exception` lines, and nginx logged
no 5xx responses. Earlier during development, 200-device runs produced
`HttpTimeoutException`/`HttpConnectTimeoutException` on the client while the server logs still
showed fast requests and no errors. The cause was the simulator's one shared `HttpClient`:
200 virtual threads queued first-time TLS handshakes through the JDK's single selector past the
5 s timeout, and a 200-request shutdown disconnect burst could do the same. The simulator's
`ApiClient` now bounds registrations to 8 in flight and all HTTP requests to 24 in flight with
semaphores (see the Device simulator notes). That only paces connection warm-up; it drops
nothing and retries nothing. After the fix all reported runs completed with 0.00% errors.

### Failover fix: node B survives node A being killed

Node A hosts the shared H2 `AUTO_SERVER` database. Before this fix, killing node A could leave
node B broken: pooled H2 connections still pointed at the dead host (`Database is already closed`,
error 90121), and Hibernate could read the old H2 `ENUM` columns as ordinals
(`No enum constant edu.netwatch.model.DeviceStatus.3`), so valid device keys were rejected with
401 or 500. Two changes fix this:

- `Device.status`, `Device.commandType`, `Device.commandStatus` and `Alert.rule` keep
  `@Enumerated(EnumType.STRING)` and add `@JdbcTypeCode(SqlTypes.VARCHAR)`, so Hibernate creates
  `VARCHAR` columns (matching the ERD above) instead of H2 `ENUM` types.
- `config.H2EvictOverride` is registered as Hikari's
  `spring.datasource.hikari.exception-override-class-name` and forces the pool to evict
  connections on H2 error codes 90121, 90067 and 90098, so the next request opens a fresh
  connection that reconnects to the shared database as the new `AUTO_SERVER` host.

Because the column type changes, the schema must be recreated once: stop all nodes, delete
`monitoring-service/data/`, then start node A and node B again. `ddl-auto: update` will not convert
tables that were created earlier with H2 `ENUM` columns.

**Fix verification (not the NFR-03 load experiment).** On a fresh database, node A and then node B
were started, a device was registered, and heartbeats were sent to node B every ~100 ms while
node A was killed with a forced process kill. The whole cycle (fresh data, start A, start B,
register, kill A, keep heartbeating B) was repeated 5 times. In all 5 cycles every heartbeat
started after the switch returned **204** (29-32 post-kill heartbeats per cycle; the last 10 in
each cycle were all 204) and node B's health stayed 200. In two cycles one request overlapping the
kill returned 500/401, but none after the switch did; node B's log showed H2 error 90067
connections being evicted, with no `No enum constant` or `Database is already closed` errors. The
NFR-03 table below still has to be filled from a new 200-device simulator run.

### Availability test (NFR-03): kill node A during load — NEEDS RERUN

> **Needs a rerun after the H2 failover fix.** The table must be filled from a new real
> 200-device, 1 sample/s, 60 s simulator run on the same Windows machine, with both instances
> behind the committed nginx configuration and node A killed about 20 s into the run. Do not
> reuse an earlier pre-fix run.

Workload: 200 devices at 1 sample/s for 60 s, two instances behind the committed nginx round
robin (`max_fails=2 fail_timeout=10s`), Tomcat 200 threads. Node A is killed (forced) about 20 s
into the run.

| Metric | Result |
|---|---|
| Simulator requests | _to be filled from new run_ |
| Simulator errors | _to be filled from new run_ |
| Requests/s (whole 60 s) | _to be filled from new run_ |
| p50 / p99 | _to be filled from new run_ |
| Duration | _to be filled from new run_ |
| nginx access-log entries / status counts (including 502/504) | _to be filled from new run_ |
| Failed upstream attempts in nginx `error.log` | _to be filled from new run_ |
| Requests served by node A / node B | _to be filled from new run_ |
| Client-visible requests failed during the switch | _to be filled from new run_ |

**How nginx detects the failed instance.** nginx round-robins requests to both `127.0.0.1:8081`
and `127.0.0.1:8082`. After node A is killed, connections to 8081 are refused (`connect() failed
(10061: No connection could be made because the target machine actively refused it)`). The
open-source nginx uses **passive health checks** driven by real traffic, not `/actuator/health`
(active health checks require NGINX Plus). Each failed connection counts toward `max_fails=2`
within `fail_timeout=10s`; when the threshold is reached nginx logs `upstream server temporarily
disabled` and sends traffic only to 8082 for the next 10 s. Because the default
`proxy_next_upstream error timeout` includes upstream connection errors, failed attempts to 8081
that happen before the request is sent are retried on the next upstream (8082) internally, so the
client may see no 502/504. Every 10 s nginx probes the disabled server again; if it is still down,
that single failure is followed by another 10 s disable. Node B completes the load and shutdown
disconnects. The new run should record whether any requests surface as errors, the failed upstream
attempts in `nginx/logs/error.log`, the per-node request counts and any tail-latency change during
the switch. This is why a second instance helps availability even though it did not improve
throughput in Experiment 3.

### NFR answers and remaining interview checks

- **NFR-01 (confidentiality / TLS at nginx):** `POST /api/auth/login` through the public HTTPS
  port is TLS 1.3 on the client-to-nginx leg: the client capture shows TCP handshake, `ClientHello
  (SNI=localhost)` and encrypted Application Data, with no plaintext HTTP request, password or
  JWT; the backend capture on loopback shows the same login and JWT response in plain HTTP on
  `nginx -> 127.0.0.1:8081`. That is acceptable **here** because both instances bind only to
  `127.0.0.1` and live on the same host as nginx, so the plain leg cannot leave the machine or be
  reached externally. It would **not** be acceptable if instances ran on another host or across
  an untrusted network, in a multi-host/container deployment, or under an end-to-end encryption
  policy; the backend leg would then need TLS, a protected private network, or mTLS. Port 80 only
  redirects to HTTPS (`443`).
- **NFR-02 (stateless):** `SecurityConfig` uses `SessionCreationPolicy.STATELESS` and there is no
  HTTP session; authentication is the signed JWT, with the same `netwatch.jwt.secret` configured
  on both nodes. Live check: a token issued by node A was accepted by node B (`GET /api/stats`
  -> **200**), a token issued by node B was accepted by node A (**200**), and a request without a
  token to node B returned **401** with the common JSON error body (`status`, `error`, `message`,
  `path`, `timestamp`). Either node can therefore authenticate an operator.
- **NFR-03 (availability):** the results table **needs a rerun** after the shared-H2 failover fix
  and is left for the team to fill from a new 200-device simulator run (see the availability
  section above). Answer for nginx detection: passive upstream failure accounting with
  `max_fails=2 fail_timeout=10s`, not `/actuator/health`; failed connection attempts before a
  request is sent are retried on the surviving instance through `proxy_next_upstream`. The fix
  itself is documented under "Failover fix: node B survives node A being killed".
- **NFR-04 (observability):** `/actuator/health` returned **200** `{"status":"UP"}` on both node A
  and node B; `/actuator/metrics/jvm.memory.used` without a token returned **401**, and with the
  operator JWT returned **200** with JVM memory data. For the combined NFR-04 demo, node A was
  started with `--netwatch.slow-ms=0` so service calls above 0 ms log a `TimingAspect` warning: a
  `GET /api/stats` through nginx returned **200** with `X-Response-Time: 23ms`, and the same
  request's node A log (thread `exec-8`, `14:15:15.934`/`.936`) contains both
  `Slow service call edu.netwatch.service.StatsService.getStats took 21 ms (threshold 0 ms)` and
  `HTTP GET /api/stats completed status=200 durationMs=23 clientIp=127.0.0.1 forwardedFor=-`.
  Similarly, a device measurement through nginx returned **201** with `X-Response-Time: 138ms`,
  matching node B's interceptor log `durationMs=138`. With the default threshold, `TimingAspect`
  logs only calls slower than `netwatch.slow-ms` (200 ms). See the forwarded-IP note in the
  observability section: `ForwardedHeaderFilter` consumes `X-Forwarded-For` and rewrites
  `remoteAddr`, so `clientIp` is the forwarded client (loopback `127.0.0.1` locally) and raw
  `forwardedFor` is `-`.
- **NFR-05 (load: 200 devices at 1 sample/s):** the three one-instance 200-thread runs in
  Experiment 1/3 delivered 331.42-333.61 requests/s (19,888-20,023 requests in 60 s), p50 8-9 ms,
  p99 283-641 ms, with **0 errors (0.00%)** in every run; the target of 0% errors was met. Explain
  errors as above: the only errors observed during development were client-side simulator
  `HttpClient` timeouts during connection warm-up/shutdown, fixed with the bounded in-flight
  guards; final runs had no errors on client, nodes or nginx.
- **History index:** `idx_measurement_device_time` is a composite index on
  `measurement(device_id, measured_at)`. `MeasurementRepository` history queries use
  `findByDeviceIdOrderByMeasuredAtDescIdDesc` and the `>`, `<` and `between` variants, i.e.
  equality on the leading `device_id` plus an ordered `measured_at` range/newest-first scan.
  H2 can seek directly to that device's entries in the index and read the time range in order,
  instead of scanning all devices' measurements and sorting; it also supports the latest
  measurement lookup. The `id` tie-breaker used when timestamps are equal is not in the index, so
  ties may need a small extra sort.
- **Threshold boundary:** `AlertRulesTest` checks below, exactly at, and above the thresholds.
  The rule is strictly `>`, so readings at the limit raise nothing; only CPU above raises
  `CPU_HIGH`, only memory above raises `MEMORY_HIGH` (memory-only case), and both above raise
  both rules. `MonitoringIntegrationTest` also verifies a reading at the CPU limit does not alert
  and a memory-only violation raises exactly `MEMORY_HIGH`.
- **Silent device vs goodbye (FR-03):** the scheduled heartbeat check marks only `ONLINE` devices
  whose `last_seen` is older than `netwatch.heartbeat-timeout` as `OFFLINE` and raises one
  `DEVICE_OFFLINE` alert per transition; running the check twice does not duplicate it
  (`heartbeatMarksOnlyStaleOnlineDevicesOfflineOnce`). A device that sends explicit goodbye
  (`POST /api/device/{id}/disconnect`) becomes `DISCONNECTED`, not `OFFLINE`, and emits
  `DEVICE_STATUS` with `to=DISCONNECTED` (`WebSocketIntegrationTest`). The simulator's `--silent`
  list stops traffic for named devices after registration to demonstrate the timeout path.
- **Concurrent updates (FR-06):** alert acknowledgement uses `@Version` optimistic locking plus
  `saveAndFlush`; in the shared HTTP test the first acknowledgement returns 200 with
  `acknowledgedBy=operator` and the second returns 409 common JSON with exactly the five error
  fields. Commands use atomic conditional updates, so a duplicate result or a second command
  while one is in progress conflicts with 409.
- **Design question — operator on node A misses events raised on node B:** WebSocket sessions
  live in each instance's memory and events are broadcast only to local sessions, so there is no
  cross-JVM delivery or replay. Two fixes: (1) publish events through a shared pub/sub broker
  (e.g. Redis Pub/Sub, RabbitMQ or Kafka) that every instance subscribes to and then forwards to
  its local WebSocket sessions; or (2) use a single WebSocket owner / sticky gateway and forward
  events raised on other nodes to that node (or relay via HTTP/STOMP) — sticky routing alone
  without forwarding does not deliver cross-node events. The current limitation is documented in
  the WebSocket section.

### Final build and test check

The two Maven projects were built and tested with JDK 21 using each project's wrapper:

```bat
cd monitoring-service
mvnw.cmd clean package
cd ..\device-simulator
mvnw.cmd clean package
```

- `monitoring-service`: **48 tests run, 0 failures, 0 errors, 0 skipped** — `BUILD SUCCESS`.
- `device-simulator`: **18 tests run, 0 failures, 0 errors, 0 skipped** — `BUILD SUCCESS`.
- Total: **66 automated tests**, all passing. The build must not be run while node/simulator
  processes are still running and holding `target/` jars or ports; stop them first.

  restart the simulation : 
- Step 0 — stop old run + clean DB (Terminal tab 1, project root)
  If you started nodes with IntelliJ’s Run/Debug button before, click the red Stop square for them first.

cd C:\Users\LOQ\Desktop\network-monitoring-gateway--2

# stop nginx
C:\laragon\bin\nginx\nginx-1.27.3\nginx.exe -p nginx/ -c nginx.conf -s quit

# stop node A/B if still running
foreach ($port in 8081,8082) {
Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue |
ForEach-Object { taskkill /PID $_.OwningProcess /T /F }
}

# fresh DB (removes devices/measurements/alerts; operator/admin are unchanged)
Remove-Item .\monitoring-service\data -Recurse -Force -ErrorAction SilentlyContinue
Step 1 — start node A (open a new Terminal tab with +)
cd C:\Users\LOQ\Desktop\network-monitoring-gateway--2\monitoring-service
java -jar .\target\monitoring-service-0.0.1-SNAPSHOT.jar
Leave this tab running. Wait for Started NetWatchApplication.

Step 2 — start node B (another new Terminal tab)
cd C:\Users\LOQ\Desktop\network-monitoring-gateway--2\monitoring-service
java -jar .\target\monitoring-service-0.0.1-SNAPSHOT.jar --server.port=8082
Leave this tab running. Wait for Started ....

Step 3 — start nginx (another tab, project root)
cd C:\Users\LOQ\Desktop\network-monitoring-gateway--2
C:\laragon\bin\nginx\nginx-1.27.3\nginx.exe -p nginx/ -c nginx.conf
curl.exe -k https://localhost/actuator/health
Should return {"status":"UP"}.

Step 4 — run
Open https://localhost/live/ in browser → log in admin / admin123.
Simulator (another tab):
cd C:\Users\LOQ\Desktop\network-monitoring-gateway--2\device-simulator
java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 10 1 https://localhost 50
                                                      |  | |               |
                                                      |  | |               +-- duration: 50 seconds (then stop)
                                                      |  | +------------------ base URL: send requests to https://localhost (nginx)
                                                      |  +-------------------- rate: 1 measurement per second, per device
                                                      +----------------------- devices: 10 simulated devices