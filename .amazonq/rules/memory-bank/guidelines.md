# Development Guidelines

## Code Quality Standards

### Package Structure
- Follow hierarchical package organization: `com.eureka.session.{layer}`
- Layers: `config`, `controller`, `service`, `model`, `exception`, `interceptor`
- Keep domain models and DTOs in separate subpackages under `model/` (e.g., `model/request`, `model/response`)

### Naming Conventions
- **Classes**: PascalCase with descriptive suffixes
  - Services: `*Service` (e.g., `DynamoDbSessionService`, `OpenSearchService`)
  - Controllers: `*Controller` (e.g., `SessionController`, `TaskController`)
  - Configuration: `*Config` or `*Properties` (e.g., `DynamoDbConfig`, `AppProperties`)
  - Responses: `*Response` (e.g., `CreateSessionResponse`, `SessionListResponse`)
  - Requests: `*Request` (e.g., `CreateSessionRequest`, `UpdateTaskRequest`)
- **Methods**: camelCase with verb prefixes
  - CRUD: `create*`, `get*`, `list*`, `update*`, `delete*`, `soft*`
  - Utilities: `build*`, `map*`, `compress*`, `decompress*`, `validate*`, `sanitize*`
  - Checks: `check*`, `is*` (e.g., `checkOrgIsolation`, `isSoftDeleted`)
- **Constants**: UPPER_SNAKE_CASE (e.g., `TTL_SOFT_DELETE_SECONDS`, `ID_PATTERN`)
- **Variables**: camelCase, descriptive (e.g., `sessionId`, `compressedB64`, `isoNow`)

### Documentation Standards
- **Javadoc for public APIs**: All public service methods must have Javadoc
- **Inline comments for complex logic**: Use `//` for single-line explanations
- **Block comments for sections**: Use `// ───────────────────────────────` to separate logical sections
- **Schema documentation**: Document data models with ASCII art or structured comments (see DynamoDbSessionService header)
- **Configuration comments**: Explain environment variables and defaults in YAML files

## Architectural Patterns

### Service Layer Design
- **Single Responsibility**: Each service handles one domain (e.g., DynamoDB operations, OpenSearch indexing)
- **Constructor Injection**: Use constructor-based dependency injection (all 5 files follow this)
- **Immutable Configuration**: Inject `AppProperties` as final field
- **Async Operations**: Use `CompletableFuture.runAsync()` for non-blocking secondary operations (e.g., OpenSearch indexing)

### Data Access Patterns
- **Key Builders**: Centralize key construction in private static methods (e.g., `buildPk`, `buildSessionSk`)
- **Defensive Isolation**: Always validate org_id on returned items with `checkOrgIsolation()`
- **Soft Deletes**: Use `deleted_at` + `ttl` attributes; never hard-delete
- **Eventual Consistency**: Default to `consistentRead(false)` for all reads
- **Sparse Indexes**: Use GSI attributes only on relevant items (e.g., `gsi2_pk`, `gsi2_sk` only on PROJECT items)

### Error Handling
- **Custom Exceptions**: Use domain-specific exceptions (e.g., `ResourceNotFoundException`, `PermissionException`, `PayloadTooLargeException`)
- **Validation**: Sanitize inputs with regex patterns before database operations
- **Conditional Writes**: Use `conditionExpression` to prevent race conditions
- **Graceful Degradation**: Catch and log errors in non-critical paths (e.g., project metadata upsert)

### Security Patterns
- **Org Isolation**: Every query must filter by `PK = ORG#{orgId}`
- **Cross-Org Prevention**: GSI queries include org_id in key conditions
- **Input Sanitization**: Validate all IDs with `ID_PATTERN` regex (`^[a-zA-Z0-9_-]{1,64}$`)
- **JWT Verification**: Use shared secret with auth service for token validation

## Common Implementation Patterns

### DynamoDB Operations
```java
// Query pattern with org isolation
QueryResponse resp = dynamo.query(QueryRequest.builder()
    .tableName(props.getTableName())
    .keyConditionExpression("pk = :pk AND begins_with(sk, :prefix)")
    .filterExpression("attribute_not_exists(deleted_at)")
    .expressionAttributeValues(Map.of(
        ":pk", av(buildPk(orgId)),
        ":prefix", av(buildSessionSkPrefix(teamId, projectId))
    ))
    .consistentRead(false)
    .build());

// Always check org isolation after reads
List<Map<String, AttributeValue>> safe = 
    checkOrgIsolation(resp.items(), orgId, "operationName");
```

### Compression Pattern
```java
// Compress JSON data before storage
String json = objectMapper.writeValueAsString(data);
byte[] compressed = compress(json);
String base64 = Base64.getEncoder().encodeToString(compressed);

// Decompress on retrieval
byte[] bytes = Base64.getDecoder().decode(base64);
List<T> data = decompress(bytes);
```

### Timestamp Handling
```java
// Use ISO-8601 format with UTC timezone
private static final DateTimeFormatter ISO_FMT = 
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
        .withZone(ZoneOffset.UTC);

String now = ISO_FMT.format(Instant.now());
```

### Pagination Pattern
```java
// Serialize cursor for pagination
String cursor = serializeCursor(resp.lastEvaluatedKey());

// Deserialize cursor for next page
if (cursor != null && !cursor.isBlank()) {
    qb.exclusiveStartKey(deserializeCursor(cursor));
}
```

## Testing Standards

### Integration Test Structure
- **Testcontainers**: Use LocalStack for DynamoDB integration tests
- **Test Ordering**: Use `@Order` annotations for sequential test execution
- **Profile Isolation**: Use `@ActiveProfiles("test")` with test-specific configuration
- **Dynamic Properties**: Override endpoints with `@DynamicPropertySource`
- **Lifecycle Management**: Use `@BeforeAll` for one-time setup (e.g., table creation)

### Test Naming
- Pattern: `methodName_scenario_expectedOutcome`
- Examples:
  - `createSession_autoGeneratesSessionId`
  - `getSession_notFound_returns404`
  - `crossTeamIsolation_teamBCannotAccessTeamA`

### Assertion Style
- Use AssertJ fluent assertions: `assertThat(value).isEqualTo(expected)`
- Chain assertions for readability
- Test both success and failure paths

## Configuration Management

### Properties Binding
```java
@ConfigurationProperties(prefix = "app")
public class AppProperties {
    private String tableName = "Eureka";  // Default value
    private String awsRegion = "us-east-1";
    // Getters and setters
}
```

### Application Entry Point
```java
@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class EurekaSessionApplication {
    public static void main(String[] args) {
        SpringApplication.run(EurekaSessionApplication.class, args);
    }
}
```

### Environment-Specific Configuration
- Use `application.yml` for defaults
- Use `application-{profile}.yml` for profile-specific overrides
- Inject environment variables with `${VAR_NAME:default}`

## Frequently Used Annotations

### Spring Framework
- `@Service`: Mark service layer classes
- `@ConfigurationProperties`: Bind YAML properties to POJOs
- `@EnableConfigurationProperties`: Enable configuration class
- `@SpringBootApplication`: Main application entry point

### Testing
- `@SpringBootTest(webEnvironment = RANDOM_PORT)`: Full integration test
- `@Testcontainers`: Enable Testcontainers support
- `@Container`: Mark static container fields
- `@ActiveProfiles`: Specify test profile
- `@TestMethodOrder(OrderAnnotation.class)`: Enable test ordering
- `@Order(n)`: Specify test execution order
- `@BeforeAll`: One-time setup before all tests

### Jackson
- `@JsonValue`: Serialize enum to custom value
- Snake case naming configured globally in `application.yml`

## Code Idioms

### Null Safety
```java
// Use ternary for null-safe defaults
String id = (req.getId() != null) ? req.getId() : UUID.randomUUID().toString();

// Check map containsKey before accessing
if (item.containsKey("field")) {
    value = item.get("field").s();
}
```

### Stream Processing
```java
// Map and collect pattern
List<Response> items = safe.stream()
    .map(this::mapToResponse)
    .collect(Collectors.toList());

// Filter and reduce pattern
String lastUserPrompt = chatHistory.stream()
    .filter(m -> "user".equals(m.getRole()))
    .reduce((a, b) -> b)
    .map(ChatMessage::getContent)
    .orElse("");
```

### Record Usage
```java
// Use records for immutable data carriers
private record SessionKeys(String pk, String sk) {}
```

### Logging Pattern
```java
// Use SLF4J with named logger
private static final Logger log = LoggerFactory.getLogger("eureka.dynamodb");

// Structured logging with placeholders
log.info("Session created session_id={} org={} team={} size_kb={}", 
    sessionId, orgId, teamId, sizeKb);

// Error logging with context
log.error("ORG_ISOLATION_BREACH caller={} expected_org={} item_org={}", 
    caller, expectedOrgId, itemOrg);
```

### Exception Handling
```java
// Catch specific exceptions for conditional logic
try {
    dynamo.updateItem(...);
} catch (ConditionalCheckFailedException e) {
    log.warn("Condition failed (already deleted): {}", sessionId);
    return;
}

// Wrap checked exceptions with context
catch (IOException e) {
    throw new IllegalStateException("Compression failed: " + e.getMessage(), e);
}
```

## Performance Considerations

### Compression
- Always compress large payloads (chat history, context data) before storage
- Use GZIP with `Deflater.BEST_COMPRESSION` for maximum space savings
- Base64-encode compressed bytes for DynamoDB string attributes

### Batch Operations
- Use `CompletableFuture.runAsync()` for secondary writes (OpenSearch indexing)
- Avoid blocking on non-critical operations

### Query Optimization
- Embed timestamps in sort keys for efficient newest-first queries
- Use `begins_with` for hierarchical key patterns
- Apply `filterExpression` to exclude soft-deleted items
- Use `limit` parameter to control result set size

### Projection Expressions
- Use `projectionExpression` for metadata-only queries to reduce data transfer
- Example: Fetch only version and hash for change detection
