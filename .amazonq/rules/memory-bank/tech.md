# Technology Stack

## Programming Languages
- **Java 17**: Primary language with modern Java features
- **Shell**: Bash scripts for local development automation

## Frameworks & Libraries

### Core Framework
- **Spring Boot 3.2.5**: Application framework
- **Spring Web**: REST API development
- **Spring Validation**: Request validation

### AWS Integration
- **AWS SDK v2 (2.25.40)**: AWS service clients
  - DynamoDB: NoSQL database operations
  - STS: Security token service for credentials

### Search & Indexing
- **OpenSearch REST Client 2.13.0**: Full-text search capabilities

### Security
- **Auth0 Java JWT 4.4.0**: JWT token verification and validation

### Data Processing
- **Jackson**: JSON serialization/deserialization
- **Jackson JSR310**: Java 8 date/time support

### Development Tools
- **Lombok**: Boilerplate code reduction
- **Spring Boot Configuration Processor**: Type-safe configuration

### Testing
- **Spring Boot Test**: Testing framework
- **JUnit Jupiter**: Test execution
- **Testcontainers**: Integration testing with LocalStack
- **Testcontainers LocalStack**: AWS service mocking

## Build System
- **Gradle 8.7**: Build automation and dependency management
- **Gradle Wrapper**: Ensures consistent Gradle version across environments

## Data Stores
- **Amazon DynamoDB**: Primary NoSQL database for session data
- **DynamoDB Local**: Local development database (port 8000)
- **OpenSearch**: Search and analytics engine

## Development Environment

### Local Development
- **NoSQL Workbench**: DynamoDB Local management tool
- **Port 8000**: DynamoDB Local endpoint
- **Port 8080**: Application server

### Configuration Profiles
- `local`: Local development with DynamoDB Local
- `test`: Integration testing with Testcontainers
- `default`: Production configuration

## Key Dependencies

### Runtime Dependencies
```
spring-boot-starter-web
spring-boot-starter-validation
software.amazon.awssdk:dynamodb
software.amazon.awssdk:sts
opensearch-rest-client:2.13.0
java-jwt:4.4.0
jackson-datatype-jsr310
```

### Development Dependencies
```
lombok
spring-boot-configuration-processor
```

### Test Dependencies
```
spring-boot-starter-test
testcontainers:localstack
testcontainers:junit-jupiter
```

## Development Commands

### Build & Run
```bash
# Build the project
./gradlew build

# Run with local profile
./gradlew bootRun --args='--spring.profiles.active=local'

# Run tests
./gradlew test

# Clean build
./gradlew clean build
```

### Local Development
```bash
# Start local development environment
./start-local.sh

# Prerequisites:
# - Open NoSQL Workbench (starts DynamoDB Local on port 8000)
# - Service starts on port 8080
```

### Health Check
```bash
# Check service health
curl http://localhost:8080/health
```

## Environment Variables

### Required Configuration
- `TABLE_NAME`: DynamoDB table name (default: Eureka)
- `AWS_REGION`: AWS region (default: us-east-1)
- `JWT_SECRET`: JWT signing secret (must match eureka-auth)

### Optional Configuration
- `DYNAMODB_ENDPOINT_URL`: Custom DynamoDB endpoint (for local dev)
- `OPENSEARCH_HOST`: OpenSearch host (default: localhost)
- `OPENSEARCH_PORT`: OpenSearch port (default: 9200)
- `OPENSEARCH_USE_SSL`: Enable SSL for OpenSearch (default: false)
- `OPENSEARCH_USERNAME`: OpenSearch authentication username
- `OPENSEARCH_PASSWORD`: OpenSearch authentication password
- `OPENSEARCH_AWS_REGION`: AWS region for OpenSearch
- `OPENSEARCH_SEARCH_INDEX`: Search index name (default: eurekasessions)
- `OPENSEARCH_WRITE_INDEX`: Write index name (default: eureka-sessions)

## API Configuration
- **Port**: 8080
- **Naming Strategy**: snake_case for JSON properties
- **Date Format**: ISO-8601 timestamps (not epoch)
- **Unknown Properties**: Ignored during deserialization
