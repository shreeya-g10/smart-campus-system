# Smart Campus – API Contract

This file is the agreement between both team members. Code your Feign clients and DTOs
against **this file**, not against the other person's code. Any change here must be
agreed by both before it is pushed.

All external calls go through the gateway: `http://localhost:8080/...`

## Ownership

| Project | Port | Eureka name | Owner |
|---|---|---|---|
| `eureka-server` | 3000 | `EUREKA-SERVER` | Shreeya |
| `resident-service` | 8081 | `RESIDENT-SERVICE` | Shreeya |
| `security-alert-service` | 8083 | `SECURITY-ALERT-SERVICE` | Shreeya |
| `gateway-service` | 8080 | `GATEWAY-SERVICE` | Vaidehi |
| `visitor-pass-service` | 8082 | `VISITOR-PASS-SERVICE` | Vaidehi |

Rule: only edit folders you own. Pull before you start, push when a piece works.

## Authentication (checked at the gateway)

- Every `/residents/**`, `/visitors/**`, `/security/**` call through the gateway needs **HTTP Basic** login.
- User **`guard`**, password from env `GATEWAY_PASSWORD` (default `guard123` for local demo).
- No login / wrong password → **`401`**. The dashboard page itself (`/`, `/index.html`) is public and shows a sign-in card.
- Services behind the gateway do not check the login; on Kubernetes they are `ClusterIP` (not reachable from outside),
  so the gateway is the only way in.
- When a routed service is stopped, the gateway's circuit breaker answers **`503`**
  `{"message": "<service> is temporarily unavailable, other services are still running"}`.

## Conventions

- Base package: `com.smartcampus.<service>` (`resident`, `visitor`, `security`, `gateway`, `eureka`)
- Timestamps are `LocalDateTime`, **set server-side** (clients send `null` / omit them).
- Enum-like fields are plain `String`s with the exact values listed below.
- Not found → HTTP `404`. Validation failure → HTTP `400`. Conflict (duplicate / already taken) → HTTP `409`.
- A required downstream service is down → HTTP `503`.
- Error responses include a `message` with the reason (`spring.web.error.include-message: always`).
- DTOs used by Feign clients are **copied** into the calling project (no shared module).

---

## 1. Resident Service (`RESIDENT-SERVICE`, 8081) – Shreeya

```java
Resident {
  Long    id;
  String  name;
  String  roomNumber;   // e.g. "A-101"
  String  phone;
  String  email;
  boolean active;
}
```

| Method | Path | Body | Returns |
|---|---|---|---|
| GET | `/residents` | – | `List<Resident>` |
| GET | `/residents/{id}` | – | `Resident` or 404 |
| GET | `/residents/room/{roomNumber}` | – | `Resident` or 404 |
| POST | `/residents` | `Resident` (no id) | created `Resident` |

**Seed data** (inserted on startup by a `CommandLineRunner`):

| id | name | roomNumber | active |
|---|---|---|---|
| 1 | Aarav Sharma | A-101 | true |
| 2 | Diya Patel | A-102 | true |
| 3 | Rohan Iyer | B-205 | **false** (used to demo a rejected pass) |

---

## 2. Visitor Pass Service (`VISITOR-PASS-SERVICE`, 8082) – Vaidehi

```java
VisitorPass {
  Long          id;
  String        visitorName;
  String        visitorPhone;
  String        purpose;
  Long          hostId;        // Resident.id
  String        status;        // APPROVED | REJECTED | CHECKED_IN | CHECKED_OUT
  LocalDateTime createdAt;
  LocalDateTime checkInTime;
  LocalDateTime checkOutTime;
}
```

| Method | Path | Body | Returns |
|---|---|---|---|
| POST | `/visitors/passes` | `{visitorName, visitorPhone, purpose, hostId}` | `VisitorPass` (APPROVED or REJECTED); 409 if the visitor already has an active pass; 503 if RESIDENT-SERVICE is down |
| GET | `/visitors/passes` | – | `List<VisitorPass>` |
| GET | `/visitors/passes/{id}` | – | `VisitorPass` or 404 |
| PUT | `/visitors/passes/{id}/checkin` | – | `VisitorPass` (CHECKED_IN) |
| PUT | `/visitors/passes/{id}/checkout` | – | `VisitorPass` (CHECKED_OUT) |
| GET | `/visitors/passes/active/host/{hostId}` | – | `List<VisitorPass>` with status APPROVED or CHECKED_IN |

**Rules**
- Create: first, if the visitor (matched by `visitorPhone`, or by name when no phone) already has an `APPROVED` or `CHECKED_IN` pass → **409**, nothing saved, `POST /security/alerts` with `alertType = DUPLICATE_PASS_ATTEMPT`, severity `MEDIUM`.
- Then call `GET /residents/{hostId}`.
  - Host exists **and** `active == true` → save `APPROVED`, then `POST /security/logs` with `eventType = PASS_CREATED`.
  - 404 or inactive → save `REJECTED`, then `POST /security/alerts` with `alertType = UNAUTHORIZED_HOST_ATTEMPT`.
  - RESIDENT-SERVICE unreachable → **503**, nothing saved, no alert (an outage is not an unauthorized visitor).
- Check-in: only allowed from `APPROVED` (else 400). Sets `checkInTime`, logs `CHECK_IN`.
- Check-out: only allowed from `CHECKED_IN` (else 400). Sets `checkOutTime`, logs `CHECK_OUT`.

---

## 3. Security Alert Service (`SECURITY-ALERT-SERVICE`, 8083) – Shreeya

```java
SecurityLog {
  Long          id;
  Long          passId;
  String        visitorName;
  Long          hostId;
  String        eventType;   // PASS_CREATED | CHECK_IN | CHECK_OUT
  String        message;
  LocalDateTime timestamp;
}

SecurityAlert {
  Long          id;
  String        alertType;   // UNAUTHORIZED_HOST_ATTEMPT | DUPLICATE_PASS_ATTEMPT
  String        message;
  String        severity;    // LOW | MEDIUM | HIGH
  LocalDateTime timestamp;
}

RoomAudit {
  Resident          resident;
  List<VisitorPass> activeVisitors;
  String warning;          // null normally; set when visitor-pass-service could not be reached
}
```

| Method | Path | Body | Returns |
|---|---|---|---|
| POST | `/security/logs` | `SecurityLog` (no id / timestamp) | created `SecurityLog` |
| GET | `/security/logs` | – | `List<SecurityLog>` |
| POST | `/security/alerts` | `SecurityAlert` (no id / timestamp) | created `SecurityAlert` |
| GET | `/security/alerts` | – | `List<SecurityAlert>` |
| GET | `/security/audit/room/{roomNumber}` | – | `RoomAudit` or 404 |

**Audit rule:** call `GET /residents/room/{roomNumber}`, then
`GET /visitors/passes/active/host/{resident.id}`, and return both.

---

## Who calls whom (Feign)

```
visitor-pass-service  ──► RESIDENT-SERVICE        GET  /residents/{id}
                      ──► SECURITY-ALERT-SERVICE  POST /security/logs, POST /security/alerts
security-alert-service ─► RESIDENT-SERVICE        GET  /residents/room/{roomNumber}
                      ──► VISITOR-PASS-SERVICE    GET  /visitors/passes/active/host/{hostId}
```

---

## Asynchronous events (RabbitMQ)

Synchronous calls (above) wait for an answer. Gate events are **asynchronous**: the sender drops a
message on a queue and carries on; the receiver saves it when it can.

| | |
|---|---|
| Broker | RabbitMQ, host `${RABBITMQ_HOST:localhost}`, port `5672`, user/password `guest`/`guest` (local) |
| Queue | `pass.events` (durable, sent through the default exchange with routing key `pass.events`) |
| Format | JSON, `content_type: application/json` |
| Publisher | visitor-pass-service (Vaidehi) — after `PASS_CREATED`, `CHECK_IN`, `CHECK_OUT` |
| Consumer | security-alert-service (Shreeya) — saves each event as a `SecurityLog` |

```java
// copy into your own service as dto/PassEvent.java
record PassEvent(Long passId, String visitorName, Long hostId,
                 String eventType,   // PASS_CREATED | CHECK_IN | CHECK_OUT
                 String message) {}
```

Example message:
```json
{"passId":1,"visitorName":"Vikram Malhotra","hostId":1,"eventType":"CHECK_IN","message":"Visitor Vikram Malhotra checked in"}
```

- Both sides use Spring AMQP's `JacksonJsonMessageConverter` bean, so objects are sent and received as JSON.
- If security-alert-service is down, events **wait in the queue** and are saved when it starts again.
- Events without `eventType` are ignored (logged as a warning).
- Security **alerts** stay synchronous (`POST /security/alerts` via Feign); `POST /security/logs` remains available for manual use.
