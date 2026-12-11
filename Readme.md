# Trimly

> A production-oriented URL shortener backend built with **Spring Boot 4.0.2, Spring Security, PostgreSQL, Redis, and Apache Kafka**.

> **Build compatibility note:** The checked-in `pom.xml` sets `java.version` to **17**, and the `Dockerfile` uses Java 17 build/runtime images, although Spring Boot 4.0.2 officially requires Java 17 or newer. Validate the exact production runtime and tests before changing Java versions. This README documents repository configuration, not an independently verified deployment.

**Live Application:** [Open Trimly](https://trimly.s-ibrahim-devx.workers.dev/about)  
**Frontend Source:** [trimly-frontend](https://github.com/ibrahimBytes/trimly-frontend)  
**Backend Source:** [ibrahimBytes/trimly](https://github.com/ibrahimBytes/trimly)

Trimly is a URL shortening and link analytics platform that transforms long URLs into short, shareable links with custom aliases, expiration, authentication, access control, and click analytics.

The application follows a simple workflow:

**Create → Share → Resolve → Manage → Analyse**

Trimly is a public-source-code project with a separate [React/TypeScript frontend repository](https://github.com/ibrahimBytes/trimly-frontend). This repository contains the Spring Boot backend, local infrastructure configuration, database migrations, and tests. Publicly visible source code does not, by itself, grant redistribution or modification rights; see [License](#license).

---

## Table of Contents

- [Product Preview](#product-preview)
- [Features](#features)
- [Technology Stack](#technology-stack)
- [Architecture](#architecture)
- [Request Flows](#request-flows)
- [Asynchronous Analytics](#asynchronous-analytics)
- [Security and Authentication](#security-and-authentication)
- [Database and Caching](#database-and-caching)
- [REST API](#rest-api)
- [Analytics](#analytics)
- [Performance Engineering](#performance-engineering)
- [Getting Started](#getting-started)
- [Configuration](#configuration)
- [Testing](#testing)
- [Project Structure](#project-structure)
- [Deployment](#deployment)
- [Engineering Decisions](#engineering-decisions)
- [Security Guidelines](#security-guidelines)
- [Contributing](#contributing)
- [License](#license)

---

# Product Preview

### Link Management

Create and manage short links from a focused workspace.

<p align="center">
  <img src="src/screenshots/links.png" width="900" alt="Trimly link management">
</p>

### Analytics Dashboard

Monitor link activity and analyse click performance over time.

<p align="center">
  <img src="src/screenshots/analytics.png" width="900" alt="Trimly analytics dashboard">
</p>

### Account and Security

Manage account information, authentication, security, and workspace preferences.

<p align="center">
  <img src="src/screenshots/settings.png" width="900" alt="Trimly account and security settings">
</p>

---

# Features

### URL Management

- Short URL generation.
- Custom aliases.
- Link expiration.
- User-owned links.
- Link management.
- URL validation.

### Authentication and Security

- JWT-based authentication.
- Spring Security integration.
- BCrypt password hashing.
- Google Sign-In.
- Two-factor authentication.
- User-scoped resource access.
- Rate limiting.

### Caching and Data Management

- Redis caching for URL resolution.
- PostgreSQL persistent storage.
- Flyway database migrations.
- Database indexing and query optimisation.

### Asynchronous Processing

- Apache Kafka event streaming.
- Asynchronous click analytics.
- Background analytics persistence.
- Graceful degradation when Kafka is unavailable.

### Testing and Engineering

- 35 REST API endpoints.
- Previously documented baseline: 71 passing automated tests across 9 test suites (not revalidated for this README update).
- JUnit and Mockito.
- JaCoCo test coverage.
- Maven build automation.
- Docker-based infrastructure.

---

# Technology Stack

| Layer | Technology |
|---|---|
| Java toolchain (checked-in configuration) | Java 17 |
| Backend Framework | Spring Boot 4.0.2 |
| Security | Spring Security |
| Authentication | JWT |
| Password Hashing | BCrypt |
| ORM | Spring Data JPA / Hibernate |
| Database | PostgreSQL |
| Caching | Redis |
| Event Streaming | Apache Kafka |
| Rate Limiting | Bucket4j |
| Database Migrations | Flyway |
| Testing | JUnit 5, Mockito |
| Code Coverage | JaCoCo |
| Build Tool | Maven |
| Containerisation | Docker, Docker Compose |
| Web Interface | React 19 / TypeScript (separate frontend repository); legacy Thymeleaf templates in this backend |

---

# Architecture

Trimly uses PostgreSQL as its persistent data store, Redis as its caching layer, and Apache Kafka for asynchronous analytics processing. The web frontend is a separate React application hosted behind a Cloudflare Worker. The Worker serves frontend assets, proxies `/api/*` requests to this backend, and sends single-segment short-link paths to `/api/urls/{shortCode}`; the backend controls resolution and redirect responses.

```text
                         ┌──────────────┐
                         │    Client    │
                         └──────┬───────┘
                                │
                                ▼
                       ┌──────────────────┐
                       │   Spring Boot    │
                       │       API        │
                       └────┬─────┬────┬──┘
                            │     │    │
               ┌────────────┘     │    └────────────┐
               ▼                  ▼                 ▼
        ┌────────────┐     ┌───────────┐     ┌───────────┐
        │ PostgreSQL │     │   Redis   │     │   Kafka   │
        │   Source   │     │   Cache   │     │ Analytics │
        │  of Truth  │     │           │     │   Events  │
        └────────────┘     └───────────┘     └─────┬─────┘
                                                   │
                                                   ▼
                                           ┌────────────────┐
                                           │ Click Consumer  │
                                           │                │
                                           │ → PostgreSQL   │
                                           └────────────────┘
```

## Component Responsibilities

| Component | Responsibility |
|---|---|
| Spring Boot | REST API and business logic |
| Spring Security | Authentication and access control |
| JWT | Stateless authentication |
| PostgreSQL | Persistent application and analytics data |
| Redis | High-speed URL resolution |
| Apache Kafka | Asynchronous event processing |
| Flyway | Database schema versioning |
| Bucket4j | Request rate limiting |
| Docker | Reproducible infrastructure |

---

# Request Flows

## 1. Create Short URL

```text
Client
  │
  ▼
Spring Boot API
  │
  ├── Validate URL / alias
  │
  ├── Authenticate and authorise
  │
  ├── Persist link
  │       │
  │       ▼
  │   PostgreSQL
  │
  └── Cache link
          │
          ▼
        Redis
```

The application validates the request, verifies the applicable access permissions, persists the URL in PostgreSQL, and populates Redis for subsequent resolution.

## 2. Resolve Short URL

```text
Client
  │
  ▼
GET /{shortCode}
  │
  ▼
Redis
  │
  ├── Cache hit ──────────────► Redirect
  │
  └── Cache miss
          │
          ▼
       PostgreSQL
          │
          ▼
        Redis
          │
          ▼
        Redirect
```

Redis provides a performance layer while PostgreSQL remains the authoritative source of application data.

## 3. Analytics Processing

```text
Short URL Request
       │
       ▼
     Resolve
       │
       ├──────────────► 302 Redirect
       │
       ▼
   Kafka Event
       │
       ▼
Analytics Consumer
       │
       ▼
   PostgreSQL
```

Click analytics are processed asynchronously to separate analytics persistence from URL resolution.

---

# Asynchronous Analytics

One of Trimly's architectural decisions is separating URL resolution from analytics persistence.

### Synchronous Approach

```text
GET /{code}
    │
    ▼
Redis lookup
    │
    ▼
Database INSERT
    │
    ▼
302 Redirect
```

### Kafka-Based Approach

```text
GET /{code}
    │
    ▼
Redis lookup
    │
    ├──────────────► 302 Redirect
    │
    ▼
Kafka publish
    │
    ▼
Background Consumer
    │
    ▼
PostgreSQL
```

The Kafka-based approach separates analytics database writes from the redirect request path. Event publication is initiated during redirect handling, but persistence is normally performed by the consumer. When `TRIMLY_KAFKA_ANALYTICS_ENABLED=false`, the controller instead persists click events directly as a fallback, which may add database latency.

This reduces direct database pressure on URL resolution and allows analytics persistence to be handled independently.

### Architectural Benefits

- Separation of redirect and analytics workloads.
- Background event processing.
- Independent analytics persistence.
- Better control over database write workloads.
- Reduced coupling for analytics writes, though broker failures and dropped events remain possible.

---

# Security and Authentication

Trimly uses Spring Security and JWT-based authentication to protect user-specific operations.

### Authentication

- JWT-based authentication.
- Password hashing using BCrypt.
- Google Sign-In.
- Two-factor authentication.
- Protected application endpoints.

### Authorisation

- User-scoped resources.
- Protected link management.
- Access-controlled analytics.
- Separation between public redirects and authenticated management operations.

Public short-link resolution does not require the link owner to authenticate.

Management and analytics operations require appropriate authentication and authorisation.

---

# Database and Caching

## PostgreSQL

PostgreSQL is the source of truth for persistent application state.

It stores:

- Short URLs.
- Destination URLs.
- Expiration information.
- Ownership information.
- Click analytics.
- Other application data.

## Redis

Redis provides high-speed access to frequently resolved URLs.

Caching is used for:

- Short-code to destination URL resolution.
- User-scoped long-URL to short-code lookups.

The current Bucket4j rate-limiter uses process-local memory, not Redis.

A cache miss falls back to PostgreSQL and repopulates the cache.

> Cache for performance. Persist for correctness.

---

# REST API

Trimly implements **35 REST API endpoints** covering application operations, authentication, URL management, and analytics.

The following examples illustrate representative API operations.

## Create Short URL

```http
POST /api/urls
Content-Type: application/json
```

### Example Request

```json
{
  "longUrl": "https://example.com/very/long/path",
  "customAlias": "my-link",
  "expirationTime": "2027-12-31T23:59:59"
}
```

### Request Fields

| Field | Required | Description |
|---|---|---|
| `longUrl` | Yes | Destination URL |
| `customAlias` | No | Custom short code |
| `expirationTime` | No | Expiration timestamp in the application's local date-time representation |

Custom aliases must contain 1–8 letters, digits, underscores or hyphens and must not collide with reserved routes.

### Example Response

```http
201 Created
```

```json
{
  "shortUrl": "http://localhost:8080/aB3xYz1",
  "shortCode": "aB3xYz1",
  "longUrl": "https://example.com/very/long/path",
  "expirationTime": "2026-12-31T23:59:59"
}
```

## Resolve Short URL

```http
GET /api/urls/{shortCode}
```

Possible responses:

| Status | Description |
|---|---|
| `302` | Active link |
| `410` | Expired link |
| `404` | Unknown short code |

A successful redirect attempts to record an analytics event. Best-effort publishing means a click is not guaranteed to be persisted when Kafka or downstream storage fails.

**Note:** These are representative endpoint examples, not the complete API specification.

---

# Analytics

Trimly processes click events through Apache Kafka and persists analytics data in PostgreSQL.

Analytics can include:

- Click counts.
- Activity over time.
- IP information.
- User-agent information.
- Link-specific statistics.

The analytics processing architecture separates event generation from database persistence.

---

# Performance Engineering

Trimly uses Redis caching and Kafka-based asynchronous processing to improve the efficiency of URL resolution and analytics ingestion.

### Performance Objectives

- Minimise redirect latency.
- Reduce unnecessary database reads.
- Separate analytics writes from redirect processing.
- Control database write workloads.
- Maintain efficient resource utilisation.

Performance improvements should be evaluated using reproducible benchmarks rather than assumptions.

Relevant metrics include:

- Minimum response time.
- Mean response time.
- P50 latency.
- P95 latency.
- P99 latency.
- Throughput.
- Error rate.

---

# Getting Started

## Prerequisites

Install:

- JDK 17 (matching `pom.xml` and `Dockerfile`; verify the project compiles with the selected runtime)
- Maven wrapper (included) or Maven 3.9+
- Docker
- Docker Compose

## 1. Clone the Repository

```bash
git clone https://github.com/ibrahimBytes/trimly.git
cd trimly
```


## 2. Start Infrastructure

```bash
docker compose up -d
```

Expected local services:

```text
PostgreSQL → localhost:5431
Redis      → localhost:6380
Kafka      → localhost:9092
```

## 3. Configure Environment Variables

A `JWT_SECRET` value is required for startup. Supply a securely generated secret through a local environment variable or a private development-only configuration file (never commit it). The checked-in Compose file contains **example development credentials only**, not production-safe passwords. Do not expose its unauthenticated local Redis or plaintext Kafka listeners to untrusted networks.

Other configuration (database, Google OAuth, Redis and Kafka) is controlled by environment variables described below. Never copy production secrets or data into local or staging environments.

## 4. Start the Application

```bash
./mvnw spring-boot:run
```

Flyway automatically applies database migrations during startup.

The application becomes available at:

```text
http://localhost:8080
```

## 5. Stop Infrastructure

```bash
docker compose down
```

---

# Configuration

Application configuration is defined in:

```text
src/main/resources/application.yaml
```

### Configuration Reference

| Property | Default |
|---|---|
| Server port | `8080` |
| PostgreSQL | `localhost:5431` |
| Redis | `localhost:6380` |
| Kafka | `localhost:9092` |
| Kafka consumer group | `analytics-consumer-group` |
| Rate limit | `20 requests/minute/IP` |
| Cleanup schedule | Hourly |

### Environment Variables

Frequently used overrides in `application.yaml` and `render.yaml`:

```text
PORT
SPRING_DATASOURCE_URL
SPRING_DATASOURCE_USERNAME
SPRING_DATASOURCE_PASSWORD
SPRING_DATA_REDIS_URL
KAFKA_SERVERS
KAFKA_SECURITY_PROTOCOL
KAFKA_SASL_MECHANISM
KAFKA_SASL_JAAS_CONFIG
JWT_SECRET
GOOGLE_CLIENT_ID
APP_PUBLIC_BASE_URL
RATE_LIMIT
TRIMLY_URL_CACHE_ENABLED
TRIMLY_KAFKA_ANALYTICS_ENABLED
```

The default local database is `jdbc:postgresql://localhost:5431/url_shortener`; the default Redis URL is `redis://localhost:6380`. Configure managed-service TLS, authentication, and access controls separately for each environment. The Kafka defaults are local-only; production settings may use authenticated `SASL_SSL`.

**Rate limiting:** `RateLimitFilter` applies a Bucket4j in-memory per-client-IP limit to POST requests; its bucket map is process-local, **not distributed Redis-backed rate limiting**. This matters for multi-instance deployments. Reverse-proxy/IP-header trust should be reviewed before relying on it for abuse control.

---

# Testing

Earlier project documentation reported the following test counts. They are **historical claims, not results of a test run performed as part of this README edit**:

<details>
<summary><strong>Test Metrics</strong></summary>

| Metric | Result |
|---|---:|
| REST API endpoints | 35 |
| Previously reported passing automated tests | 71 |
| Previously reported test suites | 9 |
| Test framework | JUnit 5 |
| Mocking framework | Mockito |
| Coverage tool | JaCoCo |

</details>

The test suite validates application behaviour across multiple components.

Testing areas include:

- REST API functionality.
- URL generation and management.
- Authentication and access control.
- Redis caching.
- Analytics processing.
- Kafka event handling.
- Database operations.
- Expiration and cleanup.
- Request validation and error handling.

### Run Tests

```bash
./mvnw clean verify
```

This executes the Maven verification lifecycle, including configured tests and JaCoCo report generation/checks. Consult the command's output for the actual pass/fail and coverage results. Do not infer a passing current suite from historical counts.

---

# Project Structure

```text
src/main/java/com/example/URLShortener/
├── UrlShortenerApplication.java
│
├── config/
│   ├── KafkaConfig.java
│   ├── RateLimitFilter.java
│   └── FilterConfig.java
│
├── controllers/
│   ├── urlController.java
│   └── WebController.java
│
├── dto/
│   ├── URLRequest.java
│   ├── URLResponse.java
│   ├── AnalyticsResponse.java
│   └── ClickEventMessage.java
│
├── models/
│   ├── URL.java
│   └── ClickEvent.java
│
├── repository/
│   ├── UrlRepository.java
│   └── ClickEventRepository.java
│
└── services/
    ├── UrlService.java
    ├── AnalyticsService.java
    ├── ClickEventConsumer.java
    ├── CleanupService.java
    └── Base62Encoder.java

src/main/resources/
├── application.yaml
├── db/
│   └── migration/
└── templates/
    ├── index.html
    └── analytics.html
```

---

# Deployment

Trimly uses a containerised backend deployment configuration. `render.yaml` defines a free-plan Render web service, and the frontend lives in a separate Cloudflare Worker repository. The backend's configurable integrations include managed PostgreSQL (Neon), Redis (Upstash), and Kafka (Aiven), depending on environment settings. Verify actual deployment status independently.

```text
                  Cloud Environment

              ┌────────────────────┐
              │  Spring Boot App   │
              │     Container      │
              └───────┬────────────┘
                      │
           ┌──────────┼──────────┐
           ▼          ▼          ▼
       PostgreSQL   Redis      Kafka
        Managed    Managed    Managed
```

### Deployment Principles

The current `Dockerfile` builds and runs on Java 17. Avoid changing the production Java version, database/cache endpoints, or security settings solely to match documentation.

- Containerised application runtime.
- Managed PostgreSQL.
- Managed Redis.
- Managed Kafka.
- Environment-based configuration.
- Automated database migrations.
- Health checks.
- Externalised secrets.
- Reproducible deployment.

---

# Engineering Decisions

### 1. PostgreSQL as the Source of Truth

Redis improves lookup performance but does not replace durable persistence.

### 2. Redis for Frequently Accessed Data

Short-link resolution is a frequent operation, making caching an effective performance optimisation.

### 3. Kafka for Analytics Processing

Analytics persistence is separated from the redirect path through asynchronous event processing.

### 4. JWT for Authentication

JWT-based authentication allows protected application operations to verify user identity through signed tokens.

### 5. Public Resolution and Private Ownership

Short links are publicly resolvable while management operations remain protected by authentication and authorisation.

### 6. Flyway for Schema Management

Database changes are version-controlled and applied through migrations.

### 7. Rate Limiting for Request Control

Bucket4j limits requests to reduce excessive traffic against the application.

### 8. Scheduled Expiration Cleanup

Expired URLs are removed from persistent storage and the cache through scheduled cleanup.

---

# Security Guidelines

Trimly is a public-source-code project. Its application implementation is publicly accessible.

However, public source-code availability does not mean production credentials should be public.

Never commit:

- Database passwords.
- JWT signing secrets.
- OAuth client secrets.
- API keys.
- Redis credentials.
- Kafka credentials.
- Private keys.
- Production environment files.
- Personal access tokens.

### Security Practices

- Use environment variables for sensitive configuration.
- Maintain an appropriate `.gitignore`.
- Use secure deployment environment configuration.
- Rotate credentials if accidentally exposed.
- Review Git history for previously committed secrets.
- Avoid exposing sensitive user information in application logs.

---

# Contributing

Contributions and constructive feedback are welcome.

### Contribution Workflow

1. Fork the repository.
2. Create a feature branch.
3. Implement your changes.
4. Add or update relevant tests.
5. Run the verification suite.
6. Submit a pull request explaining your changes.

### Contribution Guidelines

- Follow existing coding conventions.
- Prefer maintainable implementations.
- Avoid unnecessary dependencies.
- Include tests for new functionality.
- Preserve existing API contracts unless changes are intentional.
- Never commit secrets or private credentials.
- Document significant architectural changes.

---

# Live Product

**[Open Trimly](https://trimly.s-ibrahim-devx.workers.dev/about)**

Trimly is live and under active development, with continued work focused on reliability, security, performance, and product improvements.

---

# Repository Scope

Trimly is a public-source-code project.

The backend repository provides access to:

- Public backend application source code.
- Spring Boot API implementation.
- Links to the separately maintained [frontend implementation](https://github.com/ibrahimBytes/trimly-frontend).
- Database migrations.
- Application configuration templates.
- Infrastructure configuration.
- Automated tests.
- Architecture documentation.
- API documentation.
- Engineering decisions.

The project is intended to support transparency, technical learning, collaboration, code reviews, and continued engineering improvements.

---

# License

**License not specified in this repository at the time of this README update.** No `LICENSE` file was present in the checked `main` tree. Public visibility is not equivalent to an MIT or other open-source license; absent an explicit license, default copyright restrictions apply. Contributions and reuse should follow the repository owner's stated permissions. Add a license file only after the maintainer chooses its terms.

---

<p align="center">

**Trimly — Shorten links. Understand engagement. Build better.**

Built with Spring Boot 4.0.2, PostgreSQL, Redis, and Apache Kafka.

</p> 
