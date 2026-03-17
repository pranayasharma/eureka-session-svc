package com.eureka.session.model.response;

/**
 * Usage summary for one entity (user / team / org) for one calendar month.
 *
 * <p>Returned by the usage dashboard endpoints. All numeric fields represent
 * totals for the given {@code period} (format: {@code YYYY-MM}).</p>
 *
 * <p>Cost units are platform-defined (e.g. 1 unit = 1,000 API tokens consumed).
 * The UI converts these to a human-readable cost using the current pricing rate.</p>
 */
public record UsageSummaryResponse(
        /** "user", "team", or "org" */
        String entityType,
        /** The userId, teamId, or orgId this record belongs to. */
        String entityId,
        String orgId,
        String teamId,
        /** "b2c" or "b2b" */
        String userType,
        /** Calendar month, e.g. "2026-03" */
        String period,

        // ── Counters ──────────────────────────────────────────────────────────
        long apiCalls,
        long sessionsCreated,
        long knowledgeWrites,
        long searches,
        long tokensIn,
        long tokensOut,
        /** Platform billing unit — 1 unit per 1,000 tokens consumed. */
        long costUnits,
        String lastUpdated
) {}
