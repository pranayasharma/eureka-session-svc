package com.eureka.session.interceptor;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.eureka.session.auth.ApiKeyContext;
import com.eureka.session.auth.ApiKeyValidationService;
import com.eureka.session.config.AppProperties;
import com.eureka.session.service.UsageService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Authentication + org-isolation guard.
 *
 * <p>Accepts two token types on {@code Authorization: Bearer <token>}:</p>
 * <ol>
 *   <li><b>Eureka JWT</b> — issued by eureka-auth; HS256-signed.
 *       Used by the web dashboard and portal login.</li>
 *   <li><b>Eureka API key</b> — starts with {@code euk_live_}; validated by
 *       SHA-256 hash lookup in {@code EurekaApiKeys} DynamoDB table.
 *       Used by the MCP server.</li>
 * </ol>
 *
 * <p>After successful authentication, records one usage event asynchronously
 * via {@link UsageService} — never blocks the request.</p>
 *
 * <p>Response codes:</p>
 * <ul>
 *   <li>401 — missing / invalid / expired / unknown token</li>
 *   <li>403 — valid token but path org does not match (spoofing attempt)</li>
 * </ul>
 */
@Component
public class OrgAuthInterceptor implements HandlerInterceptor {

    private static final Logger log    = LoggerFactory.getLogger("eureka.auth");
    private static final String ISSUER = "eureka-auth";

    /** Paths that never need auth (no orgId, public endpoints). */
    private static final Set<String> PUBLIC_PATHS = Set.of("/health", "/api-keys/me");

    private final AppProperties           props;
    private final ApiKeyValidationService apiKeyService;
    private final UsageService            usageService;

    public OrgAuthInterceptor(AppProperties props,
                               ApiKeyValidationService apiKeyService,
                               UsageService usageService) {
        this.props         = props;
        this.apiKeyService = apiKeyService;
        this.usageService  = usageService;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean preHandle(HttpServletRequest  request,
                             HttpServletResponse response,
                             Object              handler) throws IOException {

        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        Map<String, String> pathVars = (Map<String, String>) request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);

        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            if (pathVars == null || !pathVars.containsKey("orgId")) {
                return true;  // public endpoint (health, /api-keys/me)
            }
            log.warn("AUTH_MISSING uri={}", request.getRequestURI());
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Authorization header required");
            return false;
        }

        String rawToken = authHeader.substring(7);

        boolean ok = ApiKeyValidationService.isApiKey(rawToken)
                ? handleApiKey(rawToken, pathVars, request, response)
                : handleJwt(rawToken, pathVars, request, response);

        if (ok) {
            recordUsage(request);
        }

        return ok;
    }

    // ── API key path ──────────────────────────────────────────────────────────

    private boolean handleApiKey(String rawToken,
                                  Map<String, String> pathVars,
                                  HttpServletRequest  request,
                                  HttpServletResponse response) throws IOException {

        Optional<ApiKeyContext> ctxOpt = apiKeyService.validate(rawToken);
        if (ctxOpt.isEmpty()) {
            log.warn("APIKEY_INVALID uri={}", request.getRequestURI());
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid or revoked API key");
            return false;
        }

        ApiKeyContext ctx = ctxOpt.get();

        // Org isolation — path orgId must match the key's org
        String pathOrgId = pathVars != null ? pathVars.get("orgId") : null;
        if (pathOrgId != null && !ctx.orgId().equals(pathOrgId)) {
            log.warn("APIKEY_ORG_MISMATCH key_org={} path_org={} uri={}",
                    ctx.orgId(), pathOrgId, request.getRequestURI());
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "org_id in path does not match API key");
            return false;
        }

        // Expose context to downstream handlers
        request.setAttribute("effectiveOrgId",  ctx.orgId());
        request.setAttribute("effectiveTeamId", ctx.teamId());
        request.setAttribute("jwtSub",          ctx.userId());
        request.setAttribute("apiKeyProjectId", ctx.projectId());
        request.setAttribute("userType",        ctx.userType());
        request.setAttribute("authMethod",      "api_key");

        return true;
    }

    // ── JWT path ──────────────────────────────────────────────────────────────

    private boolean handleJwt(String rawToken,
                                Map<String, String> pathVars,
                                HttpServletRequest  request,
                                HttpServletResponse response) throws IOException {

        DecodedJWT jwt;
        try {
            jwt = JWT.require(Algorithm.HMAC256(props.getJwtSecret()))
                    .withIssuer(ISSUER)
                    .build()
                    .verify(rawToken);
        } catch (JWTVerificationException ex) {
            log.warn("JWT_INVALID uri={} reason={}", request.getRequestURI(), ex.getMessage());
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid or expired token");
            return false;
        }

        String effectiveOrgId = effectiveOrg(jwt);
        if (effectiveOrgId == null) {
            log.warn("JWT_NO_ORG sub={} uri={}", jwt.getSubject(), request.getRequestURI());
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Token missing org identity");
            return false;
        }

        // Use the account_type claim set by the portal when issuing service tokens.
        // The portal always includes org_id even for B2C users, so we cannot use
        // org_id presence as the B2B signal — use account_type instead.
        var accountTypeClaim = jwt.getClaim("account_type");
        String userType = "b2b".equals(accountTypeClaim.asString()) ? "b2b" : "b2c";

        // Resolve team — portal sets team_ids as an array; take the first element
        var teamIdsClaim = jwt.getClaim("team_ids");
        String effectiveTeamId = null;
        if (!teamIdsClaim.isNull()) {
            String[] teamIds = teamIdsClaim.asArray(String.class);
            if (teamIds != null && teamIds.length > 0 && !teamIds[0].equals(effectiveOrgId)) {
                effectiveTeamId = teamIds[0];
            }
        }

        request.setAttribute("effectiveOrgId",  effectiveOrgId);
        request.setAttribute("effectiveTeamId", effectiveTeamId);
        request.setAttribute("jwtSub",          jwt.getSubject());
        request.setAttribute("userType",         userType);
        request.setAttribute("authMethod",       "jwt");

        String pathOrgId = pathVars != null ? pathVars.get("orgId") : null;
        if (pathOrgId != null && !effectiveOrgId.equals(pathOrgId)) {
            log.warn("JWT_ORG_MISMATCH sub={} jwt_org={} path_org={} uri={}",
                    jwt.getSubject(), effectiveOrgId, pathOrgId, request.getRequestURI());
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "org_id in path does not match token");
            return false;
        }

        return true;
    }

    // ── Usage tracking ────────────────────────────────────────────────────────

    private void recordUsage(HttpServletRequest request) {
        try {
            String userId   = (String) request.getAttribute("jwtSub");
            String orgId    = (String) request.getAttribute("effectiveOrgId");
            String teamId   = (String) request.getAttribute("effectiveTeamId");
            String userType = (String) request.getAttribute("userType");

            if (userId == null || orgId == null) return;

            // Classify the event by endpoint
            String uri       = request.getRequestURI();
            String method    = request.getMethod();
            String eventType = classifyEvent(uri, method);

            usageService.record(userId, orgId, teamId, userType, eventType);
        } catch (Exception ex) {
            // Never let usage tracking fail a real request
            log.debug("USAGE_RECORD_SKIPPED reason={}", ex.getMessage());
        }
    }

    private static String classifyEvent(String uri, String method) {
        if (uri.contains("/sessions/search")) return "search";
        if (uri.contains("/sessions") && "POST".equals(method)) return "session_create";
        if (uri.contains("/knowledge") && ("POST".equals(method) || "PUT".equals(method))) return "knowledge_write";
        return "api_call";
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * B2B → org_id claim; B2C → sanitised sub ("github|45555648" → "github-45555648").
     */
    private static String effectiveOrg(DecodedJWT jwt) {
        var orgClaim = jwt.getClaim("org_id");
        if (!orgClaim.isNull()) {
            String orgId = orgClaim.asString();
            if (orgId != null && !orgId.isBlank()) return orgId;
        }
        String sub = jwt.getSubject();
        return (sub != null && !sub.isBlank()) ? sub.replace("|", "-") : null;
    }
}
