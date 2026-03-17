package com.eureka.session.service;

import com.eureka.session.config.AppProperties;
import com.eureka.session.exception.ResourceNotFoundException;
import com.eureka.session.model.request.CreateApiKeyRequest;
import com.eureka.session.model.response.ApiKeyListResponse;
import com.eureka.session.model.response.ApiKeyResponse;
import com.eureka.session.model.response.CreatedApiKeyResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * CRUD operations for Eureka API keys (B2C and B2B).
 *
 * <p>Keys are stored in the {@code EurekaApiKeys} DynamoDB table:</p>
 * <pre>
 *   PK  key_hash  = SHA-256(raw_key)   — unique, used for O(1) auth lookup
 *   SK  #KEY      = constant
 *   GSI UserKeysIndex   user_id / created_at  — list a user's keys
 *   GSI OrgKeysIndex    org_id  / created_at  — B2B admin list all org keys
 * </pre>
 *
 * <p>The plain-text key is generated once, never stored, and returned in
 * {@link CreatedApiKeyResponse} only at creation time.</p>
 */
@Service
public class ApiKeyService {

    private static final Logger       log         = LoggerFactory.getLogger("eureka.apikeys");
    private static final String       KEY_PREFIX  = "euk_live_";
    private static final SecureRandom RNG         = new SecureRandom();
    private static final long         EXPIRY_DAYS = 90;
    private static final String       SK_CONSTANT = "#KEY";

    private final DynamoDbClient dynamo;
    private final AppProperties  props;

    public ApiKeyService(DynamoDbClient dynamo, AppProperties props) {
        this.dynamo = dynamo;
        this.props  = props;
    }

    // ── Create ────────────────────────────────────────────────────────────────

    /**
     * Creates a new API key.
     *
     * @param orgId    organization ID (from JWT claim or user's own ID for B2C)
     * @param rawSub   raw Auth0 subject claim of the requesting user
     * @param teamId   team ID (defaults to orgId for B2C)
     * @param userType "b2c" or "b2b"
     * @param req      key creation request (name, optional project scope)
     */
    public CreatedApiKeyResponse create(String orgId,
                                        String rawSub,
                                        String teamId,
                                        String userType,
                                        CreateApiKeyRequest req) {
        String  userId    = sanitizeSub(rawSub);
        String  keyId     = UUID.randomUUID().toString();
        String  plainKey  = generatePlainKey();
        String  keyHash   = sha256Hex(plainKey);
        String  keyPrefix = plainKey.substring(0, 12);
        Instant now       = Instant.now();
        Instant expiresAt = now.plus(EXPIRY_DAYS, ChronoUnit.DAYS);

        Map<String, AttributeValue> item = new LinkedHashMap<>();
        // Primary key — hash is the natural partition key; #KEY is the constant SK
        item.put("key_hash",    av(keyHash));
        item.put("sk",          av(SK_CONSTANT));
        // Key metadata
        item.put("key_id",      av(keyId));
        item.put("key_prefix",  av(keyPrefix));
        item.put("name",        av(req.getName()));
        // Identity
        item.put("user_id",     av(userId));
        item.put("org_id",      av(orgId));
        item.put("team_id",     av(teamId != null ? teamId : orgId));
        item.put("user_type",   av(userType != null ? userType : "b2c"));
        // Lifecycle
        item.put("created_at",  av(now.toString()));
        item.put("expires_at",  av(expiresAt.toString()));
        item.put("ttl",         AttributeValue.fromN(String.valueOf(expiresAt.getEpochSecond())));
        item.put("revoked",     AttributeValue.fromBool(false));

        if (req.getProjectId() != null && !req.getProjectId().isBlank()) {
            item.put("project_id", av(req.getProjectId()));
        }

        dynamo.putItem(PutItemRequest.builder()
                .tableName(props.getApiKeysTableName())
                .item(item)
                .build());

        log.info("APIKEY_CREATED org={} user={} user_type={} key_id={} expires_at={}",
                orgId, userId, userType, keyId, expiresAt);

        return new CreatedApiKeyResponse(
                keyId,
                keyPrefix,
                req.getName(),
                req.getProjectId(),
                now.toString(),
                expiresAt.toString(),
                plainKey
        );
    }

    // ── List (user's own keys) ─────────────────────────────────────────────────

    public ApiKeyListResponse list(String rawSub) {
        String userId = sanitizeSub(rawSub);

        QueryResponse result = dynamo.query(QueryRequest.builder()
                .tableName(props.getApiKeysTableName())
                .indexName("UserKeysIndex")
                .keyConditionExpression("user_id = :uid")
                .filterExpression(
                        "revoked = :f AND " +
                        "(attribute_not_exists(expires_at) OR expires_at > :now)")
                .expressionAttributeValues(Map.of(
                        ":uid", av(userId),
                        ":f",   AttributeValue.fromBool(false),
                        ":now", av(Instant.now().toString())
                ))
                .build());

        List<ApiKeyResponse> keys = result.items().stream()
                .map(ApiKeyService::toApiKeyResponse)
                .toList();

        return new ApiKeyListResponse(keys);
    }

    // ── List (org-level — B2B admin) ──────────────────────────────────────────

    public ApiKeyListResponse listByOrg(String orgId) {
        QueryResponse result = dynamo.query(QueryRequest.builder()
                .tableName(props.getApiKeysTableName())
                .indexName("OrgKeysIndex")
                .keyConditionExpression("org_id = :oid")
                .filterExpression("revoked = :f")
                .expressionAttributeValues(Map.of(
                        ":oid", av(orgId),
                        ":f",   AttributeValue.fromBool(false)
                ))
                .build());

        List<ApiKeyResponse> keys = result.items().stream()
                .map(ApiKeyService::toApiKeyResponse)
                .toList();

        return new ApiKeyListResponse(keys);
    }

    // ── Revoke ────────────────────────────────────────────────────────────────

    public void revoke(String rawSub, String keyId) {
        String userId = sanitizeSub(rawSub);

        // Find the key via UserKeysIndex to get key_hash (the PK)
        QueryResponse found = dynamo.query(QueryRequest.builder()
                .tableName(props.getApiKeysTableName())
                .indexName("UserKeysIndex")
                .keyConditionExpression("user_id = :uid")
                .filterExpression("key_id = :kid")
                .expressionAttributeValues(Map.of(
                        ":uid", av(userId),
                        ":kid", av(keyId)
                ))
                .limit(1)
                .build());

        if (found.items().isEmpty()) {
            throw new ResourceNotFoundException("API key not found: " + keyId);
        }

        Map<String, AttributeValue> item = found.items().get(0);
        AttributeValue keyHash = item.get("key_hash");

        dynamo.updateItem(UpdateItemRequest.builder()
                .tableName(props.getApiKeysTableName())
                .key(Map.of("key_hash", keyHash, "sk", av(SK_CONSTANT)))
                .updateExpression("SET revoked = :t, revoked_at = :now")
                .expressionAttributeValues(Map.of(
                        ":t",   AttributeValue.fromBool(true),
                        ":now", av(Instant.now().toString())
                ))
                .build());

        log.info("APIKEY_REVOKED key_id={} user={}", keyId, userId);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static ApiKeyResponse toApiKeyResponse(Map<String, AttributeValue> item) {
        return new ApiKeyResponse(
                str(item, "key_id"),
                str(item, "key_prefix"),
                str(item, "name"),
                str(item, "project_id"),
                str(item, "created_at"),
                str(item, "last_used_at"),
                str(item, "expires_at"),
                boolAttr(item, "revoked")
        );
    }

    private static String str(Map<String, AttributeValue> item, String key) {
        AttributeValue v = item.get(key);
        return (v != null && v.s() != null) ? v.s() : null;
    }

    private static boolean boolAttr(Map<String, AttributeValue> item, String key) {
        AttributeValue v = item.get(key);
        return v != null && Boolean.TRUE.equals(v.bool());
    }

    private static AttributeValue av(String s) {
        return AttributeValue.fromS(s);
    }

    /** Sanitise Auth0 sub for use as a DynamoDB key segment. */
    static String sanitizeSub(String sub) {
        return sub == null ? null : sub.replace("|", "-");
    }

    private static String generatePlainKey() {
        byte[] bytes = new byte[20];
        RNG.nextBytes(bytes);
        return KEY_PREFIX + HexFormat.of().formatHex(bytes);
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
