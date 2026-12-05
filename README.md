# KobaPay — Event-Driven Microservices (v2.0) 💳⚡🐰

[![Java](https://shields.io)](https://oracle.com)
[![Spring Boot](https://shields.io)](https://spring.io)
[![Spring Cloud](https://shields.io)](https://spring.io)
[![Keycloak](https://shields.io)](https://keycloak.org)
[![RabbitMQ](https://shields.io)](https://rabbitmq.com)
[![Docker](https://shields.io)](https://docker.com)

**KobaPay** is a resilient, event-driven payment gateway and digital wallet infrastructure designed for high-throughput financial transactions across West Africa.

This repository showcases our **Event-Driven Microservices Architecture**, combining **Spring Cloud Gateway** for edge routing, **Keycloak** for centralized OAuth2/OIDC security, and **RabbitMQ** for asynchronous, decoupled inter-service communication.

---

## 🏗️ Event-Driven System Architecture

Synchronous calls are strictly limited to edge ingress. All core business workflows (payment processing, ledger updates, and merchant webhook dispatching) are choreographed asynchronously via **RabbitMQ Topic Exchanges**.

```text
                        ┌──────────────────────┐
                        │   Client Apps / Web  │
                        └──────────┬───────────┘
                                   │ HTTPS / JWT
                                   ▼
                        ┌──────────────────────┐
                        │ Spring Cloud Gateway │ ◄───► ┌──────────────┐
                        │ (Routing, RateLimit) │       │   Keycloak   │
                        └──────────┬───────────┘       │ (OAuth2/OIDC)│
                                   │                   └──────────────┘
                                   ▼
                        ┌──────────────────────┐
                        │   Payment Service    │
                        │ (Mobile Money/Cards) │
                        └──────────┬───────────┘
                                   │ Publishes: payment.initiated / payment.succeeded
                                   ▼
                     ┌───────────────────────────┐
                     │         RabbitMQ          │
                     │  (Topic Exchange & DLQs)  │
                     └──────┬─────────────┬──────┘
                            │             │
      Consumes: payment.*   ▼             ▼   Consumes: payment.* / ledger.*
              ┌─────────────────┐     ┌───────────────────────┐
              │  Wallet/Ledger  │     │ Notification/Webhook  │
              │     Service     │     │        Service        │
              └─────────────────┘     └───────────────────────┘
```

### Core Components & Microservices
* **API Gateway (`spring-cloud-gateway`):** Single entry point handling dynamic routing, Redis-backed rate limiting, circuit breaking (Resilience4j), and JWT token validation.
* **Identity & Access Management (`Keycloak`):** Centralized OAuth2 / OIDC provider managing realm roles (`MERCHANT`, `ADMIN`, `SYSTEM`) and B2B `client_credentials` flows.
* **Event Broker (`RabbitMQ`):** Handles asynchronous message routing using Topic Exchanges, durable queues, retry policies with exponential backoff, and Dead Letter Queues (DLQ) for fault tolerance.
* **Payment Orchestrator Service:** Validates payment requests, enforces idempotency keys, communicates with Mobile Money providers (Orange Money, MTN MoMo, Wave), and publishes domain events.
* **Wallet & Ledger Service:** Consumes payment events to execute double-entry accounting updates and maintain consistent merchant balances.
* **Notification & Webhook Service:** Listens to transaction events to dispatch HMAC-signed HTTP webhooks to merchants and trigger SMS/email receipts.

---

## 🐰 Event-Driven Design & RabbitMQ Topology

To guarantee **at-least-once delivery** and data consistency across distributed databases:
* **Exchange:** `kobapay.events.topic` (Durable Topic Exchange)
* **Routing Keys:**
  * `payment.initiated` — Triggered when a transaction is created.
  * `payment.completed` — Triggered upon provider confirmation; consumed by Ledger & Notification services.
  * `payment.failed` — Triggered on provider rejection or timeout.
  * `ledger.credited` — Triggered once merchant funds are settled.
* **Resilience & DLQ:** Failed consumers automatically route unprocessable messages to `*.dlq` queues after 3 retries for inspection and replay.
* **Idempotent Consumers:** Every event carries a unique `eventId` (UUID) tracked by consumers to prevent duplicate ledger entries.

---

## 🛠️ Tech Stack

* **Backend Framework:** Java 17+, Spring Boot 3.x, Spring Cloud (Gateway, Stream / AMQP)
* **Security & IAM:** Keycloak, Spring Security (OAuth2 Resource Server)
* **Message Broker:** RabbitMQ (Spring AMQP / JSON Jackson Serializer)
* **Databases:** PostgreSQL (Database-per-service), Redis (Rate limiting & Idempotency cache)
* **Observability:** Spring Boot Actuator, Micrometer Distributed Tracing (correlation IDs propagated across HTTP and RabbitMQ headers)
* **Containerization:** Docker & Docker Compose

---

## 🚀 Getting Started

### Prerequisites
* **Docker & Docker Compose**
* **JDK 17+** & **Maven**

### Local Deployment

1. **Clone the repository**
   ```bash
   git clone https://github.com[your-org-or-username]/kobapay-event-driven.git
   cd kobapay-event-driven
   ```

2. **Configure environment variables**
   ```bash
   cp .env.example .env
   ```

3. **Start infrastructure (Keycloak, RabbitMQ, PostgreSQL, Redis)**
   ```bash
   docker-compose up -d keycloak rabbitmq postgres redis
   ```
   *Note: Keycloak auto-imports `kobapay-realm.json` and RabbitMQ initializes exchanges/queues automatically on startup.*

4. **Build and run the microservices**
   ```bash
   ./mvnw clean package -DskipTests
   docker-compose up -d --build
   ```

### Local Management Dashboards

| Service | URL | Credentials / Notes |
| :--- | :--- | :--- |
| **API Gateway** | `http://localhost:8080` | Public API entry point |
| **Keycloak Admin** | `http://localhost:8180` | `admin` / `admin` |
| **RabbitMQ Management** | `http://localhost:15672` | `guest` / `guest` (Monitor queues & message rates) |

---

## 🔐 Quick Test Flow (Keycloak -> Gateway -> RabbitMQ)

1. **Fetch a JWT Token from Keycloak:**
   ```bash
   curl -X POST http://localhost:8180/realms/kobapay/protocol/openid-connect/token \
     -H "Content-Type: application/x-www-form-urlencoded" \
     -d "grant_type=client_credentials" \
     -d "client_id=merchant-app" \
     -d "client_secret=your-client-secret"
   ```

2. **Trigger an Asynchronous Payment via Gateway:**
   ```bash
   curl -X POST http://localhost:8080/api/v1/payments/initialize \
     -H "Authorization: Bearer <ACCESS_TOKEN>" \
     -H "X-Idempotency-Key: 9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d" \
     -H "Content-Type: application/json" \
     -d '{
       "amount": 25000,
       "currency": "XOF",
       "payment_method": "WAVE",
       "customer_phone": "+2250700000000"
     }'
   ```
   *You can observe the `payment.initiated` and `payment.completed` events flowing through the queues in real time via the RabbitMQ Management UI (`http://localhost:15672`).*

---

## 🤝 About the Engineering Team

Architected and developed in **Abidjan, Côte d'Ivoire** by **[Nom de votre future agence]**.  
We specialize in cloud-native Spring Boot microservices, event-driven architectures, IAM security (Keycloak), and scalable fintech platforms.

*Need senior backend engineers to design or scale your distributed architecture? Explore our repositories or reach out to discuss your project.*
