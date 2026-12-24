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
   C:\laragon\bin\nginx\nginx-1.27.3\nginx.exe -p C:/Users/LOQ/Desktop/netwatch/nginx/ -c nginx.conf
   ```

   (Use whichever `nginx.exe` is installed; the Laragon Windows build is the one used here.)
   Check syntax without starting: add `-t`. Stop: replace `-c nginx.conf` with `-c nginx.conf -s quit`.
4. **Simulator** (from `device-simulator/`): `java -jar target\device-simulator-0.0.1-SNAPSHOT.jar 50 1 https://localhost 60`

If port 443 is unavailable on the machine, change `listen 443 ssl;` to `listen 8443 ssl;` and
change the port-80 redirect to `https://$host:8443$request_uri`; then use `https://localhost:8443`
everywhere (simulator URL, live page, curl).

### What the configuration does

- **Upstream:** `upstream netwatch` round-robins `127.0.0.1:8081` and `127.0.0.1:8082`, each with
  `max_fails=2 fail_timeout=10s`.
- **Forwarded headers:** every proxied request gets `Host`, `X-Real-IP`,
  `X-Forwarded-For` (appending the client) and `X-Forwarded-Proto` (`https`). The monitoring service's
  `server.forward-headers-strategy: framework` consumes these, and Student B's interceptor logs the
  forwarded client IP.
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

## Monitoring Service

Spring Boot 3.5.16 service on Java 21 implementing the shared contract in `CONTRACT.md` without modifying shared gateway/security layers owned by Student B.

### Persistence & Concurrency
- **Tables**: `devices`, `measurements`, and `alerts` managed via JPA/Hibernate.
- **Indexing**: Composite index on `measurements` (`device_id`, `measured_at`, `id`) for deterministic history queries and latest-measurement lookups.
- **Optimistic Locking**: `@Version` on entities plus `saveAndFlush` conflict mapping (`409 Conflict`) on concurrent acknowledgements.
- **Atomic State Transitions**: Repository `@Modifying` queries for command lifecycle (`PENDING -> SENT -> DONE/FAILED`) and heartbeat timeout transitions (`ONLINE -> OFFLINE`), preventing duplicate claims or duplicate offline alerts.

### Alerting & Heartbeat Rules
- **Thresholds**: Strict `>` comparison against configured CPU/memory thresholds (no deduplication; every violating measurement raises an alert).
- **Timeout**: Scheduled heartbeat check marks only stale `ONLINE` devices `OFFLINE` and raises `DEVICE_OFFLINE` once per transition.
- **Errors**: Consistent JSON error responses with ISO-8601 `timestamp` and no stack traces.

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
in real time. With the simulator running, events appear without refreshing the page.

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
  `X-Response-Time: <ms>ms` and logs the HTTP method, path, status, duration and forwarded client
  IP (first `X-Forwarded-For` entry, else `X-Real-IP`, else remote address), e.g.
  `HTTP GET /api/stats completed status=200 durationMs=12 clientIp=203.0.113.7 forwardedFor=203.0.113.7`.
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
