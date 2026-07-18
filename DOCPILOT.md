# DocPilot — Project Specification

> AI-powered API documentation generator for Spring Boot applications. Scans a codebase via GitHub URL or local upload, produces clean consumer-friendly API docs with gap detection. 5 of 6 processing stages are pure Java (deterministic, no hallucination). AI only runs on pre-processed structured data.

---

## Architecture decisions

- **Framework**: Spring Boot 3.x (not Quarkus — industry standard, matches job market)
- **Structure**: Monorepo with Maven multi-module (one Git repo, one IntelliJ window, one docker-compose)
- **Database**: PostgreSQL (relational data) + Elasticsearch (Phase 2 search only, not MVP)
- **Caching**: Redis (doc cache, rate limiting)
- **Messaging**: Apache Kafka (async scan processing)
- **Service discovery**: Spring Cloud Eureka
- **AI**: Provider abstraction — Ollama (free/local), Claude API, OpenAI API, switchable via config
- **Containerization**: Docker + Docker Compose
- **CI/CD**: Jenkins pipeline
- **Code parsing**: JavaParser library (AST-based, reads .java files without running them)

---

## Microservices (MVP: 4 services)

### 1. Eureka Server
Spring Cloud Netflix Eureka. Service registry. Boilerplate.

### 2. API Gateway
Spring Cloud Gateway + Spring Security + Redis.
- JWT authentication and token validation
- Request routing to scanner-service and doc-generator-service
- Rate limiting (Redis-backed)
- Correlation ID generation
- CORS configuration

### 3. Scanner Service (core engine)
Accepts a project (GitHub URL or uploaded zip), parses source code, extracts endpoint info, runs static analysis, publishes results to Kafka.

**Input**: GitHub repo URL or uploaded zip
**Output**: `ScanResult` published to Kafka topic `scan.completed`

### 4. Doc Generator Service
Consumes scan results from Kafka, feeds structured data to AI provider, generates final HTML documentation, stores in DB.

**Input**: `ScanResult` from Kafka topic `scan.completed`
**Output**: Generated HTML doc stored in PostgreSQL + cached in Redis

---

## Processing pipeline (Scanner Service internals)

All 6 stages are in the scanner-service. Stages 1-5 are pure Java. Stage 6 is in the doc-generator-service.

### Stage 1: File discovery
Walk project tree → filter `.java` files → categorize:
- **Controller**: has `@RestController` or `@Controller`
- **Service**: has `@Service`
- **Repository**: has `@Repository` or extends `JpaRepository`
- **DTO/Model**: POJOs in dto/model/request/response packages
- **Config**: has `@Configuration`
- **ControllerAdvice**: has `@ControllerAdvice` or `@RestControllerAdvice`
- **SecurityConfig**: has `SecurityFilterChain` bean or extends `WebSecurityConfigurerAdapter`
- **Filter**: implements `Filter` or extends `OncePerRequestFilter`

Also read `pom.xml`/`build.gradle` for project name, version, dependencies, and framework detection.

### Stage 2: AST parsing (JavaParser)
Parse each `.java` file into AST. Extract:
- Class name, package, all annotations
- Methods: name, return type, parameters (name + type + annotations), method-level annotations
- Fields: name, type, annotations (for DTOs — validation constraints like @NotNull, @Size, @Email, @Min, @Max)
- Method body as AST nodes (for Stage 4 pattern matching)

### Stage 3: Endpoint extraction
For each controller class:
1. Read class-level `@RequestMapping` for base path
2. Read method-level `@GetMapping`/`@PostMapping`/`@PutMapping`/`@DeleteMapping`/`@PatchMapping`
3. Combine to get full endpoint path
4. Extract: HTTP method, full path, `@RequestBody` type, `@PathVariable` params, `@RequestParam` params (with defaults/required), `@RequestHeader` params, return type (unwrap `ResponseEntity<T>`), security annotations (`@PreAuthorize`, `@Secured`), `@Async` flag
5. For each DTO: resolve fields with types, validation annotations, `@JsonProperty` overrides, nested types

### Stage 4: Response path discovery + gap detection

This is NOT a code linter. DocPilot's job is to find **every possible response this API can produce** — including ones the developer didn't explicitly write — and flag scenarios where the API returns something undocumented or unexpected.

Think of it as: "trace every way a request can exit the system."

#### 4A: Explicit response discovery (from controller code)

Scan controller method body for every `return` statement and `ResponseEntity.status(...)` call. Each one is a documented response path. These are the responses the developer intentionally wrote.

Example: method has `return ResponseEntity.ok(data)` and `return ResponseEntity.badRequest().body(error)` → that's 200 and 400 explicitly handled.

#### 4B: Exception propagation tracing

Follow the call chain (controller → service → repository → external calls) and trace every exception that can be thrown:

- **Checked exceptions** declared in method signatures (`throws ResourceNotFoundException`)
- **Runtime exceptions** thrown explicitly (`throw new IllegalArgumentException(...)`)
- **Framework exceptions** from Spring/JPA: `DataIntegrityViolationException` (unique constraint), `EntityNotFoundException`, `MethodArgumentNotValidException` (@Valid failure), `HttpMessageNotReadableException` (malformed JSON), `MissingServletRequestParameterException`
- **Infrastructure exceptions**: `DataAccessException` (DB down), `HttpClientErrorException` (external service failed), `TimeoutException`, `ConnectException`

For each exception found, check: is there a `@ExceptionHandler` in the controller or any `@ControllerAdvice` that catches it? If yes → document that response (status code + body shape). If no → this is a **gap**: the exception bubbles up as a raw 500 with a stack trace, and consumers have no idea why.

#### 4C: Framework-generated responses (invisible but real)

These responses happen automatically — the developer never wrote them, but API consumers absolutely receive them:

| Source | What happens | Response consumers see |
|---|---|---|
| `@Valid` on `@RequestBody` | Spring auto-validates, throws `MethodArgumentNotValidException` | 400 with field-level error messages |
| `@RequestParam(required=true)` missing | Spring throws `MissingServletRequestParameterException` | 400 with "Required parameter X is not present" |
| Malformed JSON in request body | Jackson throws `HttpMessageNotReadableException` | 400 with parse error details |
| `@PathVariable` type mismatch (e.g., string instead of Long) | Spring throws `MethodArgumentTypeMismatchException` | 400 with type conversion error |
| Spring Security — no token | Security filter rejects | 401 with auth error |
| Spring Security — wrong role | Security filter rejects | 403 with access denied |
| Rate limit filter triggered | Custom/bucket4j filter rejects | 429 with retry-after |
| Request body exceeds size limit | Servlet container rejects | 413 payload too large |
| Endpoint path doesn't match any controller | Spring DispatcherServlet | 404 not found |
| Wrong HTTP method on valid path | Spring DispatcherServlet | 405 method not allowed |
| No `Accept` header match | Spring content negotiation | 406 not acceptable |

DocPilot detects which of these apply by scanning: security config (auth method, secured paths), filters registered, validation annotations present, parameter types.

#### 4D: Gap classification

After discovering all response paths, gaps fall into two categories:

**Undocumented responses** (high value) — the API CAN return this, but it's not handled/documented:
- Exception X is thrown in the call chain but no handler catches it → consumer gets raw 500
- Service method calls external API that can timeout → no timeout handling → raw 500
- DB unique constraint exists on entity field → `DataIntegrityViolationException` → raw 500 instead of a proper 409 Conflict
- `@Transactional` method can throw `TransactionSystemException` → not caught → raw 500
- Method has `if (x == null) throw new SomeException()` but SomeException has no handler

**Documentation insights** (nice to have) — useful context for the generated docs:
- Endpoint is async (`@Async`) → document that response is not immediate
- Endpoint uses pagination → document default page size and max
- Endpoint has `@Cacheable` → document that response may be cached
- Response DTO has fields that are conditionally null (e.g., only populated for certain request types)
- Endpoint calls external service → document potential latency/failure scenarios

#### Method body pattern matching (Tier 2)

JavaParser reads method body AST nodes to detect behavioral patterns. These feed the AI prompt for better descriptions:

- `repository.existsBy*(...)` → duplicate/existence check before operation
- `repository.save(...)` → write/persist operation
- `repository.findBy*(...)` → read/lookup operation  
- `repository.delete*(...)` → delete operation
- `throw new *Exception(...)` → explicit error path with specific exception type
- `try { ... } catch (XException e) { ... }` → exception handled here (trace what happens in catch)
- `if (x == null)` or `if (!x.isPresent())` → null/empty check, potential 404 path
- `if (repository.existsBy*(...))` followed by throw → duplicate rejection, potential 409 path
- External calls: `restTemplate.*`, `webClient.*`, `feignClient.*` → external dependency, can fail
- `kafkaTemplate.send(...)` → async side effect, not part of response
- `passwordEncoder.encode(...)` → sensitive field handling
- Conditional returns: multiple `return ResponseEntity.*` in if/else branches → multiple response paths

This pattern data is internal only — it feeds into the AI context and helps discover response paths, but does NOT appear in the output documentation.

### Stage 5: Context enrichment
Follow call chain: Controller → Service → Repository. Map DTO transformations. Detect pagination, transactions, caching, side effects. This is internal analysis data only — NOT shown in output.

### Stage 6: Global response collection
Scan beyond controllers:
- **@ControllerAdvice**: extract every `@ExceptionHandler` → exception type, status code, response body
- **Security config**: auth method (JWT/Basic/OAuth2), secured vs public paths
- **Filters**: rate limiting, CORS, request size limits

These responses are added to EVERY endpoint's response section, tagged with source (e.g., "from global handler", "from security filter").

---

## Framework adapter pattern

JavaParser reads raw Java syntax — it doesn't "understand" Spring Boot. DocPilot's code interprets annotations.

```java
public interface FrameworkAdapter {
    boolean supports(ProjectMetadata metadata);  // checks pom.xml dependencies
    String resolveHttpMethod(AnnotationExpr annotation);
    String resolvePath(AnnotationExpr annotation);
    boolean isRequestBody(Parameter param);
    boolean isPathVariable(Parameter param);
    boolean isQueryParam(Parameter param);
    boolean isAuthAnnotation(AnnotationExpr annotation);
    boolean isValidationAnnotation(AnnotationExpr annotation);
}
```

**MVP**: `SpringBootAdapter` only. Detects Spring Boot by checking `spring-boot-starter-web` in pom.xml.

**Future**: `QuarkusAdapter` (JAX-RS annotations: `@GET`, `@POST`, `@Path`, `@RolesAllowed`), `JaxRsAdapter`.

---

## AI provider abstraction

### Interface

```java
public interface AiProvider {
    EndpointDocumentation generateDocumentation(EndpointContext context);
    String getProviderName();
    boolean isAvailable();
}
```

### What gets sent to AI (structured JSON, not raw code)

```json
{
  "endpoint": {
    "method": "POST",
    "path": "/api/v1/users",
    "auth": "@PreAuthorize('ROLE_ADMIN')"
  },
  "request": {
    "bodyType": "CreateUserDto",
    "fields": [
      { "name": "email", "type": "String", "required": true, "constraints": ["@Email", "@NotBlank"] },
      { "name": "age", "type": "Integer", "required": false, "constraints": [] }
    ]
  },
  "responses": [
    { "status": 200, "type": "UserResponse", "source": "controller" },
    { "status": 400, "source": "validation" },
    { "status": 401, "source": "security_filter" }
  ],
  "gaps": [
    { "id": "CRIT-002", "severity": "CRITICAL", "field": "age", "detail": "No @Min/@Max constraint" }
  ],
  "callChainSummary": "UserController → UserService.createUser() → UserRepository.save()"
}
```

### What AI returns
- Human-readable endpoint description (1-2 sentences)
- Human-readable field descriptions
- "When does this happen" explanation per response code
- Realistic example request/response JSON
- Elaborated gap explanations with fix suggestions

### Config switching

```yaml
docpilot:
  ai:
    provider: ollama  # or "claude" or "openai"
    ollama:
      base-url: http://localhost:11434
      model: llama3.1
    claude:
      api-key: ${CLAUDE_API_KEY}
      model: claude-sonnet-4-20250514
    openai:
      api-key: ${OPENAI_API_KEY}
      model: gpt-4o
```

---

## Output format — Two documentation types

DocPilot generates two distinct documentation types from the same scan, for different audiences.

### How users access DocPilot

- **GitHub link** — paste a repo URL, DocPilot clones and scans it
- **Upload folder** — upload a zip of local project (with size limit)
- **Website** — view generated docs in browser, download as HTML
- **Future: Maven dependency** — integrate into build pipeline, auto-generate on compile

---

### Type 1: QA / Tester / Consumer docs

**Audience**: Manual testers, UAT testers, frontend devs, product managers, anyone consuming the API.
**Purpose**: "What do I send, what do I get back, show me every scenario."

This is like Swagger but actually useful — with real examples, ALL handled status codes, and interactive test case scenarios.

#### Structure per endpoint:

```
1. ENDPOINT HEADER
   Method badge + full path + tags [Authenticated] [Paginated] [Async]
   AI-generated plain-English description

2. REQUEST
   Fields table: name | type | required/optional | constraints | description
   Example request JSON (realistic, not placeholder)

3. RESPONSES (all handled status codes)
   Every status code the API can return, with:
   - When does this happen (plain English)
   - Example response body
   - Source: [controller] [global handler] [security filter] [validation]

4. TEST SCENARIOS (interactive)
   Selectable test cases grouped by category:
   - Happy path: "valid request with all fields"
   - Validation failures: "missing required field", "invalid email format", "listName too long"
   - Auth failures: "no token", "expired token", "wrong role"
   - Edge cases: "duplicate entry", "non-existent ID", "empty list"
   Each scenario shows: exact request to send → expected response
```

#### Sample Type 1 output:

```
POST /customer-list/v1/account-list/account-list-save
[Authenticated] [Async for bulk]

Save one or more accounts to a new or existing account list.
Supports handpicked and uploaded list types.

REQUEST BODY
  data[].listName     String     required    Max 300 chars, unique per user
  data[].guids        String[]   required    Account IDs to save, cannot be empty
  data[].type         Enum       required    HANDPICKED | UPLOADED
  data[].id           Long       optional    Existing list ID (omit to create new)

EXAMPLE REQUEST
  {
    "data": [{ "listName": "Q3 Prospects", "type": "HANDPICKED", "guids": ["acc-001", "acc-002"] }],
    "requestMetadata": { "intentApplied": true }
  }

RESPONSES
  200 OK
    All accounts saved successfully.
    { "status": { "statusCode": 200, "statusValue": "Success" }, "data": { "listId": 456, "accountsSaved": 2 } }

  206 Partial Content
    Some accounts failed — not found, read-only, or duplicate.
    { "status": { "statusCode": 206, "statusValue": "Some accounts not found. IDs: [123]" } }

  400 Bad Request [from validation]
    Missing listName, empty guids, invalid type, name > 300 chars, or duplicate name.
    { "status": { "statusCode": 400, "errorMessage": "List name is required" } }

  401 Unauthorized [from security filter]
    Token missing, expired, or malformed.

  403 Forbidden [from security filter]
    User lacks required role.

  500 Internal Server Error [from global handler]
    Database failure or unhandled system error.

TEST SCENARIOS
  [Happy path]
    ✓ Create new list with 3 accounts → 200
    ✓ Add accounts to existing list (id: 456) → 200
    ✓ Create tracked list with intent credits → 200

  [Validation failures]
    ✗ Missing listName → 400 "List name is required"
    ✗ Empty guids array → 400 "Account list cannot be empty"
    ✗ type = "INVALID" → 400 "Invalid list type"
    ✗ listName = 301 characters → 400 "List name exceeds maximum length"
    ✗ Duplicate list name for user → 400 "List name already exists"

  [Auth failures]
    ✗ No Authorization header → 401
    ✗ Expired JWT → 401
    ✗ User without LIST_WRITE role → 403

  [Edge cases]
    ✗ id = 99999 (non-existent list) → 404 or added to error list
    ✗ Some valid + some invalid guids → 206 partial content
    ✗ All guids already in list → 206 with duplicate message
```

---

### Type 2: Developer docs

**Audience**: Backend developers on the team.
**Purpose**: "What's my API missing? What scenarios did I not handle? What could break in production?"

Includes everything from Type 1 PLUS functionality gap analysis and (premium) full call chain.

#### Structure per endpoint:

```
Everything from Type 1, plus:

5. MISSING SCENARIOS (functionality gaps)
   Things the API SHOULD handle but DOESN'T:
   - Undocumented exceptions that bubble up as raw 500
   - Edge cases with no handling (concurrent requests, null fields, boundary values)
   - Missing status codes that the business logic implies but never returns
   Severity levels:
     🔴 Critical — will cause 500 in production
     🟡 Warning — could cause unexpected behavior
     🔵 Info — improvement opportunity

6. FUNCTIONALITY INSIGHTS
   L1 (basic):
   - "This endpoint doesn't validate email format before saving"
   - "No duplicate check before insert — DB constraint will throw raw error"
   - "Null check missing on optional field X — NPE risk in service layer"
   L2 (advanced):
   - "Two concurrent requests with same listName can both pass uniqueness check"
   - "If intent credit deduction succeeds but list save fails, credits are lost (no rollback)"
   - "Async path has no retry mechanism — failed saves are silently dropped"

   These are FUNCTIONALITY issues — "your API doesn't handle this scenario"
   NOT code quality — "rename this variable" or "use Optional"

7. CALL CHAIN [Premium]
   Full trace of what this endpoint touches:
   Controller → Service methods → Repository calls → DB tables → DTOs used
   → External service calls → Kafka events published → Redis cache operations
   Shown as expandable tree with each layer's input/output.
```

#### Sample Type 2 output (developer view):

```
POST /customer-list/v1/account-list/account-list-save
[Authenticated] [Async for bulk]

... (same Type 1 content: request, responses, test scenarios) ...

MISSING SCENARIOS
  🔴 DataIntegrityViolationException — if DB unique constraint on (user_id, list_name) is
     violated, exception propagates as raw 500 with stack trace. No @ExceptionHandler catches it.
     Should return: 409 Conflict with "List name already exists" message.

  🔴 InsufficientCreditsException — creditService.deductCredits() can throw this, but no
     handler exists in the chain. Consumer gets 500. Should return: 402 or 412 with
     "Required: 100 credits, Available: 50" message.

  🔴 HttpClientErrorException — technographics processing calls external service. If that
     service is down or returns error, exception is unhandled. Consumer gets 500.
     Should return: 503 "Dependent service unavailable, try again later."

  🟡 Concurrent list creation — two simultaneous requests with same listName can both pass
     the name-uniqueness check in Java, then one fails at DB level with raw constraint error.
     Consider: SELECT FOR UPDATE or catch DataIntegrityViolationException and return 409.

  🟡 Partial credit rollback — if intent credits are deducted successfully but the list save
     fails afterward, credits are consumed but no list is created. No compensation logic exists.

  🔵 No request size limit — guids array has no maximum. Client could send 1M GUIDs.
     The async processor would be overwhelmed.

  🔵 Tracked list signal subscription has no error handling — if signal service is unavailable,
     list is created but subscriptions silently fail. User thinks tracking is active.

FUNCTIONALITY INSIGHTS
  L1 (basic):
  - listName is trimmed but not checked for whitespace-only strings ("   " passes @NotBlank?)
  - type field accepts any case? Or only uppercase HANDPICKED? Document or handle case-insensitivity
  - No logging of which specific guids failed in the 206 partial response

  L2 (advanced):
  - Async bulk processing: if app crashes mid-batch, some lists saved, some not — no idempotency key
  - isDefaultTracked flag is set in Java but also depends on org-level procedure — possible state mismatch
  - Intent credit check happens BEFORE list validation — credits could be deducted for an invalid request

CALL CHAIN [Premium]
  AccountListController.saveAccountList()
  ├── RequestValidator.validate(request)
  ├── IntentService.processIntents(metadata)          → intent_credits table
  │   └── CreditService.deductCredits(userId, count)  → credits table (UPDATE)
  ├── AccountListService.saveAccounts(data)
  │   ├── AccountListRepository.findByNameAndUserId()  → account_lists table (SELECT)
  │   ├── AccountListRepository.save()                 → account_lists table (INSERT)
  │   ├── AccountListHelper.processNormalList()
  │   │   └── AccountListRecordRepository.saveAll()    → account_list_records table (BATCH INSERT)
  │   └── AccountListHelper.processTrackedList()
  │       ├── TrackingCreditService.validateAndDeduct() → tracking_credits table
  │       └── SignalService.subscribe(guids)            → [external: Signal API]
  └── KafkaTemplate.send("list.saved", event)          → Kafka topic
  
  DTOs: AddAccountListRequest → AccountList (entity) → AccountListResponse
  Tables touched: account_lists, account_list_records, credits, tracking_credits
  External calls: Signal API (for tracked lists), Intent Service (for credit deduction)
  Async: bulk list save > 1 list → @Async processing
```

---

### Output file formats

**Primary (MVP): Static HTML file** — open in any browser. User selects "QA view" or "Developer view" toggle. Same file, different visibility.

**Future formats**: Postman Collection (.json), OpenAPI 3.0 (.yaml), Markdown (.md), PDF (.pdf)

### What is NOT in the output
- No code style/quality feedback ("rename this variable", "use Optional", "bad naming convention")
- No suggested new endpoints or features (that's product management)
- No documentation for non-API services like Kafka consumers or scheduled jobs (future Phase)
- No code snippets from the source (consumers don't need to see Java code)

---

## Database schema

### users
```sql
CREATE TABLE users (
    id              BIGSERIAL PRIMARY KEY,
    email           VARCHAR(255) UNIQUE NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    name            VARCHAR(100),
    created_at      TIMESTAMP DEFAULT NOW(),
    updated_at      TIMESTAMP DEFAULT NOW()
);
```

### projects
```sql
CREATE TABLE projects (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT REFERENCES users(id),
    name            VARCHAR(255) NOT NULL,
    source_type     VARCHAR(20) NOT NULL,  -- 'GITHUB' or 'UPLOAD'
    source_url      VARCHAR(500),
    branch          VARCHAR(100) DEFAULT 'main',
    last_scanned_at TIMESTAMP,
    created_at      TIMESTAMP DEFAULT NOW(),
    updated_at      TIMESTAMP DEFAULT NOW()
);
```

### scans
```sql
CREATE TABLE scans (
    id              BIGSERIAL PRIMARY KEY,
    project_id      BIGINT REFERENCES projects(id),
    status          VARCHAR(20) NOT NULL,  -- PENDING, SCANNING, GENERATING, COMPLETED, FAILED
    total_files     INTEGER,
    total_endpoints INTEGER,
    total_gaps      INTEGER,
    error_message   TEXT,
    started_at      TIMESTAMP,
    completed_at    TIMESTAMP,
    created_at      TIMESTAMP DEFAULT NOW()
);
```

### endpoints
```sql
CREATE TABLE endpoints (
    id              BIGSERIAL PRIMARY KEY,
    scan_id         BIGINT REFERENCES scans(id),
    http_method     VARCHAR(10) NOT NULL,
    path            VARCHAR(500) NOT NULL,
    controller_class VARCHAR(255),
    method_name     VARCHAR(255),
    description     TEXT,           -- AI-generated
    auth_required   BOOLEAN DEFAULT false,
    auth_roles      VARCHAR(500),
    is_async        BOOLEAN DEFAULT false,
    is_paginated    BOOLEAN DEFAULT false,
    request_body    JSONB,          -- structured field data
    path_params     JSONB,
    query_params    JSONB,
    headers         JSONB,
    example_request JSONB,          -- AI-generated
    created_at      TIMESTAMP DEFAULT NOW()
);
```

### endpoint_responses
```sql
CREATE TABLE endpoint_responses (
    id              BIGSERIAL PRIMARY KEY,
    endpoint_id     BIGINT REFERENCES endpoints(id),
    status_code     INTEGER NOT NULL,
    description     TEXT,           -- AI-generated
    response_body   JSONB,
    source          VARCHAR(50),    -- controller, global_handler, security_filter, validation
    created_at      TIMESTAMP DEFAULT NOW()
);
```

### gaps
```sql
CREATE TABLE gaps (
    id              BIGSERIAL PRIMARY KEY,
    endpoint_id     BIGINT REFERENCES endpoints(id),
    scan_id         BIGINT REFERENCES scans(id),
    gap_type        VARCHAR(30) NOT NULL,  -- UNDOCUMENTED_RESPONSE, UNHANDLED_EXCEPTION, INSIGHT
    severity        VARCHAR(10) NOT NULL,  -- CRITICAL, WARNING, INFO
    title           VARCHAR(255),
    detail          TEXT,           -- AI-elaborated
    suggestion      TEXT,           -- AI-generated fix
    exception_type  VARCHAR(255),   -- e.g., DataIntegrityViolationException
    expected_status INTEGER,        -- what status code SHOULD be returned
    actual_behavior VARCHAR(100),   -- e.g., "raw 500 with stack trace"
    source          VARCHAR(50),    -- where gap was discovered: call_chain, framework, filter
    created_at      TIMESTAMP DEFAULT NOW()
);
```

### generated_docs
```sql
CREATE TABLE generated_docs (
    id              BIGSERIAL PRIMARY KEY,
    scan_id         BIGINT REFERENCES scans(id),
    project_id      BIGINT REFERENCES projects(id),
    doc_type        VARCHAR(20) NOT NULL,  -- 'QA' (Type 1) or 'DEVELOPER' (Type 2)
    html_content    TEXT NOT NULL,
    doc_version     INTEGER DEFAULT 1,
    ai_provider     VARCHAR(20),
    generation_time_ms BIGINT,
    created_at      TIMESTAMP DEFAULT NOW()
);
```

---

## Kafka events

### Topic: `scan.completed`
**Producer**: Scanner Service → **Consumer**: Doc Generator Service

```json
{
  "scanId": 123,
  "projectId": 456,
  "userId": 789,
  "projectName": "my-spring-app",
  "timestamp": "2026-06-01T14:30:00Z",
  "scanResult": {
    "totalFiles": 85,
    "totalEndpoints": 23,
    "totalGapsDetected": 12,
    "endpoints": [ ... ],
    "globalResponses": [ ... ]
  }
}
```

### Topic: `doc.generated`
**Producer**: Doc Generator Service → **Consumer**: (future notification service / status polling)

```json
{
  "scanId": 123,
  "projectId": 456,
  "userId": 789,
  "docId": 101,
  "status": "COMPLETED",
  "totalEndpointsDocumented": 23,
  "totalGapsReported": 12,
  "generationTimeMs": 45000,
  "aiProvider": "ollama"
}
```

---

## DocPilot's own API endpoints

### Scan management
| Method | Path | Description |
|---|---|---|
| POST | `/api/v1/projects` | Register a new project (GitHub URL or upload) |
| POST | `/api/v1/projects/{id}/scan` | Trigger a new scan |
| GET | `/api/v1/scans/{id}/status` | Check scan progress |
| GET | `/api/v1/scans/{id}/docs?type=qa` | Retrieve QA/tester docs (Type 1) |
| GET | `/api/v1/scans/{id}/docs?type=dev` | Retrieve developer docs (Type 2) |
| GET | `/api/v1/scans/{id}/docs/download?type=qa` | Download Type 1 as HTML |
| GET | `/api/v1/scans/{id}/docs/download?type=dev` | Download Type 2 as HTML |

### Project management
| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/projects` | List user's projects |
| GET | `/api/v1/projects/{id}` | Project details + scan history |
| DELETE | `/api/v1/projects/{id}` | Delete project and all scans |

### Auth
| Method | Path | Description |
|---|---|---|
| POST | `/api/v1/auth/register` | Register |
| POST | `/api/v1/auth/login` | Login → JWT |
| GET | `/api/v1/users/me` | Current user profile |

---

## Project structure (monorepo)

```
docpilot/
├── docker-compose.yml
├── pom.xml (parent)
├── eureka-server/
│   ├── pom.xml
│   └── src/main/java/com/docpilot/eureka/
│       └── EurekaServerApplication.java
├── api-gateway/
│   ├── pom.xml
│   └── src/main/java/com/docpilot/gateway/
│       ├── GatewayApplication.java
│       ├── config/
│       │   ├── SecurityConfig.java
│       │   ├── RouteConfig.java
│       │   └── CorsConfig.java
│       └── filter/
│           ├── JwtAuthFilter.java
│           └── RateLimitFilter.java
├── scanner-service/
│   ├── pom.xml
│   └── src/main/java/com/docpilot/scanner/
│       ├── ScannerApplication.java
│       ├── controller/
│       │   └── ScanController.java
│       ├── service/
│       │   ├── GitCloneService.java
│       │   ├── FileDiscoveryService.java
│       │   ├── AstParsingService.java
│       │   ├── EndpointExtractionService.java
│       │   ├── ResponsePathDiscoveryService.java
│       │   ├── ContextEnrichmentService.java
│       │   └── GlobalResponseCollectorService.java
│       ├── adapter/
│       │   ├── FrameworkAdapter.java (interface)
│       │   └── SpringBootAdapter.java
│       ├── model/
│       │   ├── ParsedClass.java
│       │   ├── EndpointInfo.java
│       │   ├── FieldInfo.java
│       │   ├── GapWarning.java
│       │   ├── GlobalResponse.java
│       │   └── ScanResult.java
│       ├── analyzer/
│       │   ├── ResponsePathAnalyzer.java (interface)
│       │   ├── ExplicitResponseAnalyzer.java
│       │   ├── ExceptionPropagationAnalyzer.java
│       │   ├── FrameworkResponseAnalyzer.java
│       │   ├── MethodBodyPatternAnalyzer.java
│       │   └── GapClassifier.java
│       └── kafka/
│           └── ScanResultPublisher.java
├── doc-generator-service/
│   ├── pom.xml
│   └── src/main/java/com/docpilot/generator/
│       ├── DocGeneratorApplication.java
│       ├── kafka/
│       │   └── ScanResultConsumer.java
│       ├── service/
│       │   ├── DocGenerationService.java
│       │   ├── AiPromptBuilder.java
│       │   ├── TestScenarioGenerator.java
│       │   ├── FunctionalityGapAnalyzer.java
│       │   └── CallChainBuilder.java
│       ├── renderer/
│       │   ├── HtmlRenderer.java
│       │   ├── QaDocRenderer.java           (Type 1 output)
│       │   └── DevDocRenderer.java          (Type 2 output)
│       ├── ai/
│       │   ├── AiProvider.java (interface)
│       │   ├── OllamaProvider.java
│       │   ├── ClaudeProvider.java
│       │   └── OpenAiProvider.java
│       └── model/
│           ├── EndpointDocumentation.java
│           ├── TestScenario.java
│           ├── FunctionalityGap.java
│           └── CallChainNode.java
└── common/
    ├── pom.xml
    └── src/main/java/com/docpilot/common/
        ├── dto/
        │   ├── ProjectRequest.java
        │   ├── ScanStatusResponse.java
        │   └── ApiResponse.java
        ├── events/
        │   ├── ScanCompletedEvent.java
        │   └── DocGeneratedEvent.java
        └── exception/
            ├── ProjectNotFoundException.java
            ├── ScanFailedException.java
            └── GlobalExceptionHandler.java
```

---

## Build order

### Phase 1: Foundation (week 1)
1. Create parent POM with all module declarations
2. Create `common` module with shared DTOs and events
3. Set up `eureka-server` (boilerplate)
4. Set up `docker-compose.yml` (PostgreSQL, Kafka + Zookeeper, Redis)
5. Verify everything starts with `docker-compose up`

### Phase 2: Scanner Service core (weeks 2-3)
6. Scanner service skeleton with Spring Boot + JPA + Kafka producer
7. `GitCloneService` — clone a GitHub repo using JGit
8. `FileDiscoveryService` — walk tree, categorize files
9. `AstParsingService` — JavaParser integration, parse files to AST
10. `EndpointExtractionService` — extract EndpointInfo from controllers
11. `SpringBootAdapter` — annotation interpretation
12. Write unit tests for stages 1-3 with a sample Spring Boot project

### Phase 3: Response path discovery (week 3-4)
13. `ExplicitResponseAnalyzer` — find all return statements and ResponseEntity calls in controllers
14. `ExceptionPropagationAnalyzer` — trace exceptions through call chain (controller → service → repo)
15. `FrameworkResponseAnalyzer` — detect Spring-generated responses (@Valid failures, security, type mismatches)
16. `MethodBodyPatternAnalyzer` — pattern match on method bodies for behavioral detection
17. `GapClassifier` — classify found response paths as documented vs undocumented
18. `GlobalResponseCollectorService` — scan @ControllerAdvice, security config, filters
19. `ContextEnrichmentService` — follow call chains, link DTOs
20. `ScanResultPublisher` — publish complete scan result to Kafka
21. Integration test: scan a real Spring Boot project end-to-end

### Phase 4: Doc Generator Service (weeks 4-5)
20. Doc generator skeleton with Kafka consumer
21. `AiProvider` interface + `OllamaProvider` implementation
22. `AiPromptBuilder` — build structured JSON context for AI
23. `TestScenarioGenerator` — generate test cases from endpoint + response data
24. `QaDocRenderer` — Type 1 output: endpoint + request + responses + test scenarios
25. Integration test: scan → Kafka → generate Type 1 HTML
26. `FunctionalityGapAnalyzer` — identify missing scenarios, undocumented exceptions
27. `CallChainBuilder` — trace controller → service → repo → DB (premium feature)
28. `DevDocRenderer` — Type 2 output: Type 1 + gaps + insights + call chain
29. `ClaudeProvider` + `OpenAiProvider` implementations
30. Store generated docs in PostgreSQL + cache in Redis
31. Integration test: scan → Kafka → generate both doc types → HTML output

### Phase 5: API Gateway + Polish (week 5-6)
28. API Gateway with routing to scanner + doc-generator
29. JWT auth (register/login endpoints)
30. Rate limiting filter
31. DocPilot's own API endpoints (project CRUD, scan trigger, doc download)
32. Dockerize all services
33. Jenkins pipeline (build → test → docker build)
34. End-to-end test: API call → scan → generate → download HTML

---

## Future phases (post-MVP)

- **Search service**: Elasticsearch-powered full-text search across generated docs
- **Event-driven service docs**: Document Kafka consumers, scheduled jobs, background workers (different output format: trigger → input → processing → output → failure handling)
- **Endpoint deep dive / flow trace**: Interactive visual call-chain trace for developers (separate from API docs — different audience)
- **Additional output formats**: Postman Collection, OpenAPI 3.0 YAML, Markdown, PDF
- **Quarkus/JAX-RS support**: Implement `QuarkusAdapter`
- **CI/CD integration**: GitHub Action that runs DocPilot on every PR, auto-comments with changes
- **Drift detection**: Compare current vs previous scan, highlight new/removed/changed endpoints
