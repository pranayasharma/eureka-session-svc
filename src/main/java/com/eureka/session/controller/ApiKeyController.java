package com.eureka.session.controller;

import com.eureka.session.auth.ApiKeyValidationService;
import com.eureka.session.model.request.CreateApiKeyRequest;
import com.eureka.session.model.response.ApiKeyContextResponse;
import com.eureka.session.model.response.ApiKeyListResponse;
import com.eureka.session.model.response.CreatedApiKeyResponse;
import com.eureka.session.service.ApiKeyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints for managing Eureka API keys.
 *
 * <p>All paths include {@code {orgId}} so that {@link com.eureka.session.interceptor.OrgAuthInterceptor}
 * enforces org isolation before the request reaches this controller.</p>
 *
 * <pre>
 *   POST   /orgs/{orgId}/api-keys             → create a new key (plain-text returned once)
 *   GET    /orgs/{orgId}/api-keys             → list active keys for the caller
 *   DELETE /orgs/{orgId}/api-keys/{keyId}     → revoke a key
 * </pre>
 */
@RestController
@Validated
public class ApiKeyController {

    private final ApiKeyService           apiKeyService;
    private final ApiKeyValidationService validationService;

    public ApiKeyController(ApiKeyService apiKeyService,
                            ApiKeyValidationService validationService) {
        this.apiKeyService     = apiKeyService;
        this.validationService = validationService;
    }

    /**
     * Validates the caller's API key and returns its associated context
     * (org, team, user).  No {@code {orgId}} in the path — the caller does
     * not need to know their org ID upfront.
     *
     * <p>Used by the MCP server on startup to auto-discover org/team from
     * the key alone, so end-users only need to set {@code EUREKA_API_KEY}.</p>
     *
     * <p>Returns 401 if the key is missing, invalid, expired, or revoked.</p>
     */
    @GetMapping("/api-keys/me")
    public ResponseEntity<ApiKeyContextResponse> me(HttpServletRequest request) {
        String effectiveOrgId = (String) request.getAttribute("effectiveOrgId");
        String userId = (String) request.getAttribute("jwtSub");
        String teamId = (String) request.getAttribute("effectiveTeamId");
        String projectId = (String) request.getAttribute("apiKeyProjectId");

        return ResponseEntity.ok(new ApiKeyContextResponse(userId, effectiveOrgId, teamId, projectId));
    }

    @PostMapping("/orgs/{orgId}/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedApiKeyResponse create(
            @PathVariable String orgId,
            @Valid @RequestBody CreateApiKeyRequest request,
            HttpServletRequest servletRequest) {

        String rawSub   = (String) servletRequest.getAttribute("jwtSub");
        String teamId   = (String) servletRequest.getAttribute("effectiveTeamId");
        String userType = (String) servletRequest.getAttribute("userType");

        return apiKeyService.create(orgId, rawSub, teamId, userType, request);
    }

    @GetMapping("/orgs/{orgId}/api-keys")
    public ApiKeyListResponse list(
            @PathVariable String orgId,
            HttpServletRequest servletRequest) {

        String rawSub = (String) servletRequest.getAttribute("jwtSub");
        return apiKeyService.list(rawSub);
    }

    @DeleteMapping("/orgs/{orgId}/api-keys/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(
            @PathVariable String orgId,
            @PathVariable String keyId,
            HttpServletRequest servletRequest) {

        String rawSub = (String) servletRequest.getAttribute("jwtSub");
        apiKeyService.revoke(rawSub, keyId);
    }
}
