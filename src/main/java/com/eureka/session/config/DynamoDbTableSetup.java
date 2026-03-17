package com.eureka.session.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.util.List;

/**
 * DynamoDbTableSetup — creates all three Eureka DynamoDB tables on startup if they don't exist.
 *
 * ┌──────────────────────────────────────────────────────────────────────────────┐
 * │  TABLE 1 — Eureka  (main data table)                                        │
 * │  PK  pk  = ORG#{orgId}                                                      │
 * │  SK  sk  = TEAM#{teamId}                                                    │
 * │          | TEAM#{teamId}#PROJECT#{projectId}#METADATA                       │
 * │          | TEAM#{teamId}#PROJECT#{projectId}#SESSION#{ts20}#{sessionId}     │
 * │          | TEAM#{teamId}#PROJECT#{projectId}#KNOWLEDGE#{type}#{entryId}     │
 * │          | TEAM#{teamId}#PROJECT#{projectId}#TASK#{taskId}                  │
 * │          | TEAM#{teamId}#PROJECT#{projectId}#CONTEXT#{contextType}          │
 * │  GSI1  OrgTeamsIndex          gsi1_pk/gsi1_sk   KEYS_ONLY                  │
 * │  GSI2  OrgActiveProjectsIndex gsi2_pk/gsi2_sk   ALL                        │
 * │  GSI3  SessionLookupIndex     session_id/org_id  KEYS_ONLY                 │
 * ├──────────────────────────────────────────────────────────────────────────────┤
 * │  TABLE 2 — EurekaApiKeys  (API keys, B2C + B2B)                            │
 * │  PK  key_hash  = SHA-256(raw_key)   — unique, used for auth lookup          │
 * │  SK  #KEY      = constant                                                   │
 * │  GSI1  UserKeysIndex   user_id / created_at   — list a user's keys         │
 * │  GSI2  OrgKeysIndex    org_id  / created_at   — B2B admin view             │
 * ├──────────────────────────────────────────────────────────────────────────────┤
 * │  TABLE 3 — EurekaUsage  (usage tracking for billing)                       │
 * │  PK  pk     = USER#{userId} | TEAM#{teamId} | ORG#{orgId}                  │
 * │  SK  PERIOD#{YYYY-MM}                                                       │
 * │  GSI1  OrgUsageIndex    org_id  / period   — B2B org billing view          │
 * │  GSI2  TeamUsageIndex   team_id / period   — B2B team breakdown            │
 * └──────────────────────────────────────────────────────────────────────────────┘
 *
 * All tables use PAY_PER_REQUEST billing and TTL on the 'ttl' attribute (Eureka + EurekaApiKeys).
 */
@Component
public class DynamoDbTableSetup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbTableSetup.class);

    private final DynamoDbClient dynamo;
    private final AppProperties  props;

    public DynamoDbTableSetup(DynamoDbClient dynamo, AppProperties props) {
        this.dynamo = dynamo;
        this.props  = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensureMainTable();
        ensureApiKeysTable();
        ensureUsageTable();
    }

    // ── TABLE 1: Eureka (main data) ───────────────────────────────────────────

    private void ensureMainTable() {
        String table = props.getTableName();
        if (tableExists(table)) {
            log.info("DynamoDB table '{}' already exists.", table);
            enableTtl(table);
        } else {
            createMainTable(table);
            enableTtl(table);
        }
    }

    private void createMainTable(String table) {
        log.info("Creating DynamoDB table '{}'…", table);

        dynamo.createTable(CreateTableRequest.builder()
                .tableName(table)
                .billingMode(BillingMode.PAY_PER_REQUEST)

                .attributeDefinitions(
                        // Main table keys
                        attr("pk",         ScalarAttributeType.S),
                        attr("sk",         ScalarAttributeType.S),
                        // GSI1 — OrgTeamsIndex
                        attr("gsi1_pk",    ScalarAttributeType.S),
                        attr("gsi1_sk",    ScalarAttributeType.S),
                        // GSI2 — OrgActiveProjectsIndex
                        attr("gsi2_pk",    ScalarAttributeType.S),
                        attr("gsi2_sk",    ScalarAttributeType.S),
                        // GSI3 — SessionLookupIndex
                        attr("session_id", ScalarAttributeType.S),
                        attr("org_id",     ScalarAttributeType.S)
                )

                .keySchema(
                        key("pk", KeyType.HASH),
                        key("sk", KeyType.RANGE)
                )

                .globalSecondaryIndexes(

                        // GSI1 — list teams per org (sparse: only TEAM items)
                        GlobalSecondaryIndex.builder()
                                .indexName("OrgTeamsIndex")
                                .keySchema(key("gsi1_pk", KeyType.HASH), key("gsi1_sk", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.KEYS_ONLY).build())
                                .build(),

                        // GSI2 — list active projects per org+team (sparse: only PROJECT items)
                        GlobalSecondaryIndex.builder()
                                .indexName("OrgActiveProjectsIndex")
                                .keySchema(key("gsi2_pk", KeyType.HASH), key("gsi2_sk", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                                .build(),

                        // GSI3 — fast session lookup by session_id (sparse: only SESSION items)
                        GlobalSecondaryIndex.builder()
                                .indexName("SessionLookupIndex")
                                .keySchema(key("session_id", KeyType.HASH), key("org_id", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.KEYS_ONLY).build())
                                .build()
                )
                .build());

        dynamo.waiter().waitUntilTableExists(r -> r.tableName(table));
        log.info("Table '{}' is ACTIVE.", table);
    }

    // ── TABLE 2: EurekaApiKeys ────────────────────────────────────────────────

    /**
     * EurekaApiKeys schema:
     *   PK  key_hash  = SHA-256(raw_key)   naturally unique — used for O(1) auth validation
     *   SK  #KEY      = constant singleton  (DynamoDB requires a SK even when PK is unique)
     *
     *   GSI1  UserKeysIndex  user_id / created_at  — list a user's own keys (portal dashboard)
     *   GSI2  OrgKeysIndex   org_id  / created_at  — B2B admin: list all keys in the org
     *
     *   user_type field distinguishes B2C ("b2c") from B2B ("b2b") users.
     *   TTL on 'ttl' attribute — keys auto-expire after 90 days.
     */
    private void ensureApiKeysTable() {
        String table = props.getApiKeysTableName();
        if (tableExists(table)) {
            log.info("DynamoDB table '{}' already exists.", table);
            enableTtl(table);
        } else {
            createApiKeysTable(table);
            enableTtl(table);
        }
    }

    private void createApiKeysTable(String table) {
        log.info("Creating DynamoDB table '{}'…", table);

        dynamo.createTable(CreateTableRequest.builder()
                .tableName(table)
                .billingMode(BillingMode.PAY_PER_REQUEST)

                .attributeDefinitions(
                        attr("key_hash",   ScalarAttributeType.S),  // PK
                        attr("sk",         ScalarAttributeType.S),  // SK (#KEY)
                        attr("user_id",    ScalarAttributeType.S),  // GSI1 hash
                        attr("org_id",     ScalarAttributeType.S),  // GSI2 hash
                        attr("created_at", ScalarAttributeType.S)   // GSI1+GSI2 range
                )

                .keySchema(
                        key("key_hash", KeyType.HASH),
                        key("sk",       KeyType.RANGE)
                )

                .globalSecondaryIndexes(

                        // GSI1 — list a specific user's keys (portal "My API Keys" page)
                        GlobalSecondaryIndex.builder()
                                .indexName("UserKeysIndex")
                                .keySchema(key("user_id", KeyType.HASH), key("created_at", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                                .build(),

                        // GSI2 — list all keys in an org (B2B admin view)
                        GlobalSecondaryIndex.builder()
                                .indexName("OrgKeysIndex")
                                .keySchema(key("org_id", KeyType.HASH), key("created_at", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                                .build()
                )
                .build());

        dynamo.waiter().waitUntilTableExists(r -> r.tableName(table));
        log.info("Table '{}' is ACTIVE.", table);
    }

    // ── TABLE 3: EurekaUsage ──────────────────────────────────────────────────

    /**
     * EurekaUsage schema:
     *   PK  pk        = USER#{userId} | TEAM#{teamId} | ORG#{orgId}
     *   SK  PERIOD#{YYYY-MM}   — one record per entity per calendar month
     *
     *   GSI1  OrgUsageIndex   org_id  / period  — B2B org billing dashboard
     *   GSI2  TeamUsageIndex  team_id / period  — B2B team breakdown
     *
     *   All numeric fields are updated with atomic ADD (DynamoDB UpdateItem).
     *   No TTL — usage history is kept permanently for billing audit.
     *
     *   On every API call UsageService atomically increments:
     *     - USER#{userId}    / PERIOD#{month}   (always — B2C + B2B)
     *     - TEAM#{teamId}    / PERIOD#{month}   (B2B only)
     *     - ORG#{orgId}      / PERIOD#{month}   (B2B only)
     *
     *   Fields: api_calls, sessions_created, knowledge_writes, searches,
     *           tokens_in, tokens_out, cost_units, last_updated
     */
    private void ensureUsageTable() {
        String table = props.getUsageTableName();
        if (tableExists(table)) {
            log.info("DynamoDB table '{}' already exists.", table);
        } else {
            createUsageTable(table);
        }
    }

    private void createUsageTable(String table) {
        log.info("Creating DynamoDB table '{}'…", table);

        dynamo.createTable(CreateTableRequest.builder()
                .tableName(table)
                .billingMode(BillingMode.PAY_PER_REQUEST)

                .attributeDefinitions(
                        attr("pk",      ScalarAttributeType.S),   // USER#/TEAM#/ORG#
                        attr("sk",      ScalarAttributeType.S),   // PERIOD#{YYYY-MM}
                        attr("org_id",  ScalarAttributeType.S),   // GSI1 hash
                        attr("team_id", ScalarAttributeType.S),   // GSI2 hash
                        attr("period",  ScalarAttributeType.S)    // GSI1+GSI2 range
                )

                .keySchema(
                        key("pk", KeyType.HASH),
                        key("sk", KeyType.RANGE)
                )

                .globalSecondaryIndexes(

                        // GSI1 — org-level billing view (B2B org admin)
                        GlobalSecondaryIndex.builder()
                                .indexName("OrgUsageIndex")
                                .keySchema(key("org_id", KeyType.HASH), key("period", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                                .build(),

                        // GSI2 — team-level breakdown (B2B team manager)
                        GlobalSecondaryIndex.builder()
                                .indexName("TeamUsageIndex")
                                .keySchema(key("team_id", KeyType.HASH), key("period", KeyType.RANGE))
                                .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                                .build()
                )
                .build());

        dynamo.waiter().waitUntilTableExists(r -> r.tableName(table));
        log.info("Table '{}' is ACTIVE.", table);
    }

    // ── TTL ───────────────────────────────────────────────────────────────────

    private void enableTtl(String table) {
        try {
            TimeToLiveStatus status = dynamo
                    .describeTimeToLive(r -> r.tableName(table))
                    .timeToLiveDescription()
                    .timeToLiveStatus();
            if (status == TimeToLiveStatus.ENABLED || status == TimeToLiveStatus.ENABLING) {
                log.debug("TTL already {} on '{}'", status, table);
                return;
            }
            dynamo.updateTimeToLive(UpdateTimeToLiveRequest.builder()
                    .tableName(table)
                    .timeToLiveSpecification(TimeToLiveSpecification.builder()
                            .attributeName("ttl")
                            .enabled(true)
                            .build())
                    .build());
            log.info("TTL enabled on 'ttl' attribute for table '{}'.", table);
        } catch (Exception e) {
            log.warn("Could not enable TTL on '{}': {}", table, e.getMessage());
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private boolean tableExists(String table) {
        try {
            dynamo.describeTable(r -> r.tableName(table));
            return true;
        } catch (ResourceNotFoundException e) {
            return false;
        }
    }

    private static AttributeDefinition attr(String name, ScalarAttributeType type) {
        return AttributeDefinition.builder().attributeName(name).attributeType(type).build();
    }

    private static KeySchemaElement key(String name, KeyType type) {
        return KeySchemaElement.builder().attributeName(name).keyType(type).build();
    }
}
