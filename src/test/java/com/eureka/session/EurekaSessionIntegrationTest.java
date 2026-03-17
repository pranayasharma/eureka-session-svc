package com.eureka.session;

import com.eureka.session.model.ChatMessage;
import com.eureka.session.model.TaskStatus;
import com.eureka.session.model.request.CreateSessionRequest;
import com.eureka.session.model.request.CreateTaskRequest;
import com.eureka.session.model.request.UpdateTaskRequest;
import com.eureka.session.model.response.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.testcontainers.containers.localstack.LocalStackContainer.Service.DYNAMODB;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EurekaSessionIntegrationTest {

    @Container
    static LocalStackContainer localstack = new LocalStackContainer(
            DockerImageName.parse("localstack/localstack:3.0"))
            .withServices(DYNAMODB);

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        registry.add("app.dynamodb-endpoint-url",
                () -> localstack.getEndpointOverride(DYNAMODB).toString());
    }

    @Autowired
    TestRestTemplate rest;

    @Autowired
    ObjectMapper objectMapper;

    static DynamoDbClient testDynamo;
    static final String TABLE = "EurekaSessionsTest";
    static final String GSI   = "TeamProjectsIndex";

    @BeforeAll
    static void setupTable() {
        testDynamo = DynamoDbClient.builder()
                .region(Region.of("us-east-1"))
                .endpointOverride(localstack.getEndpointOverride(DYNAMODB))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("test", "test")))
                .build();

        testDynamo.createTable(CreateTableRequest.builder()
                .tableName(TABLE)
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .attributeDefinitions(
                        AttributeDefinition.builder().attributeName("pk").attributeType(ScalarAttributeType.S).build(),
                        AttributeDefinition.builder().attributeName("sk").attributeType(ScalarAttributeType.S).build()
                )
                .keySchema(
                        KeySchemaElement.builder().attributeName("pk").keyType(KeyType.HASH).build(),
                        KeySchemaElement.builder().attributeName("sk").keyType(KeyType.RANGE).build()
                )
                .globalSecondaryIndexes(GlobalSecondaryIndex.builder()
                        .indexName(GSI)
                        .keySchema(
                                KeySchemaElement.builder().attributeName("sk").keyType(KeyType.HASH).build(),
                                KeySchemaElement.builder().attributeName("pk").keyType(KeyType.RANGE).build()
                        )
                        .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                        .build())
                .build());
    }

    // ─────────────────────────────────────────────────────────────────
    // Health
    // ─────────────────────────────────────────────────────────────────

    @Test
    @Order(1)
    void healthCheck() {
        ResponseEntity<HealthResponse> resp = rest.getForEntity("/health", HealthResponse.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getStatus()).isEqualTo("ok");
        assertThat(resp.getBody().getService()).isEqualTo("eureka-sessions");
        assertThat(resp.getBody().getVersion()).isEqualTo("2.0.0");
    }

    // ─────────────────────────────────────────────────────────────────
    // Session CRUD
    // ─────────────────────────────────────────────────────────────────

    @Test
    @Order(2)
    void createSession_autoGeneratesSessionId() {
        CreateSessionRequest req = new CreateSessionRequest();
        req.setChatHistory(List.of(new ChatMessage("user", "Hello")));

        ResponseEntity<CreateSessionResponse> resp = rest.postForEntity(
                "/teams/team-a/projects/project-alpha/sessions",
                req, CreateSessionResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resp.getBody().getSessionId()).isNotBlank();
        assertThat(resp.getBody().getSizeKb()).isGreaterThan(0);
        assertThat(resp.getBody().getTimestamp()).isNotBlank();
    }

    @Test
    @Order(3)
    void createSession_withExplicitSessionId() {
        CreateSessionRequest req = new CreateSessionRequest();
        req.setSessionId("my-session-1");
        req.setChatHistory(List.of(
                new ChatMessage("user", "Hi"),
                new ChatMessage("assistant", "Hello! How can I help?")
        ));

        ResponseEntity<CreateSessionResponse> resp = rest.postForEntity(
                "/teams/team-a/projects/project-alpha/sessions",
                req, CreateSessionResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resp.getBody().getSessionId()).isEqualTo("my-session-1");
    }

    @Test
    @Order(4)
    void getSession_returnsChatHistory() {
        // Create first
        CreateSessionRequest req = new CreateSessionRequest();
        req.setSessionId("get-test-session");
        req.setChatHistory(List.of(new ChatMessage("user", "What is Java?")));
        rest.postForEntity("/teams/team-a/projects/project-alpha/sessions", req, CreateSessionResponse.class);

        // Retrieve
        ResponseEntity<SessionDetail> resp = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/sessions/get-test-session",
                SessionDetail.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getSessionId()).isEqualTo("get-test-session");
        assertThat(resp.getBody().getChatHistory()).hasSize(1);
        assertThat(resp.getBody().getChatHistory().get(0).getRole()).isEqualTo("user");
        assertThat(resp.getBody().getChatHistory().get(0).getContent()).isEqualTo("What is Java?");
        assertThat(resp.getBody().isDeleted()).isFalse();
    }

    @Test
    @Order(5)
    void getSession_notFound_returns404() {
        ResponseEntity<Map> resp = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/sessions/nonexistent-xyz",
                Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @Order(6)
    void createSession_emptyChatHistory_returns422() {
        CreateSessionRequest req = new CreateSessionRequest();
        req.setChatHistory(List.of());

        ResponseEntity<Map> resp = rest.postForEntity(
                "/teams/team-a/projects/project-alpha/sessions",
                req, Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    @Order(7)
    void listSessions_returnsPaginatedResults() {
        // Create a few sessions
        for (int i = 0; i < 3; i++) {
            CreateSessionRequest req = new CreateSessionRequest();
            req.setSessionId("list-session-" + i);
            req.setChatHistory(List.of(new ChatMessage("user", "Message " + i)));
            rest.postForEntity("/teams/team-b/projects/proj-list/sessions", req, CreateSessionResponse.class);
        }

        ResponseEntity<SessionListResponse> resp = rest.getForEntity(
                "/teams/team-b/projects/proj-list/sessions?limit=2",
                SessionListResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getItems()).hasSize(2);
        assertThat(resp.getBody().getLastEvaluatedKey()).isNotNull();
    }

    @Test
    @Order(8)
    void softDelete_marksSessionDeleted() {
        // Create
        CreateSessionRequest req = new CreateSessionRequest();
        req.setSessionId("delete-me");
        req.setChatHistory(List.of(new ChatMessage("user", "Delete this")));
        rest.postForEntity("/teams/team-a/projects/project-alpha/sessions", req, CreateSessionResponse.class);

        // Delete
        rest.delete("/teams/team-a/projects/project-alpha/sessions/delete-me");

        // Verify still retrievable but marked deleted
        ResponseEntity<SessionDetail> detail = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/sessions/delete-me",
                SessionDetail.class);
        assertThat(detail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(detail.getBody().isDeleted()).isTrue();
    }

    @Test
    @Order(9)
    void crossTeamIsolation_teamBCannotAccessTeamA() {
        // Create session for team-a
        CreateSessionRequest req = new CreateSessionRequest();
        req.setSessionId("team-a-secret");
        req.setChatHistory(List.of(new ChatMessage("user", "Team A data")));
        rest.postForEntity("/teams/team-a/projects/project-alpha/sessions", req, CreateSessionResponse.class);

        // team-b tries to access team-a's project — should get 404 (different PK)
        ResponseEntity<Map> resp = rest.getForEntity(
                "/teams/team-b/projects/project-alpha/sessions/team-a-secret",
                Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ─────────────────────────────────────────────────────────────────
    // Project listing
    // ─────────────────────────────────────────────────────────────────

    @Test
    @Order(10)
    void listProjects_returnsProjectsForTeam() {
        ResponseEntity<ProjectListResponse> resp = rest.getForEntity(
                "/teams/team-a/projects",
                ProjectListResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getTeamId()).isEqualTo("team-a");
        assertThat(resp.getBody().getProjects()).isNotEmpty();
        assertThat(resp.getBody().getProjects().stream()
                .anyMatch(p -> p.getProjectId().equals("project-alpha"))).isTrue();
    }

    @Test
    @Order(11)
    void listProjects_emptyForNewTeam() {
        ResponseEntity<ProjectListResponse> resp = rest.getForEntity(
                "/teams/brand-new-team/projects",
                ProjectListResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getProjects()).isEmpty();
    }

    // ─────────────────────────────────────────────────────────────────
    // Task management
    // ─────────────────────────────────────────────────────────────────

    @Test
    @Order(12)
    void createTask_returnsQueuedTask() {
        CreateTaskRequest req = new CreateTaskRequest();
        req.setTaskId("task-001");
        req.setJiraKey("PROJ-123");
        req.setSessionId("my-session-1");
        req.setUserPrompt("Generate feature X");

        ResponseEntity<TaskResponse> resp = rest.postForEntity(
                "/teams/team-a/projects/project-alpha/tasks",
                req, TaskResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resp.getBody().getTaskId()).isEqualTo("task-001");
        assertThat(resp.getBody().getStatus()).isEqualTo(TaskStatus.QUEUED);
        assertThat(resp.getBody().getJiraKey()).isEqualTo("PROJ-123");
        assertThat(resp.getBody().getOutput()).isNull();
        assertThat(resp.getBody().getError()).isNull();
    }

    @Test
    @Order(13)
    void getTask_returnsTask() {
        ResponseEntity<TaskResponse> resp = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/tasks/task-001",
                TaskResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getTaskId()).isEqualTo("task-001");
    }

    @Test
    @Order(14)
    void updateTask_transitionsToProcessing() {
        UpdateTaskRequest req = new UpdateTaskRequest();
        req.setStatus(TaskStatus.PROCESSING);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<UpdateTaskRequest> entity = new HttpEntity<>(req, headers);

        ResponseEntity<TaskResponse> resp = rest.exchange(
                "/teams/team-a/projects/project-alpha/tasks/task-001",
                HttpMethod.PATCH, entity, TaskResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getStatus()).isEqualTo(TaskStatus.PROCESSING);
    }

    @Test
    @Order(15)
    void updateTask_transitionsToComplete_withOutput() {
        UpdateTaskRequest req = new UpdateTaskRequest();
        req.setStatus(TaskStatus.COMPLETE);
        req.setOutput(Map.of("result", "Code generated successfully", "lines", 42));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<UpdateTaskRequest> entity = new HttpEntity<>(req, headers);

        ResponseEntity<TaskResponse> resp = rest.exchange(
                "/teams/team-a/projects/project-alpha/tasks/task-001",
                HttpMethod.PATCH, entity, TaskResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getStatus()).isEqualTo(TaskStatus.COMPLETE);
        assertThat(resp.getBody().getOutput()).containsKey("result");
    }

    @Test
    @Order(16)
    void listTasks_returnsAllTasks() {
        ResponseEntity<TaskListResponse> resp = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/tasks",
                TaskListResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getTasks()).isNotEmpty();
        assertThat(resp.getBody().getCount()).isGreaterThan(0);
    }

    @Test
    @Order(17)
    void getTask_notFound_returns404() {
        ResponseEntity<Map> resp = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/tasks/nonexistent-task",
                Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @Order(18)
    void inputSanitization_invalidIdChars_returns400() {
        ResponseEntity<Map> resp = rest.getForEntity(
                "/teams/team-a/projects/project-alpha/sessions/../../etc/passwd",
                Map.class);

        // Path traversal should return 400 or 404 (invalid id rejected)
        assertThat(resp.getStatusCode().value()).isIn(400, 404);
    }
}
