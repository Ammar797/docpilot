# DocPilot — Claude Code Context

## What this project is
AI-powered API documentation generator for Spring Boot apps. Microservices architecture.
Full spec in DOCPILOT.md.

## Tech stack
- Java 21, Spring Boot 3.4.1, Spring Cloud 2024.0.0
- Maven multi-module monorepo (parent POM at root)
- PostgreSQL 16, Apache Kafka 7.7.1 + Zookeeper, Redis 7
- Docker Compose for infrastructure

## Modules (build order)
1. **common** (jar) — shared DTOs, events, exceptions. Not a Spring Boot app.
2. **eureka-server** (port 8761) — service registry
3. **api-gateway** (port 8080) — Spring Cloud Gateway (reactive), JWT, rate limiting
4. **scanner-service** (port 8081) — core engine, JavaParser 3.26.3, JGit 7.1.0
5. **doc-generator-service** (port 8082) — Kafka consumer, AI providers, HTML output

## Build progress
- [x] Phase 1: Parent POM, all module POMs, docker-compose.yml, application entry points
- [ ] Phase 2: Scanner service core (GitCloneService, FileDiscovery, AST parsing, endpoint extraction)
- [ ] Phase 3: Response path discovery + gap detection
- [ ] Phase 4: Doc generator service (AI providers, renderers)
- [ ] Phase 5: API Gateway auth + polish

## Commands
```bash
mvn clean compile                    # build all modules
docker-compose up -d                 # start PostgreSQL, Kafka, Redis
```

## Key decisions
- Lombok for entities/services, could use records for simple DTOs later
- common module has spring-boot-starter-web dependency (needed for @RestControllerAdvice, ResponseEntity)
- API Gateway is reactive (WebFlux) — does NOT depend on common module
- Maven 3.9.9 installed at ~/apache-maven-3.9.9, MAVEN_HOME and PATH set
- User has Java 23 installed, project compiles to Java 21 release target
