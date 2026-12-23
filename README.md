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