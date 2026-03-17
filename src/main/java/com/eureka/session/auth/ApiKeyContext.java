package com.eureka.session.auth;

/**
 * Immutable context resolved from a validated euk_live_* API key.
 *
 * <p>Mirrors the claims that a Eureka JWT would normally provide so the rest
 * of the stack (OrgAuthInterceptor, DynamoDbSessionService) can operate
 * identically regardless of whether auth came from a JWT or an API key.</p>
 */
public record ApiKeyContext(
        /** Sanitised Auth0 sub — serves as org_id for B2C users. */
        String userId,
        /** Effective org identifier (same as userId for B2C, Auth0 org_id for B2B). */
        String orgId,
        /** Team identifier — same as orgId for personal B2C accounts. */
        String teamId,
        /**
         * Optional project scope baked into the key.
         * When non-null the interceptor restricts requests to this project only.
         */
        String projectId,
        /**
         * "b2c" for personal (individual) users; "b2b" for org/team members.
         * Drives usage attribution at user vs team vs org level.
         */
        String userType
) {}
