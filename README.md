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
