# Airline booking microservices

Flight search, seat reservation, payment and e-tickets, built as Spring Boot microservices behind an API gateway, with a React portal for passengers and airline staff.

## Architecture

```mermaid
flowchart LR
    portal["React portal<br/>:5178"] -->|"/api, /auth"| gateway["API gateway<br/>:15080"]
    gateway -.->|"service lookup"| discovery["Eureka discovery"]
    gateway --> user["user"]
    gateway --> core["airline-core"]
    gateway --> flight["flight-ops"]
    gateway --> booking["booking"]
    gateway --> payment["payment"]
    flight --> location["location"]
    flight --> inventory["inventory"]
    flight --> core
    booking --> fare["fare"]
    fare --> flight
    booking --> inventory
    booking -->|"refunds"| payment
    payment -->|"booking check"| booking
    payment -->|"payment results"| results{{"Kafka"}}
    results --> booking
    booking -->|"issued tickets"| tickets{{"Kafka"}}
    tickets --> notification["notification"]
    notification --> mailpit["Mailpit<br/>:18025"]
```

| Service | Role |
| --- | --- |
| `cloud/gateway` | Spring Cloud Gateway. Routes `/auth` and `/api` requests, checks JWTs, and rejects tokens revoked at logout (kept in Redis) |
| `cloud/discovery` | Eureka registry the gateway uses to find the services |
| `user-service` | Sign-up, login and user profiles; issues JWTs |
| `airline-core-service` | Airlines, aircraft and fleets |
| `location-service` | Cities and airports |
| `flight-ops-service` | Flights and departures, flight search with a Redis cache |
| `fare-service` | Price quotes for reservations |
| `inventory-service` | Seat counts and seat holds |
| `booking-service` | Reservations and cancellations; confirms bookings from payment results and issues e-tickets |
| `payment-service` | Simulated or Razorpay test-mode payments and refunds; publishes results to Kafka through an outbox table |
| `notification-service` | Emails the e-ticket when a ticket is issued |

Each service has its own database: a MySQL schema, or an embedded H2 file for `notification-service`. The stack also runs Redis, Kafka and Mailpit, a local mail inbox.

Tech stack: Java 17, Spring Boot 4, Spring Cloud Gateway, Eureka, Spring Data JPA and JdbcTemplate, MySQL 8.4, Redis 7, Kafka 4, React 19, Vite, Docker Compose.

```text
cloud/          gateway and discovery
services/       the nine Spring Boot services
common-lib/     shared request and response classes
frontend/       React portal
demo/           start script, seed data and check scripts
compose.phase1.yaml ... compose.phase6.yaml
                Docker Compose files, layered: core services, gateway, reservations,
                payments and Kafka, notifications, search cache
postman/        API requests
```

## Getting started

Requirements: JDK 21, Maven, Docker Desktop, Python 3, and Node.js 22.12 or newer. Run the commands in PowerShell from the repository root.

1. Build the services:

   ```powershell
   mvn -B -DskipTests package
   ```

2. First run only: start the core services, wait for them, and load the sample airline and flights.

   ```powershell
   docker compose -f compose.phase1.yaml up -d
   python -c "import sys; sys.path.insert(0,'demo'); from check_clean_install import wait_http; [wait_http(f'http://127.0.0.1:{p}/',True) for p in (15002,15004,15005)]"
   python demo/seed.py
   ```

3. Start the whole stack (all six Compose files). Payments are simulated by default.

   ```powershell
   ./demo/start-phase2.ps1
   ```

4. Start the portal:

   ```powershell
   npm --prefix frontend ci
   npm --prefix frontend run dev
   ```

5. Open the apps:

   | App | URL |
   | --- | --- |
   | Passenger portal | http://127.0.0.1:5178 |
   | Operations portal | http://127.0.0.1:5178/admin (create an airline owner account once with `python demo/create_demo_owner.py`) |
   | Local mail inbox | http://127.0.0.1:18025 |
