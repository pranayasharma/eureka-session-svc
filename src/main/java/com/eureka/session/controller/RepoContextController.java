package com.eureka.session.controller;

import com.eureka.session.exception.ResourceNotFoundException;
import com.eureka.session.model.request.StoreContextRequest;
import com.eureka.session.model.response.RepoContextMetaResponse;
import com.eureka.session.model.response.RepoContextResponse;
import com.eureka.session.service.DynamoDbSessionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints for repository initial context storage.
 *
 * Context types: README | STRUCTURE  (case-insensitive; normalised to upper in the service)
 *
 * Endpoint summary
 * ────────────────
 *  PUT  /orgs/{orgId}/teams/{teamId}/projects/{projectId}/context/{contextType}
 *         Upsert a compressed LLM summary + fingerprint. Called by the orchestrator
 *         after it fetches and summarises the repo content.  Returns the stored item
 *         with metadata (version, hash, timestamps).
 *
 *  GET  /orgs/{orgId}/teams/{teamId}/projects/{projectId}/context/{contextType}
 *         Retrieve the full context with decompressed summary and fingerprint.
 *         Useful when the agent prompt builder needs to inject the stored summary.
 *
 *  GET  /orgs/{orgId}/teams/{teamId}/projects/{projectId}/context/{contextType}/meta
 *         Lightweight metadata-only response (no decompression): content_hash, version,
 *         updated_at.  Used by the orchestrator for fast equality checks before
 *         deciding whether to re-summarise.
 */
@RestController
@RequestMapping("/orgs/{orgId}/teams/{teamId}/projects/{projectId}/context")
@Validated
public class RepoContextController {

    private static final String VALID_TYPE = "README|STRUCTURE";
    private static final String TYPE_MSG   = "contextType must be README or STRUCTURE";

    private final DynamoDbSessionService service;

    public RepoContextController(DynamoDbSessionService service) {
        this.service = service;
    }

    /** Upsert (create or overwrite) a repo context item. */
    @PutMapping("/{contextType}")
    @ResponseStatus(HttpStatus.OK)
    public RepoContextResponse store(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable @Pattern(regexp = "(?i)" + VALID_TYPE, message = TYPE_MSG) String contextType,
            @Valid @RequestBody StoreContextRequest request) {
        return service.storeRepoContext(orgId, teamId, projectId, contextType, request);
    }

    /** Retrieve the full context with decompressed summary. 404 if not yet stored. */
    @GetMapping("/{contextType}")
    public RepoContextResponse get(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable @Pattern(regexp = "(?i)" + VALID_TYPE, message = TYPE_MSG) String contextType) {
        RepoContextResponse ctx = service.getRepoContext(orgId, teamId, projectId, contextType);
        if (ctx == null) {
            throw new ResourceNotFoundException(
                    "No " + contextType.toUpperCase() + " context stored for this project");
        }
        return ctx;
    }

    /** Lightweight metadata check (no decompression). Always returns 200. */
    @GetMapping("/{contextType}/meta")
    public RepoContextMetaResponse getMeta(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable @Pattern(regexp = "(?i)" + VALID_TYPE, message = TYPE_MSG) String contextType) {
        return service.getRepoContextMeta(orgId, teamId, projectId, contextType);
    }
}
