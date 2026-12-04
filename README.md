# Smart Campus – Hostel Room & Visitor Pass System

A microservices-based security and administration system for a college hostel / gated campus.
Residents are registered with their rooms, visitors get digital passes that are validated against
the host resident, and every gate event is logged by a security service that can also audit any room.

Built with **Spring Boot 4.1.2**, **Spring Cloud 2025.1** (Eureka, Gateway, OpenFeign, Resilience4j), **Spring Security**,
**RabbitMQ**, **Java 17** and **H2**, deployed on **Minikube**.

| | |
|---|---|
| Team | Shreeya, Vaidehi |
| Course | Microservices Lab, 7th semester, MSRIT |
| API contract | [API_CONTRACT.md](API_CONTRACT.md) |
| Work split & git rules | [WORK_PLAN.md](WORK_PLAN.md) |

---

## Architecture

```mermaid
flowchart LR
    client([Postman / Browser]) -->|":8080 + login"| gw[GATEWAY-SERVICE<br/>:8080<br/>HTTP Basic login<br/>circuit breaker]

    subgraph registry [Service discovery]
        eureka[(EUREKA-SERVER<br/>:3000)]
    end

    gw -->|"/residents/**"| res[RESIDENT-SERVICE<br/>:8081<br/>H2 residentdb]
    gw -->|"/visitors/**"| vis[VISITOR-PASS-SERVICE<br/>:8082<br/>H2 visitordb]
    gw -->|"/security/**"| sec[SECURITY-ALERT-SERVICE<br/>:8083<br/>H2 securitydb]

    vis -. "Feign: validate host" .-> res
    vis -. "Feign: alerts" .-> sec
    vis == "publish PASS_CREATED / CHECK_IN / CHECK_OUT" ==> mq[[RabbitMQ<br/>queue pass.events]]
    mq == "consume, save log" ==> sec
    sec -. "Feign: resident by room" .-> res
    sec -. "Feign: active visitors" .-> vis

    gw & res & vis & sec -. register .-> eureka
```

- **All external traffic goes through the gateway** (`lb://SERVICE-NAME` routes, resolved via Eureka).
- **Each domain service owns its own H2 database**; services never share tables.
- **Services call each other by Eureka name with OpenFeign**, never by hard-coded URL (synchronous).
- **Gate events are asynchronous**: visitor-pass publishes them to RabbitMQ and security-alert saves them when it can.
- **The gateway checks the login** (Spring Security, HTTP Basic, user `guard`) before any request reaches a service,
  and a **circuit breaker** turns a stopped service into a clear `503` instead of an error.

### Rubric at a glance
| Criterion | Where it is |
|---|---|
| Deployment (Minikube) | [`k8s/`](k8s) + a `Dockerfile` per service — see [Deployment](#deployment-minikube) |
| Own database per service | `residentdb`, `visitordb`, `securitydb` (three separate H2 databases) |
| Sync call + async event | Sync: visitor-pass → resident (Feign). Async: visitor-pass → RabbitMQ `pass.events` → security-alert |
| Resilience | [Resilience demo](#resilience-demo-one-service-down-the-rest-keep-answering) with `kubectl scale … --replicas=0` |
| Security | Gateway login: no login → `401`, `guard` → `200` |

---

## Services

| Service | Port | Eureka name | Database | Responsibility | Owner |
|---|---|---|---|---|---|
| `eureka-server` | 3000 | `EUREKA-SERVER` | – | Service registry + dashboard | Shreeya |
| `gateway-service` | 8080 | `GATEWAY-SERVICE` | – | Single entry point, routes by path | Vaidehi |
| `resident-service` | 8081 | `RESIDENT-SERVICE` | `residentdb` | Students, rooms, contact details | Shreeya |
| `visitor-pass-service` | 8082 | `VISITOR-PASS-SERVICE` | `visitordb` | Issues passes, gate check-in / check-out | Vaidehi |
| `security-alert-service` | 8083 | `SECURITY-ALERT-SERVICE` | `securitydb` | Gate logs, security alerts, room audit | Shreeya |

---

## Inter-service flows

### 1. Pass creation — `POST /visitors/passes`
```mermaid
sequenceDiagram
    participant C as Client
    participant V as VISITOR-PASS
    participant R as RESIDENT
    participant S as SECURITY-ALERT
    C->>V: POST /visitors/passes {visitorName, hostId, ...}
    opt visitor already has an active pass
        V-->>C: 409 Conflict (+ DUPLICATE_PASS_ATTEMPT alert)
    end
    V->>R: GET /residents/{hostId}
    alt host exists and active
        V->>V: save pass APPROVED
        V->>S: POST /security/logs (PASS_CREATED)
    else host missing or inactive
        V->>V: save pass REJECTED
        V->>S: POST /security/alerts (UNAUTHORIZED_HOST_ATTEMPT)
    end
    V-->>C: VisitorPass
```
If resident-service is down the request fails with `503` and nothing is saved, so an outage never creates a false security alert.

### 2. Gate check-in / check-out — `PUT /visitors/passes/{id}/checkin` · `/checkout`
Visitor-pass records the timestamp in its own DB and calls `POST /security/logs` with `CHECK_IN` / `CHECK_OUT`.

### 3. Room security audit — `GET /security/audit/room/{roomNumber}`
```mermaid
sequenceDiagram
    participant C as Client
    participant S as SECURITY-ALERT
    participant R as RESIDENT
    participant V as VISITOR-PASS
    C->>S: GET /security/audit/room/A-101
    S->>R: GET /residents/room/A-101
    S->>V: GET /visitors/passes/active/host/{residentId}
    S-->>C: {resident, activeVisitors, warning}
```
If the room has no resident → `404`. If resident-service is down → `503`.
If visitor-pass is down, the resident is still returned with an empty `activeVisitors` list and a `warning`
("Visitor Pass Service is unavailable…"), so the guard knows the visitor list is unknown, not empty.

### 4. Async gate events — queue `pass.events` (RabbitMQ)
visitor-pass publishes `PASS_CREATED` / `CHECK_IN` / `CHECK_OUT` events; security-alert consumes them and saves a log.
The publisher does not wait, and events wait in the queue while security-alert is down. Format: [API_CONTRACT.md](API_CONTRACT.md#asynchronous-events-rabbitmq).

---

## Resilience demo (one service down, the rest keep answering)

Start everything, create a pass for Vikram (host 1) and check him in. Then stop **one** service at a time
(IntelliJ: red stop button; Minikube: `kubectl scale deployment <name> --replicas=0`, and `--replicas=1` to bring it back).

| Stop this | Still works (through `localhost:8080`) | Fails safely |
|---|---|---|
| **visitor-pass-service** | `GET /residents`, `GET /security/logs`, `GET /security/alerts`; room audit `A-101` still returns Aarav + a `warning` | Pass requests / check-in (the service itself is gone) |
| **resident-service** | `GET /visitors/passes`, check-in / check-out, logs, alerts | New pass → **503** "host cannot be verified", nothing saved, **no false alert**; room audit → 503 |
| **security-alert-service** | New passes, check-in, check-out, residents — the gate keeps running | Logs/alerts can't be read; gate events **wait in the RabbitMQ queue** (see `pass.events` at <http://localhost:15672>) and appear in `GET /security/logs` once it is back |

What to say: *"Each service has its own database and the calls between them are wrapped, so one failure stays
in its own box. A guard at the gate is never blocked because the logging or visitor service is down."*

> H2 is in-memory, so a service that is restarted starts with an empty database (residents are re-seeded).
> Bring services back only at the end of the demo.

---

## Running locally

### Prerequisites
- JDK 17 or newer (21 works)
- IntelliJ IDEA (or Maven via the bundled `./mvnw`)

### Option A — IntelliJ
1. **File → Open** the `smart-campus-system` folder; let Maven import all 5 modules.
2. Run the main classes **in this order**:
   1. `EurekaServerApplication`
   2. `ResidentServiceApplication`
   3. `SecurityAlertServiceApplication`
   4. `VisitorPassServiceApplication`
   5. `GatewayServiceApplication`
3. Open <http://localhost:3000> — all 4 clients should show **UP**.
4. Wait ~30 s after the gateway starts before calling `localhost:8080` (it returns `503` until it has fetched the registry).
5. Open the **Hostel Gate Security Dashboard** at <http://localhost:8080/> — a one-page UI (served by the gateway from `gateway-service/src/main/resources/static/index.html`) to request passes, check visitors in/out, audit rooms and watch the security log, all through the same gateway routes.
   Sign in as **`guard`** (password `guard123`, or whatever `GATEWAY_PASSWORD` is set to). The gateway checks the login on every API call; without it every route returns `401`.

### Option B — terminal
```bash
for s in eureka-server resident-service security-alert-service visitor-pass-service gateway-service; do (cd $s && ./mvnw -q clean package -DskipTests); done
```
then start each jar (Eureka first):
```bash
java -jar eureka-server/target/eureka-server-0.0.1-SNAPSHOT.jar
java -jar resident-service/target/resident-service-0.0.1-SNAPSHOT.jar
java -jar security-alert-service/target/security-alert-service-0.0.1-SNAPSHOT.jar
java -jar visitor-pass-service/target/visitor-pass-service-0.0.1-SNAPSHOT.jar
java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar
```

### Seed data
`resident-service` inserts these on every start (H2 is in-memory):

| id | name | room | active |
|---|---|---|---|
| 1 | Aarav Sharma | A-101 | true |
| 2 | Diya Patel | A-102 | true |
| 3 | Rohan Iyer | B-205 | **false** — use to demo a rejected pass |

### H2 consoles
| Service | URL | JDBC URL |
|---|---|---|
| resident | <http://localhost:8081/h2-console> | `jdbc:h2:mem:residentdb` |
| visitor-pass | <http://localhost:8082/h2-console> | `jdbc:h2:mem:visitordb` |
| security-alert | <http://localhost:8083/h2-console> | `jdbc:h2:mem:securitydb` |

User `sa`, empty password.

---

## API quick reference (all via `http://localhost:8080`)

| Method | Path | Description |
|---|---|---|
| GET | `/residents` | All residents |
| GET | `/residents/{id}` | One resident (404 if missing) |
| GET | `/residents/room/{roomNumber}` | Resident in a room (404 if empty) |
| POST | `/residents` | Add a resident (`active` defaults to `true`; 409 if the room is taken) |
| POST | `/visitors/passes` | Request a pass `{visitorName, visitorPhone, purpose, hostId}` (409 if the visitor already has an active pass) |
| GET | `/visitors/passes` | All passes |
| GET | `/visitors/passes/{id}` | One pass |
| PUT | `/visitors/passes/{id}/checkin` | Gate check-in (only from `APPROVED`) |
| PUT | `/visitors/passes/{id}/checkout` | Gate check-out (only from `CHECKED_IN`) |
| GET | `/visitors/passes/active/host/{hostId}` | Active passes for a resident |
| GET | `/security/logs` | Gate event log (newest first) |
| POST | `/security/logs` | Record a gate event |
| GET | `/security/alerts` | Security alerts (newest first) |
| POST | `/security/alerts` | Raise an alert (severity defaults to `MEDIUM`) |
| GET | `/security/audit/room/{roomNumber}` | Resident + active visitors for a room |

Full field definitions: [API_CONTRACT.md](API_CONTRACT.md).

### Demo script
Every call needs the gateway login (`-u guard:guard123`); without it the gateway answers `401`.
```bash
curl -i localhost:8080/residents            # 401 Unauthorized
alias c='curl -u guard:guard123'
c localhost:8080/residents
c -X POST localhost:8080/visitors/passes -H 'Content-Type: application/json' \
     -d '{"visitorName":"Vikram Malhotra","visitorPhone":"9876543210","purpose":"Group Project Discussion","hostId":1}'
c -X POST localhost:8080/visitors/passes -H 'Content-Type: application/json' \
     -d '{"visitorName":"Neha Sen","visitorPhone":"9876543211","purpose":"Deliver Books","hostId":3}'
c -X PUT localhost:8080/visitors/passes/1/checkin
c localhost:8080/security/audit/room/A-101
c -X PUT localhost:8080/visitors/passes/1/checkout
c localhost:8080/security/logs          # arrives via RabbitMQ, a moment after each action
c localhost:8080/security/alerts
```

---

## Deployment (Minikube)

Every service reads its addresses from environment variables, so the same jars run locally and on Kubernetes:
`EUREKA_URI` (default `http://localhost:3000/eureka/`) and `RABBITMQ_HOST` (default `localhost`).
Kubernetes files are in [`k8s/`](k8s); each service folder has a `Dockerfile`.

| k8s file | Service type | Notes |
|---|---|---|
| `rabbitmq.yaml` | ClusterIP | Broker for `pass.events` |
| `eureka-server.yaml` | **NodePort 30300** | Service name must be `eureka-server` |
| `resident-service.yaml` | ClusterIP | Internal only |
| `security-alert-service.yaml` | ClusterIP | Internal only, `RABBITMQ_HOST=rabbitmq` |
| `visitor-pass-service.yaml` | ClusterIP | Internal only |
| `gateway-service.yaml` | **NodePort** | The single public entry point |

```bash
# 0. Docker Desktop → Settings → Resources → Memory: at least 6 GB
# 1. build the jars
for s in eureka-server resident-service security-alert-service visitor-pass-service gateway-service; do (cd $s && ./mvnw -q clean package -DskipTests); done
# 2. start the cluster and point docker at Minikube's Docker
minikube start --driver=docker --memory 5120 --cpus 4
eval $(minikube docker-env)
# 3. build the images inside Minikube (no registry needed; k8s files use imagePullPolicy: Never)
for s in eureka-server resident-service security-alert-service visitor-pass-service gateway-service; do docker build -t $s:1.0 $s; done
# 4. deploy: broker and registry first, then the rest
kubectl apply -f k8s/rabbitmq.yaml -f k8s/eureka-server.yaml
kubectl wait --for=condition=ready pod -l app=eureka-server --timeout=180s
kubectl apply -f k8s/
kubectl get pods,svc                      # wait for all 6 Running, then ~2 more minutes
# 5. open it
minikube service eureka-server --url      # Eureka dashboard
minikube service gateway-service --url    # use as baseUrl in Postman / open the dashboard
```

After a deploy or restart, wait about 2 minutes before the first request: the services refresh each
other's addresses from Eureka every 30 s, and until then a call can still go to an old pod (503).

Useful while demoing: `kubectl logs deploy/security-alert-service`, `kubectl port-forward svc/rabbitmq 15672:15672`
(RabbitMQ UI), `kubectl port-forward svc/resident-service 8081:8081` then <http://localhost:8081/h2-console>,
and `kubectl scale deployment <name> --replicas=0` / `=1` for the resilience demo.

---

## Repository layout

```
smart-campus-system/
├── pom.xml                  # aggregator (5 modules)
├── API_CONTRACT.md          # endpoints & DTOs agreed by both members
├── WORK_PLAN.md             # task split, handoffs, merge-conflict rules
├── docs/                    # screenshots for the lab record
├── k8s/                     # Kubernetes files for Minikube
├── eureka-server/
├── gateway-service/
├── resident-service/        # entity / repository / controller / config(DataSeeder)
├── visitor-pass-service/
└── security-alert-service/  # entity / repository / controller / client / dto
```

## Git workflow
Each member works on a personal branch (`shreeya-dev`, Vaidehi's branch), touches only the folders they own,
and merges into `main` through a pull request. See [WORK_PLAN.md](WORK_PLAN.md) for the rules.
