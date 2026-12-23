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
