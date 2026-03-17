package com.eureka.session.controller;

import com.eureka.session.model.response.UsageSummaryResponse;
import com.eureka.session.service.UsageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Usage dashboard endpoints.
 *
 * <pre>
 *   GET /orgs/{orgId}/usage/me              → caller's own monthly usage
 *   GET /orgs/{orgId}/usage/me/history      → caller's usage across N months
 *   GET /orgs/{orgId}/usage                 → org-level breakdown (B2B admin)
 *   GET /orgs/{orgId}/usage/history         → org monthly history (billing)
 *   GET /orgs/{orgId}/teams/{teamId}/usage  → team-level breakdown (B2B manager)
 * </pre>
 *
 * <p>All paths include {@code {orgId}} so {@link com.eureka.session.interceptor.OrgAuthInterceptor}
 * enforces org isolation before the request reaches this controller.</p>
 *
 * <p>Query param {@code period} accepts "YYYY-MM" (defaults to current month).
 * Query param {@code months} limits history queries (default 3, max 12).</p>
 */
@RestController
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    // ── User's own usage ──────────────────────────────────────────────────────

    /** The authenticated user's usage for a given month (default: current month). */
    @GetMapping("/orgs/{orgId}/usage/me")
    public UsageSummaryResponse myUsage(
            @PathVariable String orgId,
            @RequestParam(required = false) String period,
            HttpServletRequest request) {

        String userId = (String) request.getAttribute("jwtSub");
        return usageService.getUserUsage(userId, period);
    }

    /** The authenticated user's usage history across N months (newest first). */
    @GetMapping("/orgs/{orgId}/usage/me/history")
    public List<UsageSummaryResponse> myUsageHistory(
            @PathVariable String orgId,
            @RequestParam(defaultValue = "3") int months,
            HttpServletRequest request) {

        String userId = (String) request.getAttribute("jwtSub");
        return usageService.getUserUsageHistory(userId, Math.min(months, 12));
    }

    // ── Org-level (B2B admin) ─────────────────────────────────────────────────

    /**
     * Org-wide usage breakdown for a given month.
     * Returns one record per entity (user, team, org rollup) that has activity.
     */
    @GetMapping("/orgs/{orgId}/usage")
    public List<UsageSummaryResponse> orgUsage(
            @PathVariable String orgId,
            @RequestParam(required = false) String period) {

        return usageService.getOrgUsage(orgId, period);
    }

    /** Month-by-month org usage history — for billing reconciliation. */
    @GetMapping("/orgs/{orgId}/usage/history")
    public List<UsageSummaryResponse> orgUsageHistory(
            @PathVariable String orgId,
            @RequestParam(defaultValue = "3") int months) {

        return usageService.getOrgUsageHistory(orgId, Math.min(months, 24));
    }

    // ── Team-level (B2B team manager) ─────────────────────────────────────────

    /** Team's usage for a given month. */
    @GetMapping("/orgs/{orgId}/teams/{teamId}/usage")
    public UsageSummaryResponse teamUsage(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @RequestParam(required = false) String period) {

        return usageService.getTeamUsage(teamId, period);
    }
}
