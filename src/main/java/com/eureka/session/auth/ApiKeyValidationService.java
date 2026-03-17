package com.eureka.session.auth;

import com.eureka.session.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Validates {@code euk_live_*} API keys issued by the Eureka portal.
 *
 * <p>Flow:</p>
 * <ol>
 *   <li>SHA-256 hash the incoming plain-text key.</li>
 *   <li>Query the {@code EurekaApiKeys} table directly by {@code key_hash} (PK).</li>
 *   <li>Reject if not found, if revoked, if expired, or if missing required fields.</li>
 *   <li>Fire-and-forget update of {@code last_used_at}.</li>
 *   <li>Return an {@link ApiKeyContext} with org/team/user/userType identifiers.</li>
 * </ol>
 */
@Service
public class ApiKeyValidationService {

    private static final Logger log            = LoggerFactory.getLogger("eureka.auth");
    private static final String API_KEY_PREFIX = "euk_live_";
    private static final String SK_CONSTANT    = "#KEY";

    private final DynamoDbClient dynamo;
    private final AppProperties  props;

    public ApiKeyValidationService(DynamoDbClient dynamo, AppProperties props) {
        this.dynamo = dynamo;
        this.props  = props;
    }

    /** Returns true if the raw token looks like a Eureka API key. */
    public static boolean isApiKey(String rawToken) {
        return rawToken != null && rawToken.startsWith(API_KEY_PREFIX);
    }

    /**
     * Validates the key and returns its associated context.
     *
     * @param plainKey raw key value (the full {@code euk_live_...} string)
     * @return non-empty Optional on success; empty if unknown, revoked, expired, or malformed
     */
    public Optional<ApiKeyContext> validate(String plainKey) {
        String hash = sha256Hex(plainKey);

        // Direct PK lookup — O(1), no GSI needed since key_hash is the table PK
        GetItemResponse resp;
        try {
            resp = dynamo.getItem(GetItemRequest.builder()
                    .tableName(props.getApiKeysTableName())
                    .key(Map.of(
                            "key_hash", AttributeValue.fromS(hash),
                            "sk",       AttributeValue.fromS(SK_CONSTANT)
                    ))
                    .consistentRead(true)
                    .build());
        } catch (DynamoDbException ex) {
            log.error("APIKEY_LOOKUP_ERROR reason={}", ex.getMessage());
            return Optional.empty();
        }

        if (!resp.hasItem()) {
            return Optional.empty();
        }

        Map<String, AttributeValue> item = resp.item();

        // Reject revoked keys
        AttributeValue revokedAttr = item.get("revoked");
        if (revokedAttr != null && Boolean.TRUE.equals(revokedAttr.bool())) {
            log.warn("APIKEY_REVOKED hash_prefix={}", hash.substring(0, 8));
            return Optional.empty();
        }

        // Reject expired keys
        String expiresAt = strAttr(item, "expires_at");
        if (expiresAt != null) {
            try {
                if (Instant.parse(expiresAt).isBefore(Instant.now())) {
                    log.warn("APIKEY_EXPIRED hash_prefix={} expired_at={}", hash.substring(0, 8), expiresAt);
                    return Optional.empty();
                }
            } catch (Exception e) {
                log.warn("APIKEY_INVALID_EXPIRY hash_prefix={}", hash.substring(0, 8));
                return Optional.empty();
            }
        }

        String userId    = strAttr(item, "user_id");
        String orgId     = strAttr(item, "org_id");
        String teamId    = strAttr(item, "team_id");
        String projectId = strAttr(item, "project_id");
        String userType  = strAttr(item, "user_type");

        if (userId == null || orgId == null) {
            log.warn("APIKEY_MISSING_FIELDS hash_prefix={}", hash.substring(0, 8));
            return Optional.empty();
        }

        // Best-effort last_used_at update — fire and forget
        touchLastUsed(hash);

        return Optional.of(new ApiKeyContext(
                userId,
                orgId,
                teamId != null ? teamId : orgId,
                projectId,
                userType != null ? userType : "b2c"
        ));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private void touchLastUsed(String keyHash) {
        try {
            dynamo.updateItem(UpdateItemRequest.builder()
                    .tableName(props.getApiKeysTableName())
                    .key(Map.of(
                            "key_hash", AttributeValue.fromS(keyHash),
                            "sk",       AttributeValue.fromS(SK_CONSTANT)
                    ))
                    .updateExpression("SET last_used_at = :now")
                    .expressionAttributeValues(Map.of(
                            ":now", AttributeValue.fromS(Instant.now().toString())
                    ))
                    .build());
        } catch (DynamoDbException ex) {
            log.debug("APIKEY_TOUCH_FAILED reason={}", ex.getMessage());
        }
    }

    private static String strAttr(Map<String, AttributeValue> item, String key) {
        AttributeValue v = item.get(key);
        if (v == null || v.s() == null || v.s().isBlank()) return null;
        return v.s();
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
