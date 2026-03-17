package com.eureka.session.service;

import com.eureka.session.config.AppProperties;
import com.eureka.session.model.response.UsageSummaryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.HashMap;
import java.util.stream.Collectors;

/**
 * Tracks API usage for billing and dashboard purposes.
 *
 * <p><b>Write path</b> — called after every successful authenticated request:</p>
 * <ol>
 *   <li>Always writes to {@code USER#{userId}} / {@code PERIOD#{month}}</li>
 *   <li>If B2B, also writes to {@code TEAM#{teamId}} / {@code PERIOD#{month}}</li>
 *   <li>If B2B, also writes to {@code ORG#{orgId}}  / {@code PERIOD#{month}}</li>
 * </ol>
 * All writes use DynamoDB {@code ADD} — atomic, no read-before-write, safe under concurrency.
 *
 * <p><b>Read path</b> — O(1) or O(months) queries, never scans:</p>
 * <ul>
 *   <li>User's own:  GET by pk=USER#{userId} + sk prefix PERIOD#</li>
 *   <li>Team view:   GSI2 TeamUsageIndex — pk=team_id</li>
 *   <li>Org view:    GSI1 OrgUsageIndex  — pk=org_id</li>
 * </ul>
 */
@Service
public class UsageService {

    private static final Logger log = LoggerFactory.getLogger("eureka.usage");
    private static final DateTimeFormatter PERIOD_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final DynamoDbClient dynamo;
    private final AppProperties  props;

    public UsageService(DynamoDbClient dynamo, AppProperties props) {
        this.dynamo = dynamo;
        this.props  = props;
    }

    // ── Write path ────────────────────────────────────────────────────────────

    /**
     * Records one API call. Called asynchronously from the interceptor — never blocks the request.
     *
     * @param userId    the authenticated user's ID
     * @param orgId     organization ID
     * @param teamId    team ID
     * @param userType  "b2c" or "b2b"
     * @param eventType what kind of action: "api_call", "session_create", "knowledge_write", "search"
     */
    @Async
    public void record(String userId, String orgId, String teamId, String userType, String eventType) {
        String period = currentPeriod();
        try {
            // Always track at user level
            increment("USER#" + userId, period, orgId, teamId, userType, eventType);

            // B2B: also track at team and org level for rollup dashboards
            if ("b2b".equals(userType)) {
                if (teamId != null && !teamId.equals(orgId)) {
                    increment("TEAM#" + teamId, period, orgId, teamId, userType, eventType);
                }
                increment("ORG#" + orgId, period, orgId, teamId, userType, eventType);
            }
        } catch (Exception ex) {
            // Non-fatal — usage tracking must never fail a real request
            log.warn("USAGE_RECORD_FAILED user={} reason={}", userId, ex.getMessage());
        }
    }

    private void increment(String pk, String period, String orgId, String teamId,
                           String userType, String eventType) {
        String counterAttr = toCounterAttr(eventType);

        Map<String, AttributeValue> key = Map.of(
                "pk", av(pk),
                "sk", av("PERIOD#" + period)
        );

        // For generic api_call events counterAttr == "api_calls" — only write it once.
        // For specific events (session_create, etc.) add both api_calls and the typed counter.
        String addClause = counterAttr.equals("api_calls")
                ? "ADD api_calls :one"
                : "ADD api_calls :one, " + counterAttr + " :one";

        // team_id and org_id are GSI keys — DynamoDB rejects empty strings as GSI key values.
        // Build the SET clause and expression values map only for non-blank attributes.
        boolean hasTeam = teamId != null && !teamId.isBlank();
        boolean hasOrg  = orgId  != null && !orgId.isBlank();

        StringBuilder setClause = new StringBuilder("SET ");
        if (hasOrg)  setClause.append("org_id = if_not_exists(org_id, :org), ");
        if (hasTeam) setClause.append("team_id = if_not_exists(team_id, :team), ");
        setClause.append("user_type = if_not_exists(user_type, :utype), ");
        setClause.append("period = if_not_exists(period, :period), ");
        setClause.append("last_updated = :now ");

        Map<String, AttributeValue> exprValues = new HashMap<>();
        if (hasOrg)  exprValues.put(":org",    av(orgId));
        if (hasTeam) exprValues.put(":team",   av(teamId));
        exprValues.put(":utype",  av(userType != null ? userType : "b2c"));
        exprValues.put(":period", av(period));
        exprValues.put(":now",    av(Instant.now().toString()));
        exprValues.put(":one",    AttributeValue.fromN("1"));

        dynamo.updateItem(UpdateItemRequest.builder()
                .tableName(props.getUsageTableName())
                .key(key)
                .updateExpression(setClause + addClause)
                .expressionAttributeValues(exprValues)
                .build());
    }

    private static String toCounterAttr(String eventType) {
        return switch (eventType) {
            case "session_create"   -> "sessions_created";
            case "knowledge_write"  -> "knowledge_writes";
            case "search"           -> "searches";
            default                 -> "api_calls";  // fallback — api_calls also gets +1 via ADD above
        };
    }

    // ── Read path ─────────────────────────────────────────────────────────────

    /** User's own usage for a given month (or current month if period is null). */
    public UsageSummaryResponse getUserUsage(String userId, String period) {
        String p = period != null ? period : currentPeriod();
        Map<String, AttributeValue> item = getItem("USER#" + userId, "PERIOD#" + p);
        return toSummary(item, "user", userId, p);
    }

    /** User's usage across multiple months (most recent first). */
    public List<UsageSummaryResponse> getUserUsageHistory(String userId, int months) {
        List<Map<String, AttributeValue>> items = queryByPk("USER#" + userId, months);
        return items.stream().map(i -> toSummary(i, "user", userId, str(i, "period"))).toList();
    }

    /** Team-level usage for B2B (manager view). */
    public UsageSummaryResponse getTeamUsage(String teamId, String period) {
        String p = period != null ? period : currentPeriod();
        List<Map<String, AttributeValue>> items = queryByGsi(
                "TeamUsageIndex", "team_id", teamId, p);
        if (items.isEmpty()) return emptyTeamSummary(teamId, p);
        return toSummary(items.get(0), "team", teamId, p);
    }

    /** All teams in org for a period (org admin view). */
    public List<UsageSummaryResponse> getOrgUsage(String orgId, String period) {
        String p = period != null ? period : currentPeriod();
        List<Map<String, AttributeValue>> items = queryByGsi(
                "OrgUsageIndex", "org_id", orgId, p);
        return items.stream().map(i -> {
            String pk = str(i, "pk");
            String entityId = pk != null ? pk.replaceFirst("^(USER|TEAM|ORG)#", "") : orgId;
            String entityType = pk != null && pk.startsWith("TEAM#") ? "team"
                    : pk != null && pk.startsWith("ORG#") ? "org" : "user";
            return toSummary(i, entityType, entityId, p);
        }).toList();
    }

    /** Month-by-month org breakdown (for billing history). */
    public List<UsageSummaryResponse> getOrgUsageHistory(String orgId, int months) {
        // Query OrgUsageIndex for the ORG# record across months
        List<Map<String, AttributeValue>> items = queryByPk("ORG#" + orgId, months);
        return items.stream().map(i -> toSummary(i, "org", orgId, str(i, "period"))).toList();
    }

    // ── DynamoDB helpers ──────────────────────────────────────────────────────

    private Map<String, AttributeValue> getItem(String pk, String sk) {
        GetItemResponse resp = dynamo.getItem(GetItemRequest.builder()
                .tableName(props.getUsageTableName())
                .key(Map.of("pk", av(pk), "sk", av(sk)))
                .build());
        return resp.hasItem() ? resp.item() : Map.of();
    }

    private List<Map<String, AttributeValue>> queryByPk(String pk, int limit) {
        QueryResponse resp = dynamo.query(QueryRequest.builder()
                .tableName(props.getUsageTableName())
                .keyConditionExpression("pk = :pk AND begins_with(sk, :prefix)")
                .expressionAttributeValues(Map.of(
                        ":pk",     av(pk),
                        ":prefix", av("PERIOD#")
                ))
                .scanIndexForward(false)  // newest first
                .limit(Math.min(limit, 24))
                .build());
        return resp.items();
    }

    private List<Map<String, AttributeValue>> queryByGsi(String indexName,
                                                          String hashKeyName,
                                                          String hashKeyValue,
                                                          String period) {
        QueryResponse resp = dynamo.query(QueryRequest.builder()
                .tableName(props.getUsageTableName())
                .indexName(indexName)
                .keyConditionExpression(hashKeyName + " = :hk AND #p = :period")
                .expressionAttributeNames(Map.of("#p", "period"))
                .expressionAttributeValues(Map.of(
                        ":hk",     av(hashKeyValue),
                        ":period", av(period)
                ))
                .build());
        return resp.items();
    }

    // ── Model mapping ─────────────────────────────────────────────────────────

    private static UsageSummaryResponse toSummary(Map<String, AttributeValue> item,
                                                   String entityType,
                                                   String entityId,
                                                   String period) {
        return new UsageSummaryResponse(
                entityType,
                entityId,
                str(item, "org_id"),
                str(item, "team_id"),
                str(item, "user_type"),
                period,
                num(item, "api_calls"),
                num(item, "sessions_created"),
                num(item, "knowledge_writes"),
                num(item, "searches"),
                num(item, "tokens_in"),
                num(item, "tokens_out"),
                num(item, "cost_units"),
                str(item, "last_updated")
        );
    }

    private static UsageSummaryResponse emptyTeamSummary(String teamId, String period) {
        return new UsageSummaryResponse("team", teamId, null, teamId, null, period,
                0, 0, 0, 0, 0, 0, 0, null);
    }

    private static String str(Map<String, AttributeValue> item, String key) {
        AttributeValue v = item.get(key);
        return (v != null && v.s() != null) ? v.s() : null;
    }

    private static long num(Map<String, AttributeValue> item, String key) {
        AttributeValue v = item.get(key);
        if (v == null || v.n() == null) return 0L;
        try { return Long.parseLong(v.n()); } catch (NumberFormatException e) { return 0L; }
    }

    private static AttributeValue av(String s) {
        return AttributeValue.fromS(s);
    }

    private static String currentPeriod() {
        return YearMonth.now(ZoneOffset.UTC).format(PERIOD_FMT);
    }
}
