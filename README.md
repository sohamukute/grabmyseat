# GrabMySeat

A ticket booking backend built for flash sales: thousands of people trying to buy a few hundred seats in the same second.

GrabMySeat makes sure no seat is ever sold twice, lets people in through a fair waiting room in the order they arrived, and keeps money consistent across two services even when a server crashes mid-payment.

**Stack:** Java 21, Spring Boot 3.5, PostgreSQL 16, Redis 7, Redisson, Flyway, React + Vite, Gatling, Docker, nginx.

---

## Highlights

| | |
|---|---|
| **Zero double booking** | 400 concurrent users on two instances fighting over 60 seats: 0 failed requests, 0 seats sold twice, every reply a clean 202 or 409. |
| **Fair waiting room** | Join order comes from Redis's own clock, so every instance agrees. Admission runs in batches every 5 s and hands out signed, single use permits pushed live over SSE. |
| **Crash safe payments** | A saga with an append only outbox and a timeout sweeper. Kill both booking JVMs with `kill -9` mid-payment and the system still ends in a correct state: either confirmed or fully refunded. |
| **Horizontally scalable** | Any number of booking instances behind nginx. Locks, counters, queues and events all live in Redis, so the instances coordinate with no sticky sessions. |

---

## Architecture

```
                         ┌──────────────┐
  Browser ──join/book──▶ │    nginx     │
     ▲                   └──────┬───────┘
     │ SSE                      │ round robin
     │            ┌─────────────┴─────────────┐
     │            ▼                           ▼
     └──── Booking service :8080     Booking service :8081
                  │   │                       │   │
                  │   └─────────┬─────────────┘   │
                  ▼             ▼                 │ HTTP + Idempotency-Key
               Redis        PostgreSQL            ▼
       capacity counter     events, seats     Wallet service :8090
       reservations         bookings                 │
       waiting room ZSET    saga_instance            ▼
       seat locks           saga_outbox          Wallet DB
       Pub/Sub fanout                            balances, ledger,
                                                 processed requests
```

---

## How a booking works

### 1. Three layers of protection against double booking

Each layer is cheaper than the one below it and filters out most of the traffic before it gets there.

1. **Redis Lua capacity gate.** One atomic script checks the remaining capacity, takes it, records the reservation and burns the permit. A sold out event is rejected in microseconds without touching Postgres.
2. **Redisson MultiLock on the chosen seats.** Seat ids are sorted before locking so two users can never deadlock. `tryLock(200 ms, lease 10 s)` means a busy seat fails fast instead of queueing up.
3. **Conditional update in Postgres.** `UPDATE seats ... WHERE status = 'AVAILABLE'` is the final source of truth. If the row count doesn't match, the whole transaction rolls back and the Redis reservation is released.

Retries are safe: every request carries a `requestId`, and a repeat returns the original booking instead of creating a new one.

### 2. Waiting room

- Users join a Redis sorted set scored by `TIME` in microseconds, with `ZADD NX` so rejoining never pushes anyone back in line.
- An admission job takes a cluster wide lock whose 4.9 s lease *is* the admission window, so exactly one batch goes out per tick no matter how many instances are running.
- Each admitted user gets an HMAC-SHA256 permit tied to their account and the event. It is checked inside the Lua script, so it can only be used once.
- Positions and permits are pushed over Server-Sent Events. Redis Pub/Sub fans each message out to whichever instance holds that user's connection.

### 3. Payment saga

```
STARTED ─▶ DEBIT_PENDING ─▶ DEBITED ─▶ CONFIRMED
   │             │             │
   └─────────────┴─────────────┴──▶ COMPENSATING ─▶ COMPENSATED
```

- The seat hold, the saga row and its first outbox event commit in **one transaction**, so nothing can be half started.
- An outbox dispatcher reads events in order with a cursor and drives each step. Every state change is a compare and set on `state + version`, so exactly one outcome wins.
- The wallet service uses idempotency keys (`<sagaId>:debit`, `<sagaId>:refund`), a ledger and a `processed_requests` table, so retries never charge twice.
- The wallet locks the user's row for debits and refunds and refuses a debit that arrives after its refund, which closes the slow-debit race.
- A timeout sweeper claims overdue sagas with `FOR UPDATE SKIP LOCKED` and compensates them: refund the money, free the seats, return the capacity.
- The app connects to Postgres as `app_user`, which is only allowed to INSERT into the outbox, so the outbox history can't be changed.

---

## Verified results

Every behaviour below was reproduced and checked against the database, not just the HTTP replies.

- **Load test:** Gatling, 200 virtual users at once on each of two instances (400 total) against 60 seats. 0 failed requests. `check.sql` confirms every booking owns exactly its seats, no seat is taken twice, and the Redis counter matches the seats left.
- **Money:** total wallet debits equal the total of confirmed bookings exactly.
- **Crash drill:** wallet frozen, booking JVM killed with `kill -9` in the middle of the debit, everything restarted. The outbox picks up where it stopped and the saga finishes CONFIRMED with exactly one debit.
- **Timeout drill:** wallet down past the saga deadline. The sweeper compensates, the late debit is refused or refunded, and the user's balance ends up exactly where it started.
- **Two dispatchers:** with two instances running, every saga step is recorded exactly once.
- **Permits:** someone else's permit gets 403, an edited permit gets 403, a second use gets 409.
- **Redis down:** booking fails closed with 503 instead of guessing.

---

## Run it

```bash
docker compose up -d        # Postgres, Redis, nginx on :8000
```

```bash
cd wallet  && mvn -q package -DskipTests && java -jar target/wallet-0.0.1.jar
cd booking && mvn -q package -DskipTests && java -jar target/booking-0.0.1.jar
PORT=8081 java -jar booking/target/booking-0.0.1.jar   # second instance
cd frontend && npm install && npm run dev               # http://localhost:5173
```

Seed data: one show with 60 seats in three price tiers (Premium, Gold, Silver), users `user1` to `user200` (password from `SEED_PASSWORD`, default `pass`), and Rs 10,000 in each wallet.

### Load test

```bash
PERMIT_REQUIRED=false java -jar booking/target/booking-0.0.1.jar
cd load && mvn gatling:test
psql -h localhost -U gms -d booking -f check.sql
```

---

## API

| Method | Path | What it does |
|---|---|---|
| GET | `/api/events` | Show name, venue, date, starting price, seats left |
| GET | `/api/events/{id}/seats` | Seat map with live status and price per seat |
| GET | `/api/me` | Signed in user and wallet balance |
| POST | `/api/events/{id}/waiting-room/join` | Join the queue |
| GET | `/api/events/{id}/waiting-room/stream` | SSE: position, permit, sold out |
| GET | `/api/events/{id}/waiting-room/permit` | Fetch a stored permit after reconnecting |
| POST | `/api/bookings` | Book seats (`X-Permit` header) |
| GET | `/api/bookings` | My tickets |
| GET | `/api/bookings/{id}` | One ticket: seats, amount, status |
| POST | `/wallets/{userId}/debits` | Wallet debit (`Idempotency-Key`) |
| POST | `/wallets/{userId}/refunds` | Wallet refund (`Idempotency-Key`) |
| GET | `/wallets/{userId}/ledger` | Ledger entries |

---

## Layout

```
booking/   booking service: waiting room, three layers, saga, outbox, sweeper
wallet/    wallet service: balances, ledger, idempotency keys
frontend/  React app: show page, live queue, seat map with prices, review and pay, tickets
load/      Gatling simulation and check.sql
nginx/     load balancer in front of the booking instances
initdb/    creates the wallet database
```

## How it was built

The project grew one problem at a time. Each commit starts with the simplest version that works, then a load test or crash drill shows where it breaks, and the next commit fixes exactly that. The commit history reads as that story, from a single `synchronized` method all the way to a distributed saga.
