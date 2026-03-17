# Project Structure

## Directory Organization

```
eureka-session-svc/
├── src/
│   ├── main/
│   │   ├── java/com/eureka/session/
│   │   │   ├── config/          # Configuration classes
│   │   │   ├── controller/      # REST API controllers
│   │   │   ├── exception/       # Custom exceptions
│   │   │   ├── interceptor/     # Request interceptors
│   │   │   ├── model/           # Domain models and DTOs
│   │   │   ├── service/         # Business logic services
│   │   │   └── EurekaSessionApplication.java
│   │   └── resources/
│   │       ├── application.yml
│   │       └── application-local.yml
│   └── test/
│       ├── java/com/eureka/session/
│       │   └── EurekaSessionIntegrationTest.java
│       └── resources/
│           └── application-test.yml
├── gradle/                      # Gradle wrapper files
├── build.gradle                 # Build configuration
├── settings.gradle              # Project settings
└── start-local.sh              # Local development script
```

## Core Components

### Configuration Layer (`config/`)
- **DynamoDbConfig**: AWS DynamoDB client configuration with endpoint customization
- **DynamoDbTableSetup**: Automatic table creation and schema setup on startup
- **AppProperties**: Centralized application properties binding
- **OpenSearchConfig**: OpenSearch client configuration for search functionality

### Controller Layer (`controller/`)
- **SessionController**: Session CRUD operations and listing
- **TaskController**: Task management within sessions
- **ProjectController**: Project creation and management
- **RepoContextController**: Repository context operations
- **KnowledgeController**: Knowledge base entry management
- **HealthController**: Service health checks

### Service Layer (`service/`)
- **DynamoDbSessionService**: Core business logic for session operations
- Handles data persistence to DynamoDB
- Manages session lifecycle and validation
- Integrates with OpenSearch for indexing

### Model Layer (`model/`)
- **Domain Models**: Core entities (Session, Task, Project, etc.)
- **Request DTOs**: API request payloads
- **Response DTOs**: API response structures
- **Enums**: Status types (TaskStatus, etc.)

### Exception Layer (`exception/`)
- Custom exception classes for domain-specific errors
- Exception handlers for consistent error responses

### Interceptor Layer (`interceptor/`)
- JWT authentication interceptor
- Request validation and user context extraction

## Architectural Patterns

### Layered Architecture
- Clear separation between controllers, services, and data access
- Controllers handle HTTP concerns, services contain business logic
- Models represent domain concepts and data transfer objects

### Configuration Management
- Profile-based configuration (local, test, production)
- Environment variable injection for sensitive data
- Centralized properties with type-safe binding

### Data Storage Strategy
- **DynamoDB**: Primary data store for sessions, tasks, projects
- **OpenSearch**: Secondary index for full-text search
- Dual-write pattern for maintaining search index consistency

### Authentication & Authorization
- JWT-based authentication using interceptors
- Shared secret with eureka-auth service
- User context extraction from JWT claims

### Local Development Support
- DynamoDB Local integration via NoSQL Workbench
- Profile-specific configurations for local testing
- Automated table setup on application startup
