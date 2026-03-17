package com.eureka.session.service;

import com.eureka.session.config.AppProperties;
import com.eureka.session.model.response.SessionSearchResponse;
import com.eureka.session.model.response.SessionSearchResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.apache.http.util.EntityUtils;
import org.opensearch.client.Request;
import org.opensearch.client.Response;
import org.opensearch.client.ResponseException;
import org.opensearch.client.RestClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * OpenSearch service — index/search/delete session documents.
 *
 * Search index (OPENSEARCH_SEARCH_INDEX, default "eurekasessions"):
 *   DynamoDB-mirrored index. TASK# items carry user_prompt as plain text.
 *   We filter sk.keyword to "TASK#*" to match only real task submissions.
 *
 * Write index (OPENSEARCH_WRITE_INDEX, default "eureka-sessions"):
 *   Purpose-built index we upsert session-level summaries into on every
 *   DynamoDB write. Falls back to this index if search index returns nothing.
 */
@Service
public class OpenSearchService {

    private static final Logger log = LoggerFactory.getLogger("eureka.opensearch");

    private final RestClient restClient;
    private final AppProperties props;
    private final ObjectMapper objectMapper;

    public OpenSearchService(RestClient restClient, AppProperties props, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.props = props;
        this.objectMapper = objectMapper;
    }

    // ─────────────────────────────────────────────────────────────────
    // Startup: create write index if it doesn't exist
    // ─────────────────────────────────────────────────────────────────

    @PostConstruct
    public void ensureIndex() {
        String indexName = props.getOpensearchWriteIndex();
        try {
            try {
                restClient.performRequest(new Request("HEAD", "/" + indexName));
                log.debug("opensearch_write_index_exists index={}", indexName);
                return;
            } catch (ResponseException e) {
                if (e.getResponse().getStatusLine().getStatusCode() != 404) {
                    throw e;
                }
                // 404 — index doesn't exist, create it
            }

            Request createReq = new Request("PUT", "/" + indexName);
            createReq.setJsonEntity(buildIndexMapping());
            restClient.performRequest(createReq);
            log.info("opensearch_write_index_created index={}", indexName);
        } catch (Exception e) {
            log.warn("opensearch_ensure_index_failed error={}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Index a session document (fire-and-forget safe)
    // ─────────────────────────────────────────────────────────────────

    public void indexSession(String sessionId, String orgId, String teamId, String projectId,
                              String userPrompt, String summary, List<String> files,
                              String timestamp) {
        try {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("session_id", sessionId);
            doc.put("org_id",     orgId);      // mandatory: first filter in every OpenSearch query
            doc.put("team_id",    teamId);
            doc.put("project_id", projectId);
            doc.put("user_prompt", userPrompt);
            doc.put("chat_history_summary", summary);
            doc.put("files_changed", files);
            doc.put("timestamp", timestamp);

            Request req = new Request("PUT",
                    "/" + props.getOpensearchWriteIndex() + "/_doc/" + sessionId);
            req.setJsonEntity(objectMapper.writeValueAsString(doc));
            restClient.performRequest(req);
            log.debug("opensearch_indexed session_id={} index={}", sessionId, props.getOpensearchWriteIndex());
        } catch (Exception e) {
            log.warn("opensearch_index_failed session_id={} error={}", sessionId, e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // BM25 search — searches SEARCH_INDEX first, falls back to WRITE_INDEX
    // ─────────────────────────────────────────────────────────────────

    public SessionSearchResponse searchSessions(String orgId, String teamId, String projectId,
                                                  String query, int limit) {
        // org_id is the first filter in both index searches — cross-org results are impossible.
        List<SessionSearchResult> results = doSearch(
                props.getOpensearchWriteIndex(),
                orgId, teamId, projectId, query, limit,
                null,
                "user_prompt", "session_id", "timestamp"
        );

        if (results.isEmpty()) {
            results = doSearch(
                    props.getOpensearchSearchIndex(),
                    orgId, teamId, projectId, query, limit,
                    null,
                    "user_prompt", "session_id", "created_at"
            );
        }

        return new SessionSearchResponse(results);
    }

    // ─────────────────────────────────────────────────────────────────
    // Delete a session document from the write index
    // ─────────────────────────────────────────────────────────────────

    /** Mark a session as deleted in the write index (sets deleted_at so queries exclude it). */
    public void markDeleted(String sessionId) {
        try {
            // Soft-mark in OpenSearch — update deleted_at so the filter in every query excludes it.
            // We do not hard-delete so the document remains in the audit trail.
            String updateBody = "{\"doc\":{\"deleted_at\":\"deleted\"}}";
            Request req = new Request("POST",
                    "/" + props.getOpensearchWriteIndex() + "/_update/" + sessionId);
            req.setJsonEntity(updateBody);
            restClient.performRequest(req);
            log.debug("opensearch_marked_deleted session_id={}", sessionId);
        } catch (Exception e) {
            log.warn("opensearch_mark_deleted_failed session_id={} error={}", sessionId, e.getMessage());
        }
    }

    /** @deprecated Use {@link #markDeleted(String)} */
    @Deprecated
    public void deleteSessionIndex(String sessionId) {
        markDeleted(sessionId);
    }

    // ─────────────────────────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private List<SessionSearchResult> doSearch(String index, String orgId, String teamId,
                                                String projectId, String query, int limit,
                                                String skPrefix, String promptField,
                                                String sessionIdField, String timestampField) {
        try {
            Request req = new Request("GET", "/" + index + "/_search");
            req.setJsonEntity(buildSearchQuery(query, orgId, teamId, projectId, limit, skPrefix, promptField));

            Response response = restClient.performRequest(req);
            String body = EntityUtils.toString(response.getEntity());
            Map<String, Object> result = objectMapper.readValue(body, new TypeReference<>() {});

            Map<String, Object> hitsWrapper = (Map<String, Object>) result.get("hits");
            List<Map<String, Object>> hits = (List<Map<String, Object>>) hitsWrapper.get("hits");

            List<SessionSearchResult> results = new ArrayList<>();
            Set<String> seen = new HashSet<>();

            for (Map<String, Object> hit : hits) {
                Map<String, Object> src = (Map<String, Object>) hit.get("_source");
                // KNOWLEDGE# items in the DynamoDB mirror use entry_id instead of session_id
                Object sidObj = src.get(sessionIdField);
                if (sidObj == null) sidObj = src.get("entry_id");
                if (sidObj == null) continue;
                String sid = sidObj.toString();
                if (seen.contains(sid)) continue;
                seen.add(sid);

                double score = hit.get("_score") != null
                        ? ((Number) hit.get("_score")).doubleValue()
                        : 0.0;

                // For KNOWLEDGE# items, user_prompt is absent — fall back to content field
                String prompt = "";
                Object promptObj = src.get(promptField);
                if (promptObj == null || promptObj.toString().isBlank()) {
                    promptObj = src.get("content");
                }
                if (promptObj != null) {
                    String full = promptObj.toString();
                    prompt = full.substring(0, Math.min(500, full.length()));
                }

                List<String> filesChanged = new ArrayList<>();
                Object fc = src.get("files_changed");
                if (fc instanceof List) {
                    ((List<?>) fc).forEach(f -> filesChanged.add(f.toString()));
                }

                String ts = src.get(timestampField) != null ? src.get(timestampField).toString() : "";

                results.add(new SessionSearchResult(sid, score, prompt, filesChanged, ts));
            }

            log.debug("opensearch_search index={} hits={}", index, results.size());
            return results;
        } catch (Exception e) {
            log.warn("opensearch_search_failed index={} error={}", index, e.getMessage());
            return Collections.emptyList();
        }
    }

    private String buildIndexMapping() throws Exception {
        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("settings", Map.of("number_of_shards", 1, "number_of_replicas", 0));
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("session_id",           Map.of("type", "keyword"));
        properties.put("org_id",              Map.of("type", "keyword"));   // isolation filter — always first
        properties.put("team_id",             Map.of("type", "keyword"));
        properties.put("project_id",          Map.of("type", "keyword"));
        properties.put("deleted_at",          Map.of("type", "keyword"));   // absent = active, "deleted" = soft-deleted
        properties.put("user_prompt",          Map.of("type", "text", "analyzer", "english"));
        properties.put("chat_history_summary", Map.of("type", "text", "analyzer", "english"));
        properties.put("files_changed",        Map.of("type", "keyword"));
        properties.put("timestamp",            Map.of("type", "date"));
        mapping.put("mappings", Map.of("properties", properties));
        return objectMapper.writeValueAsString(mapping);
    }

    private String buildSearchQuery(String query, String orgId, String teamId, String projectId,
                                     int limit, String skPrefix, String promptField) throws Exception {
        List<Map<String, Object>> filters = new ArrayList<>();
        // org_id MUST be first — non-negotiable isolation layer
        filters.add(Map.of("term", Map.of("org_id",            orgId)));
        filters.add(Map.of("term", Map.of("team_id.keyword",   teamId)));
        filters.add(Map.of("term", Map.of("project_id.keyword", projectId)));
        if (skPrefix != null) {
            filters.add(Map.of("prefix", Map.of("sk.keyword", skPrefix)));
        }

        Map<String, Object> multiMatch = new LinkedHashMap<>();
        multiMatch.put("query", query);
        // lenient=true silently ignores missing fields, so extra fields are safe.
        // content/title cover KNOWLEDGE# items in the DynamoDB mirror index.
        multiMatch.put("fields", List.of(promptField + "^2", "chat_history_summary", "content", "title"));
        multiMatch.put("type", "best_fields");
        multiMatch.put("lenient", true);

        Map<String, Object> searchBody = new LinkedHashMap<>();
        searchBody.put("size", limit);
        searchBody.put("query", Map.of(
                "bool", Map.of(
                        "must",   Map.of("multi_match", multiMatch),
                        "filter", filters
                )
        ));

        return objectMapper.writeValueAsString(searchBody);
    }
}
