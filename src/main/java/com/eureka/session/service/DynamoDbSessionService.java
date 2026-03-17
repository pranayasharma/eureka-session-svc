package com.eureka.session.service;

import com.eureka.session.config.AppProperties;
import com.eureka.session.exception.PayloadTooLargeException;
import com.eureka.session.exception.PermissionException;
import com.eureka.session.exception.ResourceNotFoundException;
import com.eureka.session.model.ChatMessage;
import com.eureka.session.model.TaskStatus;
import com.eureka.session.model.request.CreateKnowledgeRequest;
import com.eureka.session.model.request.CreateSessionRequest;
import com.eureka.session.model.request.CreateTaskRequest;
import com.eureka.session.model.request.StoreContextRequest;
import com.eureka.session.model.request.UpdateKnowledgeRequest;
import com.eureka.session.model.request.UpdateTaskRequest;
import com.eureka.session.model.response.*;
import com.eureka.session.model.response.RepoContextMetaResponse;
import com.eureka.session.model.response.RepoContextResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * DynamoDbSessionService — Eureka single-table DynamoDB service (org-first schema).
 *
 * Schema
 * ──────
 *   PK  pk  = ORG#{orgId}
 *   SK  sk  = TEAM#{teamId}
 *             TEAM#{teamId}#PROJECT#{projectId}#METADATA
 *             TEAM#{teamId}#PROJECT#{projectId}#SESSION#{ts20}#{sessionId}
 *             TEAM#{teamId}#PROJECT#{projectId}#TASK#{taskId}
 *             TEAM#{teamId}#PROJECT#{projectId}#KNOWLEDGE#{entryId}
 *             TEAM#{teamId}#USAGE#{YYYY-MM}
 *
 * Isolation
 * ─────────
 *   1. Every query uses PK = ORG#{orgId} — cross-org access is physically
 *      impossible at the storage engine level.
 *   2. checkOrgIsolation() verifies org_id on every returned item and logs
 *      ORG_ISOLATION_BREACH before dropping any mismatched item.
 *
 * Soft deletes
 * ────────────
 *   deleted_at (ISO timestamp) + ttl (epoch-seconds, 90 days).
 *   DynamoDB TTL auto-removes the item; no hard-delete code in this service.
 *
 * Consistency
 * ───────────
 *   All reads use eventual consistency (ConsistentRead=false) by default.
 *   GSI reads are always eventually consistent (DynamoDB constraint).
 */
@Service
public class DynamoDbSessionService {

    private static final Logger log = LoggerFactory.getLogger("eureka.dynamodb");

    private static final Pattern ID_PATTERN =
            Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private static final DateTimeFormatter ISO_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    /** 90-day TTL window for soft-deleted items (epoch-seconds). */
    private static final long TTL_SOFT_DELETE_SECONDS = 90L * 24 * 60 * 60;

    private final DynamoDbClient    dynamo;
    private final AppProperties     props;
    private final ObjectMapper      objectMapper;
    private final OpenSearchService openSearchService;

    public DynamoDbSessionService(DynamoDbClient dynamo, AppProperties props,
                                   ObjectMapper objectMapper,
                                   OpenSearchService openSearchService) {
        this.dynamo            = dynamo;
        this.props             = props;
        this.objectMapper      = objectMapper;
        this.openSearchService = openSearchService;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Session operations
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Create a new session or update an existing one (identified by sessionId).
     *
     * New session: PutItem with a timestamp-embedded SK so that list_sessions
     * returns results newest-first via ScanIndexForward=false — no GSI needed.
     *
     * Existing session: GSI4 (SessionLookupIndex) lookup → UpdateItem in place.
     * The SK is immutable after creation.
     */
    public CreateSessionResponse createOrAppend(String orgId, String teamId,
                                                 String projectId,
                                                 CreateSessionRequest req) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String  sessionId = (req.getSessionId() != null) ? req.getSessionId()
                                                          : UUID.randomUUID().toString();
        Instant now       = Instant.now();
        long    tsMs      = now.toEpochMilli();
        String  isoNow    = ISO_FMT.format(now);

        // Compress chat history
        String chatJson;
        try {
            chatJson = objectMapper.writeValueAsString(req.getChatHistory());
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to serialize chat_history: " + e.getMessage());
        }
        byte[] compressed    = compress(chatJson);
        double sizeKb        = compressed.length / 1024.0;
        validateSize(sizeKb, sessionId, teamId);
        String compressedB64 = Base64.getEncoder().encodeToString(compressed);
        String userPrompt    = extractUserPrompt(req.getChatHistory());

        // Check if sessionId already exists via GSI4 (KEYS_ONLY — very cheap)
        SessionKeys existing = lookupSessionKeys(orgId, sessionId);

        if (existing != null) {
            // ── Update existing ───────────────────────────────────────────────
            dynamo.updateItem(UpdateItemRequest.builder()
                    .tableName(props.getTableName())
                    .key(Map.of("pk", av(existing.pk()), "sk", av(existing.sk())))
                    .updateExpression("SET chat_history = :ch, size_kb = :sz, updated_at = :ts")
                    .conditionExpression("org_id = :oid")
                    .expressionAttributeValues(Map.of(
                            ":ch",  av(compressedB64),
                            ":sz",  av(String.format("%.2f", sizeKb)),
                            ":ts",  av(isoNow),
                            ":oid", av(orgId)
                    ))
                    .build());

            log.info("Session updated session_id={} org={} team={} size_kb={}",
                    sessionId, orgId, teamId, sizeKb);
            final String finalTs = isoNow;
            CompletableFuture.runAsync(() -> {
                try {
                    openSearchService.indexSession(sessionId, orgId, teamId, projectId,
                            userPrompt, "", Collections.emptyList(), finalTs);
                } catch (Exception e) {
                    log.warn("opensearch_async_index_failed session_id={} error={}", sessionId, e.getMessage());
                }
            });
            return new CreateSessionResponse(sessionId, round2(sizeKb), isoNow);
        }

        // ── Create new ────────────────────────────────────────────────────────
        String pk = buildPk(orgId);
        String sk = buildSessionSk(teamId, projectId, tsMs, sessionId);

        Map<String, AttributeValue> item = new HashMap<>();
        item.put("pk",           av(pk));
        item.put("sk",           av(sk));
        // Required on every item
        item.put("org_id",       av(orgId));     // GSI4 SK (sparse: SESSION items only)
        item.put("team_id",      av(teamId));
        item.put("project_id",   av(projectId));
        item.put("type",         av("SESSION"));
        item.put("created_at",   av(isoNow));
        item.put("updated_at",   av(isoNow));
        // Session-specific
        item.put("session_id",   av(sessionId)); // GSI4 PK (sparse: SESSION items only)
        item.put("timestamp_ms", AttributeValue.fromN(String.valueOf(tsMs)));
        item.put("timestamp",    av(isoNow));
        item.put("chat_history", av(compressedB64));
        item.put("size_kb",      av(String.format("%.2f", sizeKb)));

        dynamo.putItem(PutItemRequest.builder()
                .tableName(props.getTableName())
                .item(item)
                .conditionExpression("attribute_not_exists(pk)")
                .build());

        upsertProjectMetadata(orgId, teamId, projectId, isoNow);

        final String finalTs = isoNow;
        CompletableFuture.runAsync(() -> {
            try {
                openSearchService.indexSession(sessionId, orgId, teamId, projectId,
                        userPrompt, "", Collections.emptyList(), finalTs);
            } catch (Exception e) {
                log.warn("opensearch_async_index_failed session_id={} error={}", sessionId, e.getMessage());
            }
        });

        log.info("Session created session_id={} org={} team={} project={} size_kb={}",
                sessionId, orgId, teamId, projectId, sizeKb);
        return new CreateSessionResponse(sessionId, round2(sizeKb), isoNow);
    }

    /**
     * Fetch a single session. Uses GSI4 to resolve pk+sk, then GetItem.
     * Defensive org_id check before returning.
     */
    public SessionDetail getSession(String orgId, String teamId,
                                     String projectId, String sessionId) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");
        sanitize(sessionId, "session_id");

        SessionKeys keys = lookupSessionKeys(orgId, sessionId);
        if (keys == null) {
            throw new ResourceNotFoundException("Session not found: " + sessionId);
        }

        GetItemResponse resp = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(keys.pk()), "sk", av(keys.sk())))
                .consistentRead(false)
                .build());

        if (!resp.hasItem() || resp.item().isEmpty()) {
            throw new ResourceNotFoundException("Session not found: " + sessionId);
        }

        Map<String, AttributeValue> raw =
                checkOrgIsolation(List.of(resp.item()), orgId, "getSession")
                        .stream().findFirst()
                        .orElseThrow(() -> new PermissionException("Access denied"));

        if (isSoftDeleted(raw)) {
            throw new ResourceNotFoundException("Session not found: " + sessionId);
        }
        return mapToSessionDetail(raw);
    }

    /**
     * List non-deleted sessions for a project, newest first.
     * Main table query — no GSI needed; timestamp is embedded in the SK.
     */
    public SessionListResponse listSessions(String orgId, String teamId,
                                             String projectId, int limit,
                                             String cursor) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        QueryRequest.Builder qb = QueryRequest.builder()
                .tableName(props.getTableName())
                .keyConditionExpression("pk = :pk AND begins_with(sk, :prefix)")
                .filterExpression("attribute_not_exists(deleted_at)")
                .expressionAttributeValues(Map.of(
                        ":pk",     av(buildPk(orgId)),
                        ":prefix", av(buildSessionSkPrefix(teamId, projectId))
                ))
                .scanIndexForward(false)    // newest first via descending SK
                .consistentRead(false)
                .limit(limit);

        if (cursor != null && !cursor.isBlank()) {
            qb.exclusiveStartKey(deserializeCursor(cursor));
        }

        QueryResponse resp = dynamo.query(qb.build());
        List<Map<String, AttributeValue>> safe =
                checkOrgIsolation(resp.items(), orgId, "listSessions");

        List<SessionSummary> items = safe.stream()
                .map(this::mapToSessionSummary)
                .collect(Collectors.toList());

        String nextCursor = (resp.hasLastEvaluatedKey() && !resp.lastEvaluatedKey().isEmpty())
                ? serializeCursor(resp.lastEvaluatedKey()) : null;

        return new SessionListResponse(items, nextCursor);
    }

    /**
     * Soft-delete a session: sets deleted_at + ttl (90 days).
     * Uses GSI4 to locate pk+sk. Idempotent — already-deleted items are a no-op.
     */
    public void softDelete(String orgId, String teamId,
                            String projectId, String sessionId) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");
        sanitize(sessionId, "session_id");

        SessionKeys keys = lookupSessionKeys(orgId, sessionId);
        if (keys == null) {
            throw new ResourceNotFoundException("Session not found: " + sessionId);
        }

        String now    = ISO_FMT.format(Instant.now());
        long   ttlVal = Instant.now().plusSeconds(TTL_SOFT_DELETE_SECONDS).getEpochSecond();

        try {
            dynamo.updateItem(UpdateItemRequest.builder()
                    .tableName(props.getTableName())
                    .key(Map.of("pk", av(keys.pk()), "sk", av(keys.sk())))
                    .updateExpression(
                            "SET deleted_at = :da, #ttl = :ttl, updated_at = :ua")
                    .conditionExpression(
                            "org_id = :oid AND attribute_not_exists(deleted_at)")
                    .expressionAttributeNames(Map.of("#ttl", "ttl"))
                    .expressionAttributeValues(Map.of(
                            ":da",  av(now),
                            ":ttl", AttributeValue.fromN(String.valueOf(ttlVal)),
                            ":ua",  av(now),
                            ":oid", av(orgId)
                    ))
                    .build());
        } catch (ConditionalCheckFailedException e) {
            log.warn("softDelete: condition failed (already deleted or org mismatch) session={}",
                    sessionId);
            return;
        }

        CompletableFuture.runAsync(() -> openSearchService.markDeleted(sessionId));

        log.info("Session soft-deleted session_id={} org={} team={} project={}",
                sessionId, orgId, teamId, projectId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Project operations
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * List non-deleted projects for a team using GSI2 (OrgActiveProjectsIndex).
     * GSI2 is sparse — only PROJECT metadata items carry gsi2_pk / gsi2_sk.
     */
    public ProjectListResponse listProjects(String orgId, String teamId, int limit) {
        sanitize(orgId,  "org_id");
        sanitize(teamId, "team_id");

        QueryResponse resp = dynamo.query(QueryRequest.builder()
                .tableName(props.getTableName())
                .indexName("OrgActiveProjectsIndex")
                .keyConditionExpression("gsi2_pk = :gsi2pk AND begins_with(gsi2_sk, :prefix)")
                .filterExpression("attribute_not_exists(deleted_at)")
                .expressionAttributeValues(Map.of(
                        ":gsi2pk", av(buildPk(orgId)),
                        ":prefix", av("TEAM#" + teamId + "#PROJECT#")
                ))
                .consistentRead(false)
                .limit(limit)
                .build());

        List<Map<String, AttributeValue>> safe =
                checkOrgIsolation(resp.items(), orgId, "listProjects");

        List<ProjectInfo> projects = safe.stream()
                .map(item -> new ProjectInfo(
                        item.containsKey("project_id") ? item.get("project_id").s() : "unknown",
                        item.containsKey("num_sessions")
                                ? Long.parseLong(item.get("num_sessions").n()) : 0L
                ))
                .collect(Collectors.toList());

        return new ProjectListResponse(teamId, projects);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Task operations
    // ─────────────────────────────────────────────────────────────────────────

    public TaskResponse createTask(String orgId, String teamId,
                                    String projectId, CreateTaskRequest req) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String taskId = (req.getTaskId() != null) ? req.getTaskId()
                                                   : UUID.randomUUID().toString();
        String now = ISO_FMT.format(Instant.now());

        Map<String, AttributeValue> item = new HashMap<>();
        item.put("pk",          av(buildPk(orgId)));
        item.put("sk",          av(buildTaskSk(teamId, projectId, taskId)));
        item.put("org_id",      av(orgId));
        item.put("team_id",     av(teamId));
        item.put("project_id",  av(projectId));
        item.put("task_id",     av(taskId));
        item.put("type",        av("TASK"));
        item.put("status",      av(TaskStatus.QUEUED.getValue()));
        item.put("user_prompt", av(req.getUserPrompt()));
        item.put("created_at",  av(now));
        item.put("updated_at",  av(now));
        if (req.getJiraKey()   != null) item.put("jira_key",   av(req.getJiraKey()));
        if (req.getSessionId() != null) item.put("session_id", av(req.getSessionId()));

        dynamo.putItem(PutItemRequest.builder()
                .tableName(props.getTableName())
                .item(item)
                .conditionExpression("attribute_not_exists(pk)")
                .build());

        log.info("Task created task_id={} org={} team={} project={}",
                taskId, orgId, teamId, projectId);
        return mapToTaskResponse(item);
    }

    public TaskResponse getTask(String orgId, String teamId,
                                 String projectId, String taskId) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        GetItemResponse resp = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of(
                        "pk", av(buildPk(orgId)),
                        "sk", av(buildTaskSk(teamId, projectId, taskId))
                ))
                .consistentRead(false)
                .build());

        if (!resp.hasItem() || resp.item().isEmpty()) {
            throw new ResourceNotFoundException("Task not found: " + taskId);
        }

        return checkOrgIsolation(List.of(resp.item()), orgId, "getTask")
                .stream().findFirst()
                .map(this::mapToTaskResponse)
                .orElseThrow(() -> new PermissionException("Access denied"));
    }

    public TaskListResponse listTasks(String orgId, String teamId,
                                       String projectId, int limit) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        QueryResponse resp = dynamo.query(QueryRequest.builder()
                .tableName(props.getTableName())
                .keyConditionExpression("pk = :pk AND begins_with(sk, :prefix)")
                .filterExpression("attribute_not_exists(deleted_at)")
                .expressionAttributeValues(Map.of(
                        ":pk",     av(buildPk(orgId)),
                        ":prefix", av(buildTaskSkPrefix(teamId, projectId))
                ))
                .consistentRead(false)
                .scanIndexForward(false)
                .limit(limit)
                .build());

        List<TaskResponse> tasks =
                checkOrgIsolation(resp.items(), orgId, "listTasks").stream()
                        .map(this::mapToTaskResponse)
                        .collect(Collectors.toList());

        return new TaskListResponse(tasks);
    }

    public TaskResponse updateTask(String orgId, String teamId,
                                    String projectId, String taskId,
                                    UpdateTaskRequest req) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String pk = buildPk(orgId);
        String sk = buildTaskSk(teamId, projectId, taskId);

        // Verify exists and belongs to org
        GetItemResponse existing = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .consistentRead(false)
                .build());
        if (!existing.hasItem() || existing.item().isEmpty()) {
            throw new ResourceNotFoundException("Task not found: " + taskId);
        }
        checkOrgIsolation(List.of(existing.item()), orgId, "updateTask—preflight")
                .stream().findFirst()
                .orElseThrow(() -> new PermissionException("Access denied"));

        String now = ISO_FMT.format(Instant.now());

        Map<String, AttributeValue> exprValues = new HashMap<>();
        exprValues.put(":status",     av(req.getStatus().getValue()));
        exprValues.put(":updated_at", av(now));
        exprValues.put(":oid",        av(orgId));

        StringBuilder updateExpr = new StringBuilder(
                "SET #status = :status, updated_at = :updated_at");
        Map<String, String> exprNames = new HashMap<>();
        exprNames.put("#status", "status");

        if (req.getOutput() != null) {
            try {
                exprValues.put(":output", av(objectMapper.writeValueAsString(req.getOutput())));
                updateExpr.append(", #output = :output");
                exprNames.put("#output", "output");
            } catch (Exception e) {
                throw new IllegalArgumentException("Failed to serialize output: " + e.getMessage());
            }
        }
        if (req.getError() != null) {
            exprValues.put(":error", av(req.getError()));
            updateExpr.append(", #err = :error");
            exprNames.put("#err", "error");
        }

        UpdateItemResponse updateResp = dynamo.updateItem(UpdateItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .updateExpression(updateExpr.toString())
                .conditionExpression("org_id = :oid")
                .expressionAttributeNames(exprNames)
                .expressionAttributeValues(exprValues)
                .returnValues(ReturnValue.ALL_NEW)
                .build());

        log.info("Task updated task_id={} status={} org={}", taskId, req.getStatus(), orgId);
        return mapToTaskResponse(updateResp.attributes());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Knowledge operations
    // ─────────────────────────────────────────────────────────────────────────

    public KnowledgeListResponse listKnowledge(String orgId, String teamId,
                                                String projectId) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        QueryResponse resp = dynamo.query(QueryRequest.builder()
                .tableName(props.getTableName())
                .keyConditionExpression("pk = :pk AND begins_with(sk, :prefix)")
                .expressionAttributeValues(Map.of(
                        ":pk",     av(buildPk(orgId)),
                        ":prefix", av(buildKnowledgeSkPrefix(teamId, projectId))
                ))
                .consistentRead(false)
                .build());

        List<KnowledgeEntry> entries =
                checkOrgIsolation(resp.items(), orgId, "listKnowledge").stream()
                        .map(this::mapToKnowledgeEntry)
                        .collect(Collectors.toList());

        return new KnowledgeListResponse(teamId, projectId, entries);
    }

    public KnowledgeEntry createKnowledge(String orgId, String teamId,
                                           String projectId, String entryId,
                                           CreateKnowledgeRequest req) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String now = ISO_FMT.format(Instant.now());
        String tagsJson;
        try { tagsJson = objectMapper.writeValueAsString(req.getTags()); }
        catch (Exception e) { tagsJson = "[]"; }

        Map<String, AttributeValue> item = new HashMap<>();
        item.put("pk",         av(buildPk(orgId)));
        item.put("sk",         av(buildKnowledgeSk(teamId, projectId, entryId)));
        item.put("org_id",     av(orgId));
        item.put("team_id",    av(teamId));
        item.put("project_id", av(projectId));
        item.put("entry_id",   av(entryId));
        item.put("type",       av("KNOWLEDGE"));
        item.put("title",      av(req.getTitle()));
        item.put("content",    av(req.getContent()));
        item.put("tags",       av(tagsJson));
        item.put("created_by", av(req.getCreatedBy()));
        item.put("created_at", av(now));
        item.put("updated_at", av(now));

        dynamo.putItem(PutItemRequest.builder()
                .tableName(props.getTableName())
                .item(item)
                .build());

        log.info("Knowledge entry created entry_id={} org={} team={} project={}",
                entryId, orgId, teamId, projectId);
        return mapToKnowledgeEntry(item);
    }

    public KnowledgeEntry updateKnowledge(String orgId, String teamId,
                                           String projectId, String entryId,
                                           UpdateKnowledgeRequest req) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String pk = buildPk(orgId);
        String sk = buildKnowledgeSk(teamId, projectId, entryId);

        GetItemResponse existing = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .build());
        if (!existing.hasItem() || existing.item().isEmpty()) {
            throw new ResourceNotFoundException("Knowledge entry not found: " + entryId);
        }
        checkOrgIsolation(List.of(existing.item()), orgId, "updateKnowledge—preflight")
                .stream().findFirst()
                .orElseThrow(() -> new PermissionException("Access denied"));

        String tagsJson;
        try { tagsJson = objectMapper.writeValueAsString(req.getTags()); }
        catch (Exception e) { tagsJson = "[]"; }

        String now = ISO_FMT.format(Instant.now());

        UpdateItemResponse updateResp = dynamo.updateItem(UpdateItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .updateExpression(
                        "SET title = :title, content = :content, tags = :tags, updated_at = :ts")
                .conditionExpression("org_id = :oid")
                .expressionAttributeValues(Map.of(
                        ":title",   av(req.getTitle()),
                        ":content", av(req.getContent()),
                        ":tags",    av(tagsJson),
                        ":ts",      av(now),
                        ":oid",     av(orgId)
                ))
                .returnValues(ReturnValue.ALL_NEW)
                .build());

        log.info("Knowledge entry updated entry_id={} org={}", entryId, orgId);
        return mapToKnowledgeEntry(updateResp.attributes());
    }

    public void deleteKnowledge(String orgId, String teamId,
                                 String projectId, String entryId) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String pk = buildPk(orgId);
        String sk = buildKnowledgeSk(teamId, projectId, entryId);

        GetItemResponse existing = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .build());
        if (!existing.hasItem() || existing.item().isEmpty()) {
            throw new ResourceNotFoundException("Knowledge entry not found: " + entryId);
        }
        checkOrgIsolation(List.of(existing.item()), orgId, "deleteKnowledge—preflight")
                .stream().findFirst()
                .orElseThrow(() -> new PermissionException("Access denied"));

        dynamo.deleteItem(DeleteItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .conditionExpression("org_id = :oid")
                .expressionAttributeValues(Map.of(":oid", av(orgId)))
                .build());

        log.info("Knowledge entry deleted entry_id={} org={}", entryId, orgId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Repo initial context  (README summary + file-tree summary)
    // SK = TEAM#{teamId}#PROJECT#{projectId}#INITIAL_{README|STRUCTURE}
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Upsert a repo context item (README or STRUCTURE).
     *
     * The orchestrator has already summarised and redacted the content; this
     * method only compresses the raw strings, writes to DynamoDB and returns
     * a lightweight response with the stored metadata.
     *
     * @param contextType  "README" | "STRUCTURE"  (case-insensitive, normalised)
     */
    public RepoContextResponse storeRepoContext(String orgId, String teamId,
                                                String projectId, String contextType,
                                                StoreContextRequest req) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");

        String typeUpper  = contextType.toUpperCase();
        String pk         = buildPk(orgId);
        String sk         = buildContextSk(teamId, projectId, typeUpper);
        String isoNow     = ISO_FMT.format(Instant.now());

        // Compress summary + fingerprint
        byte[] compSummary     = compressString(req.getSummary());
        byte[] compFingerprint = compressString(req.getFingerprint());
        int    sizeSummary     = compSummary.length;

        String summaryB64     = Base64.getEncoder().encodeToString(compSummary);
        String fingerprintB64 = Base64.getEncoder().encodeToString(compFingerprint);

        // Determine current version (0 if new)
        int currentVersion = getContextVersion(pk, sk);
        String createdAt   = currentVersion == 0 ? isoNow : getContextCreatedAt(pk, sk);

        Map<String, AttributeValue> item = new HashMap<>();
        item.put("pk",                    av(pk));
        item.put("sk",                    av(sk));
        item.put("org_id",                av(orgId));
        item.put("team_id",               av(teamId));
        item.put("project_id",            av(projectId));
        item.put("type",                  av("REPO_CONTEXT"));
        item.put("context_type",          av(typeUpper));
        item.put("summary",               av(summaryB64));
        item.put("fingerprint",           av(fingerprintB64));
        item.put("content_hash",          av(req.getContentHash()));
        item.put("repo_full_name",        av(req.getRepoFullName()));
        item.put("branch",                av(req.getBranch()));
        item.put("compressed_size_bytes", AttributeValue.fromN(String.valueOf(sizeSummary)));
        item.put("version",               AttributeValue.fromN(String.valueOf(currentVersion + 1)));
        item.put("created_at",            av(createdAt));
        item.put("updated_at",            av(isoNow));

        dynamo.putItem(PutItemRequest.builder()
                .tableName(props.getTableName())
                .item(item)
                .build());

        log.info("Repo context stored context_type={} org={} team={} project={} repo={} size_bytes={}",
                typeUpper, orgId, teamId, projectId, req.getRepoFullName(), sizeSummary);

        return mapToContextResponse(item, req.getSummary(), req.getFingerprint());
    }

    /**
     * Retrieve a repo context item with decompressed summary and fingerprint.
     * Returns null if the item doesn't exist.
     */
    public RepoContextResponse getRepoContext(String orgId, String teamId,
                                              String projectId, String contextType) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");
        String typeUpper = contextType.toUpperCase();
        String pk = buildPk(orgId);
        String sk = buildContextSk(teamId, projectId, typeUpper);

        GetItemResponse resp = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .consistentRead(false)
                .build());

        if (!resp.hasItem()) return null;

        Map<String, AttributeValue> item = resp.item();
        checkOrgIsolation(List.of(item), orgId, "getRepoContext");

        String summary     = decompressString(item.get("summary").s());
        String fingerprint = decompressString(item.get("fingerprint").s());

        log.info("Repo context fetched context_type={} org={} team={} project={}",
                typeUpper, orgId, teamId, projectId);
        return mapToContextResponse(item, summary, fingerprint);
    }

    /**
     * Lightweight metadata fetch — no decompression.
     * Returns null if the item doesn't exist.
     */
    public RepoContextMetaResponse getRepoContextMeta(String orgId, String teamId,
                                                      String projectId, String contextType) {
        sanitize(orgId,     "org_id");
        sanitize(teamId,    "team_id");
        sanitize(projectId, "project_id");
        String typeUpper = contextType.toUpperCase();
        String pk = buildPk(orgId);
        String sk = buildContextSk(teamId, projectId, typeUpper);

        GetItemResponse resp = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .projectionExpression("org_id, context_type, content_hash, repo_full_name, branch, #v, updated_at")
                .expressionAttributeNames(Map.of("#v", "version"))
                .consistentRead(false)
                .build());

        RepoContextMetaResponse meta = new RepoContextMetaResponse();
        if (!resp.hasItem()) {
            meta.setExists(false);
            meta.setContextType(typeUpper);
            return meta;
        }

        Map<String, AttributeValue> item = resp.item();
        checkOrgIsolation(List.of(item), orgId, "getRepoContextMeta");

        meta.setExists(true);
        meta.setContextType(typeUpper);
        meta.setContentHash(item.get("content_hash").s());
        meta.setRepoFullName(item.get("repo_full_name").s());
        meta.setBranch(item.get("branch").s());
        meta.setVersion(Integer.parseInt(item.get("version").n()));
        meta.setUpdatedAt(item.get("updated_at").s());
        return meta;
    }

    // ── Context helpers ───────────────────────────────────────────────────────

    private static String buildContextSk(String teamId, String projectId, String typeUpper) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#INITIAL_" + typeUpper;
    }

    private int getContextVersion(String pk, String sk) {
        try {
            GetItemResponse r = dynamo.getItem(GetItemRequest.builder()
                    .tableName(props.getTableName())
                    .key(Map.of("pk", av(pk), "sk", av(sk)))
                    .projectionExpression("#v")
                    .expressionAttributeNames(Map.of("#v", "version"))
                    .build());
            if (!r.hasItem()) return 0;
            AttributeValue v = r.item().get("version");
            return v != null ? Integer.parseInt(v.n()) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private String getContextCreatedAt(String pk, String sk) {
        try {
            GetItemResponse r = dynamo.getItem(GetItemRequest.builder()
                    .tableName(props.getTableName())
                    .key(Map.of("pk", av(pk), "sk", av(sk)))
                    .projectionExpression("created_at")
                    .build());
            if (!r.hasItem()) return ISO_FMT.format(Instant.now());
            AttributeValue v = r.item().get("created_at");
            return v != null ? v.s() : ISO_FMT.format(Instant.now());
        } catch (Exception e) {
            return ISO_FMT.format(Instant.now());
        }
    }

    private RepoContextResponse mapToContextResponse(Map<String, AttributeValue> item,
                                                     String summary, String fingerprint) {
        RepoContextResponse r = new RepoContextResponse();
        r.setContextType(item.get("context_type").s());
        r.setSummary(summary);
        r.setFingerprint(fingerprint);
        r.setContentHash(item.get("content_hash").s());
        r.setRepoFullName(item.get("repo_full_name").s());
        r.setBranch(item.get("branch").s());
        r.setVersion(Integer.parseInt(item.get("version").n()));
        r.setCreatedAt(item.get("created_at").s());
        r.setUpdatedAt(item.get("updated_at").s());
        r.setCompressedSizeBytes(Integer.parseInt(item.get("compressed_size_bytes").n()));
        return r;
    }

    /** Compress any string (not just JSON) using GZIP level 9. */
    private byte[] compressString(String text) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(bos) {{
                def.setLevel(Deflater.BEST_COMPRESSION);
            }}) {
                gz.write(text.getBytes(StandardCharsets.UTF_8));
            }
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to compress string: " + e.getMessage(), e);
        }
    }

    /** Decompress a Base64-encoded GZIP string back to the original text. */
    private String decompressString(String base64Compressed) {
        try {
            byte[] bytes = Base64.getDecoder().decode(base64Compressed);
            try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                return new String(gis.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to decompress string: " + e.getMessage(), e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Defensive org isolation
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Drop any item whose org_id attribute does not match expectedOrgId.
     * A mismatch is a critical security event — log it and drop; never surface
     * the offending item to the caller.
     */
    private List<Map<String, AttributeValue>> checkOrgIsolation(
            List<Map<String, AttributeValue>> items,
            String expectedOrgId,
            String caller) {

        List<Map<String, AttributeValue>> safe = new ArrayList<>();
        for (Map<String, AttributeValue> item : items) {
            AttributeValue orgAttr = item.get("org_id");
            String itemOrg = (orgAttr != null) ? orgAttr.s() : "<missing>";
            if (!expectedOrgId.equals(itemOrg)) {
                // CRITICAL — wire a CloudWatch metric / PagerDuty alert here
                log.error("ORG_ISOLATION_BREACH caller={} expected_org={} item_org={} pk={} sk={}",
                        caller, expectedOrgId, itemOrg,
                        item.containsKey("pk") ? item.get("pk").s() : "<unknown>",
                        item.containsKey("sk") ? item.get("sk").s() : "<unknown>");
                continue;
            }
            safe.add(item);
        }
        return safe;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // GSI4 session lookup
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Query GSI4 (SessionLookupIndex) to resolve the main-table pk+sk for a session.
     * The GSI SK is org_id, so cross-org lookup is impossible even at the index level.
     *
     * @return SessionKeys or null if not found
     */
    private SessionKeys lookupSessionKeys(String orgId, String sessionId) {
        QueryResponse resp = dynamo.query(QueryRequest.builder()
                .tableName(props.getTableName())
                .indexName("SessionLookupIndex")
                .keyConditionExpression("session_id = :sid AND org_id = :oid")
                .expressionAttributeValues(Map.of(
                        ":sid", av(sessionId),
                        ":oid", av(orgId)
                ))
                .limit(1)
                .build());

        if (resp.items().isEmpty()) return null;
        Map<String, AttributeValue> hit = resp.items().get(0);
        return new SessionKeys(hit.get("pk").s(), hit.get("sk").s());
    }

    /** Immutable carrier for a pk+sk pair from GSI4. */
    private record SessionKeys(String pk, String sk) {}

    // ─────────────────────────────────────────────────────────────────────────
    // Project metadata upsert
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Upsert the project METADATA sentinel.
     * Includes sparse GSI2 attributes (gsi2_pk, gsi2_sk) so the project
     * appears in OrgActiveProjectsIndex queries.
     */
    private void upsertProjectMetadata(String orgId, String teamId,
                                        String projectId, String now) {
        try {
            dynamo.updateItem(UpdateItemRequest.builder()
                    .tableName(props.getTableName())
                    .key(Map.of(
                            "pk", av(buildPk(orgId)),
                            "sk", av(buildProjectMetadataSk(teamId, projectId))
                    ))
                    .updateExpression(
                            "SET org_id     = if_not_exists(org_id, :oid), " +
                            "    team_id    = if_not_exists(team_id, :tid), " +
                            "    project_id = if_not_exists(project_id, :pid), " +
                            "    #type      = if_not_exists(#type, :t), " +
                            "    created_at = if_not_exists(created_at, :ts), " +
                            "    gsi2_pk    = if_not_exists(gsi2_pk, :g2pk), " +
                            "    gsi2_sk    = if_not_exists(gsi2_sk, :g2sk), " +
                            "    last_updated = :ts " +
                            "ADD num_sessions :one")
                    .expressionAttributeNames(Map.of("#type", "type"))
                    .expressionAttributeValues(Map.of(
                            ":oid",  av(orgId),
                            ":tid",  av(teamId),
                            ":pid",  av(projectId),
                            ":t",    av("PROJECT"),
                            ":ts",   av(now),
                            ":g2pk", av(buildPk(orgId)),
                            ":g2sk", av("TEAM#" + teamId + "#PROJECT#" + projectId),
                            ":one",  AttributeValue.fromN("1")
                    ))
                    .build());
        } catch (Exception e) {
            log.warn("Failed to upsert project metadata org={} team={} project={}: {}",
                    orgId, teamId, projectId, e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Key builders
    // ─────────────────────────────────────────────────────────────────────────

    private static String buildPk(String orgId) {
        return "ORG#" + orgId;
    }

    private static String buildSessionSk(String teamId, String projectId,
                                          long tsMs, String sessionId) {
        // Zero-pad to 20 digits for correct lexicographic sort (newest = largest number)
        return String.format("TEAM#%s#PROJECT#%s#SESSION#%020d#%s",
                teamId, projectId, tsMs, sessionId);
    }

    private static String buildSessionSkPrefix(String teamId, String projectId) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#SESSION#";
    }

    private static String buildTaskSk(String teamId, String projectId, String taskId) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#TASK#" + taskId;
    }

    private static String buildTaskSkPrefix(String teamId, String projectId) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#TASK#";
    }

    private static String buildKnowledgeSk(String teamId, String projectId,
                                            String entryId) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#KNOWLEDGE#" + entryId;
    }

    private static String buildKnowledgeSkPrefix(String teamId, String projectId) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#KNOWLEDGE#";
    }

    private static String buildProjectMetadataSk(String teamId, String projectId) {
        return "TEAM#" + teamId + "#PROJECT#" + projectId + "#METADATA";
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Mappers
    // ─────────────────────────────────────────────────────────────────────────

    private SessionDetail mapToSessionDetail(Map<String, AttributeValue> item) {
        SessionDetail d = new SessionDetail();
        d.setTeamId(item.get("team_id").s());
        d.setProjectId(item.get("project_id").s());
        d.setSessionId(item.get("session_id").s());
        d.setTimestamp(item.get("timestamp").s());
        d.setSizeKb(Double.parseDouble(item.get("size_kb").s()));
        d.setDeleted(isSoftDeleted(item));
        d.setChatHistory(decompress(item.get("chat_history").s()));
        return d;
    }

    private SessionSummary mapToSessionSummary(Map<String, AttributeValue> item) {
        return new SessionSummary(
                item.get("session_id").s(),
                Double.parseDouble(item.get("size_kb").s()),
                item.get("timestamp").s(),
                isSoftDeleted(item)
        );
    }

    private TaskResponse mapToTaskResponse(Map<String, AttributeValue> item) {
        TaskResponse t = new TaskResponse();
        t.setTaskId(item.get("task_id").s());
        t.setTeamId(item.get("team_id").s());
        t.setProjectId(item.get("project_id").s());
        t.setUserPrompt(item.get("user_prompt").s());
        t.setStatus(TaskStatus.fromValue(item.get("status").s()));
        t.setCreatedAt(item.get("created_at").s());
        t.setUpdatedAt(item.get("updated_at").s());
        if (item.containsKey("jira_key"))   t.setJiraKey(item.get("jira_key").s());
        if (item.containsKey("session_id")) t.setSessionId(item.get("session_id").s());
        if (item.containsKey("output")) {
            try {
                t.setOutput(objectMapper.readValue(item.get("output").s(),
                        new TypeReference<Map<String, Object>>() {}));
            } catch (Exception e) {
                log.warn("Could not deserialize task output: {}", e.getMessage());
            }
        }
        if (item.containsKey("error")) t.setError(item.get("error").s());
        return t;
    }

    private KnowledgeEntry mapToKnowledgeEntry(Map<String, AttributeValue> item) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.setEntryId(item.get("entry_id").s());
        e.setTitle(item.get("title").s());
        e.setContent(item.get("content").s());
        e.setCreatedBy(item.containsKey("created_by") ? item.get("created_by").s() : "user");
        e.setCreatedAt(item.get("created_at").s());
        e.setUpdatedAt(item.get("updated_at").s());
        if (item.containsKey("tags")) {
            try {
                e.setTags(objectMapper.readValue(item.get("tags").s(),
                        new TypeReference<List<String>>() {}));
            } catch (Exception ex) {
                e.setTags(Collections.emptyList());
            }
        } else {
            e.setTags(Collections.emptyList());
        }
        return e;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Pagination
    // ─────────────────────────────────────────────────────────────────────────

    private String serializeCursor(Map<String, AttributeValue> lastKey) {
        try {
            Map<String, String> simple = lastKey.entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey,
                                              e -> e.getValue().s()));
            return Base64.getEncoder().encodeToString(
                    objectMapper.writeValueAsBytes(simple));
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize pagination cursor", e);
        }
    }

    private Map<String, AttributeValue> deserializeCursor(String cursor) {
        try {
            byte[] json = Base64.getDecoder().decode(cursor);
            Map<String, String> simple = objectMapper.readValue(json,
                    new TypeReference<Map<String, String>>() {});
            return simple.entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, e -> av(e.getValue())));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid pagination cursor");
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Compression
    // ─────────────────────────────────────────────────────────────────────────

    private byte[] compress(String json) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            GZIPOutputStream gzip = new GZIPOutputStream(baos) {{
                def.setLevel(Deflater.BEST_COMPRESSION);
            }};
            gzip.write(json.getBytes(StandardCharsets.UTF_8));
            gzip.close();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("Compression failed", e);
        }
    }

    private List<ChatMessage> decompress(String base64Compressed) {
        try {
            byte[] bytes = Base64.getDecoder().decode(base64Compressed);
            GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(bytes));
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int len;
            while ((len = gzip.read(buf)) != -1) baos.write(buf, 0, len);
            gzip.close();
            return objectMapper.readValue(baos.toString(StandardCharsets.UTF_8),
                    new TypeReference<List<ChatMessage>>() {});
        } catch (IOException e) {
            throw new RuntimeException("Decompression failed", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Misc helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void validateSize(double sizeKb, String sessionId, String teamId) {
        if (sizeKb > props.getMaxSizeKb()) {
            throw new PayloadTooLargeException(
                    String.format("Payload %.2f KB exceeds limit %d KB",
                            sizeKb, props.getMaxSizeKb()));
        }
        if (sizeKb > props.getBufferSizeKb()) {
            log.warn("Payload {:.2f} KB approaches limit session={} team={}",
                    sizeKb, sessionId, teamId);
        }
    }

    private static boolean isSoftDeleted(Map<String, AttributeValue> item) {
        AttributeValue da = item.get("deleted_at");
        return da != null && da.s() != null && !da.s().isBlank();
    }

    private static void sanitize(String value, String name) {
        if (value == null || !ID_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    String.format("Invalid %s: '%s'. Must match ^[a-zA-Z0-9_-]{1,64}$",
                            name, value));
        }
    }

    private static AttributeValue av(String s) {
        return AttributeValue.fromS(s);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String extractUserPrompt(List<ChatMessage> chatHistory) {
        if (chatHistory == null || chatHistory.isEmpty()) return "";
        return chatHistory.stream()
                .filter(m -> "user".equals(m.getRole()))
                .reduce((a, b) -> b)
                .map(ChatMessage::getContent)
                .orElse("");
    }
}
