# Demo Video Guide

A script for a 2–3 minute screen recording that shows the system working.
Record it once, upload it, and link it from the README.

## Before recording

1. Start Docker Desktop and the stack, and wait until everything is healthy
   (so the video does not show the first-time image download):

   ```powershell
   docker compose up -d
   docker compose ps
   ```

2. Open three things:
   - the repository page on GitHub (the README with the diagrams);
   - a terminal in the repository folder, with a large font (about 16–18 pt);
   - the [Actions page](https://github.com/karan-sahani-dev/microservices-order-system/actions).
3. Close notifications and anything private: `.env`, passwords, email.
4. If port 8080 is used by something else, set `GATEWAY_PORT` in `.env` and
   use that port everywhere below (for the demo script: `-BaseUrl`).

## Recording tools (free)

- **Xbox Game Bar** (built into Windows): `Win + Alt + R` starts and stops
  recording the current window. Videos are saved in `Videos\Captures`.
- **OBS Studio**: records the whole screen or several windows, with your
  microphone.

Speak in short sentences, or record without voice and add captions later.

## Script

| Time | Show | Say (example) |
|---|---|---|
| 0:00–0:20 | README on GitHub: title and architecture diagram | "This is an event-driven order system with four Spring Boot services, Kafka, MySQL and Redis. Clients only talk to the API gateway." |
| 0:20–0:40 | The order flow diagram | "An order is saved as PENDING together with an outbox event. Kafka carries it to the inventory service, which confirms or rejects it." |
| 0:40–0:55 | Terminal: `docker compose ps` | "The whole stack runs with one command, and every service reports healthy." |
| 0:55–1:35 | Terminal: `.\scripts\demo.ps1` | "The demo adds stock, places a small order and a too-large order. The first is CONFIRMED, the second CANCELLED, and the notification service logs both outcomes with the reason." |
| 1:35–2:10 | Circuit breaker (commands below) | "If the inventory service goes down, the gateway answers 503. After a few failures the circuit opens and answers immediately, and it closes again on its own when the service is back." |
| 2:10–2:30 | GitHub Actions page: a green run | "Every push runs 94 unit and 35 integration tests with Testcontainers, and publishes the Docker images." |
| 2:30–2:45 | README: Quick Start | "Anyone can run it with Docker only. Thanks for watching." |

### Circuit breaker commands

```powershell
docker compose stop inventory-service
1..6 | ForEach-Object { curl.exe -s -o NUL -w "%{http_code}`n" http://localhost:8080/api/inventory/9001 }
docker compose start inventory-service
```

The six requests print `503`; the first few take about 3 seconds each
(the timeout), the rest return at once because the circuit is open. To show
the state changes, run:

```powershell
docker compose logs --since 5m api-gateway | Select-String "State transition"
```

It shows `CLOSED to OPEN`, and after the restart `OPEN to HALF_OPEN` and
`HALF_OPEN to CLOSED`. After `start`, wait until
`docker compose ps` shows inventory-service as healthy again (about
15–30 seconds), then show that the same request returns `200` (product 9001
exists because the demo script created it):

```powershell
curl.exe -s http://localhost:8080/api/inventory/9001
```

Placing an order still works while inventory-service is stopped: it stays
PENDING and is confirmed after the service is back. That is optional extra
footage if you have time.

## After recording

1. Trim the start and end (the Windows Photos/Clipchamp editor is enough).
2. Upload:
   - **YouTube, "Unlisted"**: only people with the link can watch; or
   - **directly on GitHub**: edit `README.md` on github.com and drag the
     `.mp4` file into the editor (up to 10 MB on free accounts). GitHub
     inserts a link that plays inline.
3. Send the link, and it gets added to the top of the README, for example:

   ```markdown
   **Demo video:** [Watch the 3-minute walkthrough](https://youtu.be/...)
   ```
