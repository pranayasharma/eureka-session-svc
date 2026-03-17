package com.eureka.session.controller;

import com.eureka.session.model.request.CreateSessionRequest;
import com.eureka.session.model.response.CreateSessionResponse;
import com.eureka.session.model.response.SessionDetail;
import com.eureka.session.model.response.SessionListResponse;
import com.eureka.session.model.response.SessionSearchResponse;
import com.eureka.session.service.DynamoDbSessionService;
import com.eureka.session.service.OpenSearchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/orgs/{orgId}/teams/{teamId}/projects/{projectId}/sessions")
@Validated
public class SessionController {

    private final DynamoDbSessionService service;
    private final OpenSearchService      openSearchService;

    public SessionController(DynamoDbSessionService service,
                              OpenSearchService openSearchService) {
        this.service           = service;
        this.openSearchService = openSearchService;
    }

    /**
     * Full-text session search via OpenSearch BM25.
     * Registered before /{sessionId} — Spring MVC prefers exact path segments.
     */
    @GetMapping("/search")
    public SessionSearchResponse search(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @RequestParam("q") @NotBlank String q,
            @RequestParam(defaultValue = "5") @Min(1) @Max(20) int limit) {
        return openSearchService.searchSessions(orgId, teamId, projectId, q, limit);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateSessionResponse create(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @Valid @RequestBody CreateSessionRequest request) {
        return service.createOrAppend(orgId, teamId, projectId, request);
    }

    @GetMapping("/{sessionId}")
    public SessionDetail get(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable String sessionId) {
        return service.getSession(orgId, teamId, projectId, sessionId);
    }

    @GetMapping
    public SessionListResponse list(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit,
            @RequestParam(name = "last_evaluated_key", required = false) String cursor) {
        return service.listSessions(orgId, teamId, projectId, limit, cursor);
    }

    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable String sessionId) {
        service.softDelete(orgId, teamId, projectId, sessionId);
    }
}
