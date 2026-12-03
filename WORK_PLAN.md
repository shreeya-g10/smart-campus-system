# Smart Campus – Work Plan (Shreeya & Vaidehi)

Endpoints, DTO fields and seed data are defined in [API_CONTRACT.md](API_CONTRACT.md).
This file says **who builds what** and **how we avoid merge conflicts**.

---

## Merge-conflict rules (follow every time)

1. **Strict folder ownership**

   | Owner | May edit |
   |---|---|
   | **Shreeya** | `eureka-server/`, `resident-service/`, `security-alert-service/`, and root files (`pom.xml`, `.gitignore`, `API_CONTRACT.md`, `WORK_PLAN.md`, `README.md`, `docs/`) |
   | **Vaidehi** | `gateway-service/`, `visitor-pass-service/`, `postman/` |

2. **Never "quickly fix" the other person's code**, not even a typo. Message them instead.
3. **Root files are Shreeya's.** Vaidehi requests changes to the contract / `.gitignore`; both agree, then Shreeya edits.
4. **Pull before starting work (⌘T) and pull again before every push.**
5. **Commit only your own files.** In the commit window (⌘K) tick only files inside your folders. If a file you don't own appears, untick it and **Rollback** it.
6. **No project-wide Reformat Code / Optimize Imports.** Run them on your own folder only.
7. **Never commit `.idea/`, `target/`, `*.iml`.** `.gitignore` blocks them; run configurations stay local.
8. **DTOs are copied, not shared.** If you need another service's object, create your own DTO inside your service. No shared module.
9. **Only push code that compiles.** Run your service once before pushing.

### Branch workflow
- Each person works on their own branch (`shreeya-dev`, and Vaidehi's own branch). Never commit directly to `main`.
- When a step works: push your branch → open a **pull request into `main`** on GitHub → merge it.
- After the other person merges, bring their work into your branch: `git pull origin main` (while on your branch).
- Because each person only touches their own folders, PRs merge cleanly.

---

## Handoff points

| # | Pushed by | What | Unblocks |
|---|---|---|---|
| H1 | Shreeya | `resident-service` with seed data + `GET /residents/{id}` | Vaidehi's host validation |
| H2 | Shreeya | `POST /security/logs` and `POST /security/alerts` | Vaidehi's security notifications |
| H3 | Vaidehi | `GET /visitors/passes/active/host/{hostId}` | Shreeya's room audit |

Until a handoff arrives, wrap your Feign calls in `try/catch` so your service still works and can be tested alone. After the handoff, pull and test the real call.

---

## Shreeya

### S1. resident-service (8081) — package `com.smartcampus.resident`
1. `entity/Resident.java` — `@Entity`: `id` (`@Id @GeneratedValue`), `name`, `roomNumber` (`@Column(unique = true)`), `phone`, `email`, `active`.
2. `repository/ResidentRepository.java` — `extends JpaRepository<Resident, Long>` + `Optional<Resident> findByRoomNumber(String roomNumber)`.
3. `controller/ResidentController.java` — `@RestController @RequestMapping("/residents")`:
   - `GET /` → all
   - `GET /{id}` → 404 via `ResponseStatusException(HttpStatus.NOT_FOUND)` if missing
   - `GET /room/{roomNumber}` → 404 if missing
   - `POST /` → save
4. `config/DataSeeder.java` — `CommandLineRunner` inserting the 3 residents from the contract (A-101, A-102, B-205; B-205 `active=false`).
5. Test `localhost:8081/residents` and `localhost:8080/residents`; check H2 console `localhost:8081/h2-console` (JDBC URL `jdbc:h2:mem:residentdb`).
6. Commit + push → tell Vaidehi **H1 done**.

### S2. security-alert-service: logs & alerts (8083) — package `com.smartcampus.security`
1. `entity/SecurityLog.java`, `entity/SecurityAlert.java` — fields from the contract; `@PrePersist` sets `timestamp = LocalDateTime.now()`.
2. `SecurityLogRepository`, `SecurityAlertRepository`.
3. `controller/SecurityController.java` — `@RequestMapping("/security")`: `POST`/`GET` `/logs`, `POST`/`GET` `/alerts`.
4. Test with Postman (POST a log, GET the list).
5. Commit + push → tell Vaidehi **H2 done**.

### S3. security-alert-service: room audit (Feign)
1. `@EnableFeignClients` on `SecurityAlertServiceApplication`.
2. `dto/ResidentDto.java`, `dto/VisitorPassDto.java`, `dto/RoomAudit.java` (`resident`, `activeVisitors`).
3. `client/ResidentClient.java` — `@FeignClient(name = "RESIDENT-SERVICE")`, `GET /residents/room/{roomNumber}`.
4. `client/VisitorPassClient.java` — `@FeignClient(name = "VISITOR-PASS-SERVICE")`, `GET /visitors/passes/active/host/{hostId}`.
5. `controller/AuditController.java` — `GET /security/audit/room/{roomNumber}`:
   - `FeignException.NotFound` from resident → 404
   - visitor call fails (H3 not there yet) → return empty list
6. Push. After H3, pull and test `localhost:8080/security/audit/room/A-101`.

### S4. Documentation
1. `README.md` — overview, architecture diagram, run order (Eureka first), ports, test URLs.
2. `docs/` — screenshots (Eureka dashboard, H2 consoles, Postman results) for the lab record.

---

## Vaidehi

### V1. gateway-service (8080)
Routes are already configured.
1. Pull, run Eureka + gateway + one service, confirm routing through 8080.
2. Optional (good for demo): `filter/LoggingFilter.java` — a `GlobalFilter` logging method, path and response status of every request (proves all traffic goes through the gateway).
3. Commit + push.

### V2. visitor-pass-service: CRUD (8082) — package `com.smartcampus.visitor`
1. `entity/VisitorPass.java` — fields from the contract; `@PrePersist` sets `createdAt`.
2. `repository/VisitorPassRepository.java` — `List<VisitorPass> findByHostIdAndStatusIn(Long hostId, List<String> statuses)`.
3. `controller/VisitorPassController.java` — `@RequestMapping("/visitors/passes")`:
   - `GET /` → all
   - `GET /{id}` → 404 if missing
   - `GET /active/host/{hostId}` → status `APPROVED` or `CHECKED_IN`
4. Commit + push → tell Shreeya **H3 done**.

### V3. visitor-pass-service: pass logic + Feign
1. `@EnableFeignClients` on `VisitorPassServiceApplication`.
2. DTOs: `ResidentDto`, `SecurityLogRequest`, `SecurityAlertRequest`, `CreatePassRequest`.
3. `client/ResidentClient.java` — `@FeignClient(name = "RESIDENT-SERVICE")`, `GET /residents/{id}`.
4. `client/SecurityAlertClient.java` — `@FeignClient(name = "SECURITY-ALERT-SERVICE")`, `POST /security/logs`, `POST /security/alerts`.
5. `service/VisitorPassService.java`:
   - **create** — call `residentClient.getById(hostId)`
     - found and `active` → save `APPROVED` → log `PASS_CREATED`
     - `FeignException.NotFound` or inactive → save `REJECTED` → alert `UNAUTHORIZED_HOST_ATTEMPT`, severity `HIGH`
   - **checkin** — only from `APPROVED` (else 400) → set `checkInTime`, status `CHECKED_IN` → log `CHECK_IN`
   - **checkout** — only from `CHECKED_IN` (else 400) → set `checkOutTime`, status `CHECKED_OUT` → log `CHECK_OUT`
   - Wrap every security call in `try/catch` so a pass still saves if security-alert-service is down.
6. Controller: `POST /`, `PUT /{id}/checkin`, `PUT /{id}/checkout`.
7. After H1 + H2, pull and test through `localhost:8080`.
8. Commit + push.

### V4. Postman collection
`postman/smart-campus.postman_collection.json` (Postman → Export → Collection v2.1). All requests use `http://localhost:8080` and cover the integration scenarios below.

---

## Integration (both, on one laptop)

1. Both commit + push everything, then both pull.
2. Run order: **Eureka → resident → security → visitor → gateway**. Wait ~30 s before testing through the gateway.
3. Scenarios (all through `localhost:8080`):

| # | Request | Expected |
|---|---|---|
| 1 | `GET /residents` | 3 seeded students |
| 2 | `POST /visitors/passes` with `hostId=1` | `APPROVED`; `GET /security/logs` shows `PASS_CREATED` |
| 3 | `POST /visitors/passes` with `hostId=3` (inactive) | `REJECTED`; `GET /security/alerts` shows `UNAUTHORIZED_HOST_ATTEMPT` |
| 4 | `POST /visitors/passes` with `hostId=99` | `REJECTED` + alert |
| 5 | `PUT /visitors/passes/{id}/checkin` | `CHECKED_IN` + `CHECK_IN` log |
| 6 | `GET /security/audit/room/A-101` | resident 1 + the active visitor |
| 7 | `PUT /visitors/passes/{id}/checkout` | `CHECKED_OUT` + `CHECK_OUT` log |
| 8 | `GET /security/audit/room/A-101` again | empty `activeVisitors` |
| 9 | Check-in on a `REJECTED` pass | 400 (message explains why) |
| 10 | `POST /visitors/passes` again for a visitor whose pass is still `APPROVED` / `CHECKED_IN` | 409; `MEDIUM` `DUPLICATE_PASS_ATTEMPT` alert; no new pass |
| 11 | Stop resident-service, then `POST /visitors/passes` | 503; no pass saved, no alert |

4. A failing scenario is fixed by **the owner of that folder**, who pushes; the other person pulls.

---

## Phase 3: Evaluation rubric (20 marks)

### Where we stand

| Criterion | Marks | Needed | Status now |
|---|---|---|---|
| Deployment | 5 | Services running on **Minikube** | ✅ Done: all 6 pods run on Minikube (S8 + V8) |
| Database | 4 | Each service has its own database | ✅ Done (`residentdb`, `visitordb`, `securitydb`) |
| Cross-service communication | 4 | One **synchronous** call + one **asynchronous** event | ✅ Done: Feign (sync) + RabbitMQ `pass.events` (S5 + V5) |
| Resilience | 4 | One service down while others still answer | ✅ Done: tested with `kubectl scale` (S6 + V6b) |
| Security | 3 | **Authentication checked at the gateway** | ✅ Done: HTTP Basic at the gateway + dashboard sign-in (V6 + S7) |

Plan: add **RabbitMQ** for the async event, **HTTP Basic login** at the gateway, then package everything for **Minikube**.
The OpenShift steps (Phase 2) are no longer needed; Minikube replaces them.

### New handoff points

| # | Pushed by | What | Unblocks |
|---|---|---|---|
| H4 | Shreeya | RabbitMQ running + security-alert listens on queue `pass.events` | Vaidehi's event publishing |
| H5 | Vaidehi | Gateway login (HTTP Basic) | Shreeya's dashboard login + Postman auth |
| H6 | Both | Dockerfile for each of your services | Minikube deployment |

**Event contract (agree on this first, copy it into your own DTO):** queue `pass.events`, JSON body
`{ "passId": 1, "visitorName": "Vikram Malhotra", "hostId": 1, "eventType": "CHECK_IN", "message": "Visitor Vikram Malhotra checked in" }`.
`eventType` is `PASS_CREATED`, `CHECK_IN` or `CHECK_OUT`. Security alerts stay as synchronous Feign calls.

### Shreeya

#### S5. RabbitMQ + async consumer (security-alert-service) — **do first**
1. Run RabbitMQ locally: `docker run -d --name rabbitmq -p 5672:5672 -p 15672:15672 rabbitmq:3-management` (UI at <http://localhost:15672>, `guest`/`guest`).
2. Add `spring-boot-starter-amqp` to `security-alert-service/pom.xml`.
3. `application.yml`: `spring.rabbitmq.host: ${RABBITMQ_HOST:localhost}`, port `5672`.
4. `config/RabbitConfig.java` — declare `Queue("pass.events", true)` and a JSON message converter bean.
5. `dto/PassEvent.java` (record with the 5 fields above).
6. `messaging/PassEventListener.java` — `@RabbitListener(queues = "pass.events")` → save a `SecurityLog` from the event.
7. Test: publish a message by hand in the RabbitMQ UI (Queues → `pass.events` → Publish message) → `GET /security/logs` shows it.
8. Commit + push → tell Vaidehi **H4 done**.

#### S6. Resilience demo (security-alert-service + docs)
1. Make the audit's Feign call to visitor-pass return the resident with an empty `activeVisitors` list when visitor-pass is down (already a try/catch; check it and log a warning).
2. Write the demo script in `README.md` → "Resilience demo" (three cases):
   - **resident-service down** → `GET /visitors/passes` and `GET /security/logs` still answer; new pass → `503`, nothing saved.
   - **security-alert-service down** → passes, check-in, check-out still work; events **wait in the RabbitMQ queue**; when it comes back the logs appear (shows async + resilience together).
   - **visitor-pass-service down** → room audit still returns the resident.
3. On Minikube the same demo is `kubectl scale deployment <name> --replicas=0` and `--replicas=1`.

#### S7. Dashboard login (gateway `static/index.html` — agreed exception, Shreeya built this page)
1. After H5: add a small login box (username + password) at the top of the dashboard.
2. Every `fetch` sends `Authorization: Basic <base64(user:pass)>`; keep it in `sessionStorage` only.
3. On `401` show "Login required" and the login box again.
4. Tell Vaidehi before pushing, since the file is in her folder. ✅ Done — login card, `Authorization: Basic` on every call, sign-out, no browser popup (`X-Requested-With`).

#### S8. Docker + Kubernetes for your services
1. `Dockerfile` in `eureka-server/`, `resident-service/`, `security-alert-service/`:
   ```dockerfile
   FROM eclipse-temurin:17-jre
   COPY target/*.jar app.jar
   ENTRYPOINT ["java", "-Xmx256m", "-jar", "/app.jar"]
   ```
2. Folder `k8s/` (new) — one file each, each with a **Deployment + Service**:
   - `k8s/rabbitmq.yaml` — image `rabbitmq:3-management`, Service name `rabbitmq`, port 5672.
   - `k8s/eureka-server.yaml` — Service name **`eureka-server`**, port 3000, type `NodePort` (to open the dashboard).
   - `k8s/resident-service.yaml` — port 8081, env `EUREKA_URI=http://eureka-server:3000/eureka/`.
   - `k8s/security-alert-service.yaml` — port 8083, env `EUREKA_URI` + `RABBITMQ_HOST=rabbitmq`.
   - Use `image: <name>:1.0` and `imagePullPolicy: Never` (images are built inside Minikube).
3. Commit + push → **H6 (Shreeya half)**. ✅ Done — copy `k8s/resident-service.yaml` as the template for V8.

#### S9. Documentation
Update `README.md` (Minikube instead of OpenShift, RabbitMQ in the diagram, login), `API_CONTRACT.md` (event + auth), and the demo script.

### Vaidehi

#### V5. Publish the async event (visitor-pass-service) — after H4
1. Add `spring-boot-starter-amqp`; `application.yml`: `spring.rabbitmq.host: ${RABBITMQ_HOST:localhost}`.
2. `dto/PassEvent.java` (same 5 fields) and a JSON message converter bean.
3. In `VisitorPassService`, replace the three `sendLogQuietly(...)` Feign calls (`PASS_CREATED`, `CHECK_IN`, `CHECK_OUT`) with `rabbitTemplate.convertAndSend("pass.events", event)`, still inside try/catch.
4. Keep the **resident check (Feign, synchronous)** and **alerts (Feign)** as they are; that's the "one synchronous call".
5. Test: create pass, check in, check out → `GET /security/logs` shows all three; stop security-alert, check in → message waits in the queue (RabbitMQ UI), start it again → log appears.
6. Remove `createLog` from `SecurityAlertClient` if no longer used. Commit + push.

#### V6. Authentication at the gateway — can start now
1. Add `spring-boot-starter-security` to `gateway-service/pom.xml` (gateway is WebFlux, so use the reactive config).
2. `config/SecurityConfig.java`:
   - `SecurityWebFilterChain`: permit `/`, `/index.html`, static files; **every `/residents/**`, `/visitors/**`, `/security/**` needs login**; `httpBasic()`; disable CSRF (REST API).
   - `MapReactiveUserDetailsService` with one user, e.g. `guard`, password read from `${GATEWAY_PASSWORD:guard123}` (encoded with `{noop}` or BCrypt).
3. Test: `curl localhost:8080/residents` → **401**; `curl -u guard:guard123 localhost:8080/residents` → 200.
4. Commit + push → tell Shreeya **H5 done**.

#### V6b. (Optional, extra resilience marks) Gateway fallback
Today, when a service is stopped, the gateway answers **500** with no explanation.
1. Add `spring-cloud-starter-circuitbreaker-reactor-resilience4j` to `gateway-service/pom.xml`.
2. On each route add a filter `CircuitBreaker` with `name: <service>-cb` and `fallbackUri: forward:/fallback/<service>`.
3. `controller/FallbackController.java` — `@RequestMapping("/fallback/{service}")` returns **503** with
   `{"message": "<service> is temporarily unavailable, other services are still running"}`.
4. Test: stop visitor-pass → `GET /visitors/passes` gives 503 + message; `GET /residents` still 200.

#### V9. Fix: gateway circuit-breaker timeout (found in the Minikube test) — **before the demo**
The circuit breaker uses Resilience4j's default **1 s** time limit. On Minikube, with resident-service scaled to 0,
`POST /visitors/passes` takes ~1.1 s (visitor-pass correctly answers 503 "Resident Service is unavailable…"),
so the gateway cuts it off and shows the **wrong** fallback: "visitor-pass-service is temporarily unavailable".
A slow first request right after deployment can hit the same thing.
1. In `gateway-service/src/main/resources/application.yml` add:
   ```yaml
   resilience4j:
     timelimiter:
       configs:
         default:
           timeout-duration: 5s
   ```
2. Rebuild the gateway image in Minikube and restart it; scale resident to 0 → the pass request should now show
   "Resident Service is unavailable, so the host cannot be verified."

#### V7. Postman update
1. Collection → **Authorization** tab → Basic Auth, `guard` / `guard123`; every request "Inherit auth from parent".
2. Add request **00 – No login (expect 401)** with Auth = "No Auth".
3. Add requests for the async demo if useful (e.g. logs after check-in).

#### V8. Docker + Kubernetes for your services
1. Same `Dockerfile` in `gateway-service/` and `visitor-pass-service/`.
2. `k8s/visitor-pass-service.yaml` — port 8082, env `EUREKA_URI` + `RABBITMQ_HOST=rabbitmq`.
3. `k8s/gateway-service.yaml` — port 8080, env `EUREKA_URI` + `GATEWAY_PASSWORD`, Service type **`NodePort`** (the only public entry; the 3 domain services stay `ClusterIP`).
4. Commit + push → **H6 (Vaidehi half)**.

### Both — Minikube deployment (one laptop)
1. Pull `main`. Build all jars: `for s in eureka-server resident-service security-alert-service visitor-pass-service gateway-service; do (cd $s && ./mvnw -q clean package -DskipTests); done`
2. Docker Desktop → Settings → Resources → **Memory ≥ 6 GB** (default 4 GB is too small for 6 JVMs + RabbitMQ), then `minikube start --driver=docker --memory 5120 --cpus 4`
3. `eval $(minikube docker-env)` then build images into Minikube: `docker build -t resident-service:1.0 resident-service` (repeat for all 5).
4. `kubectl apply -f k8s/rabbitmq.yaml -f k8s/eureka-server.yaml`, wait until Running (`kubectl get pods -w`), then `kubectl apply -f k8s/`.
5. `minikube service gateway-service --url` → use this URL as `baseUrl` in Postman; `minikube service eureka-server --url` → 4 services UP.
6. Re-run all Postman scenarios + the resilience demo with `kubectl scale`.
7. Screenshots for the record: `kubectl get pods,svc`, Eureka dashboard, 401 without login, 200 with login, RabbitMQ queue, resilience demo.

### Demo checklist (maps to marks)
| Marks | Show |
|---|---|
| Deployment 5 | `kubectl get pods,svc` all Running; gateway opened via `minikube service` |
| Database 4 | Three separate H2 databases (`kubectl port-forward` to each `/h2-console`) |
| Communication 4 | **Sync:** pass creation calls resident (Feign). **Async:** check-in publishes to `pass.events`, security-alert saves the log |
| Resilience 4 | `kubectl scale deployment security-alert-service --replicas=0` → gate still works, events queue, logs appear after scaling back |
| Security 3 | Request without login → 401; with login → 200 |

---

## Phase 2: OpenShift (replaced by Minikube — not needed for the rubric)

### Shreeya
1. Import `eureka-server` from Git — **Context Dir** `/eureka-server`, **Target port** `3000`, name exactly `eureka-server`. Deploy it first.
2. Import `resident-service` (port 8081) and `security-alert-service` (port 8083), each with env var `EUREKA_URI = http://eureka-server:3000/eureka/`.
3. No routes for those two. Create a **Route on `eureka-server`** for the demo dashboard.

### Vaidehi
1. Import `visitor-pass-service` (port 8082) and `gateway-service` (port 8080), each with the same `EUREKA_URI`.
2. Create a **Route on `gateway-service`** — the single public URL.
3. Duplicate the Postman environment with the route URL as base URL; re-run all 9 scenarios.

### Both
- Confirm the cloud Eureka dashboard shows 4 services UP.
- If using one sandbox account, add the other person under **Project → Access** (or share the login); otherwise one person deploys all 5 using the steps above.
