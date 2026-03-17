package com.eureka.session.controller;

import com.eureka.session.exception.PermissionException;
import com.eureka.session.model.request.CreateKnowledgeRequest;
import com.eureka.session.model.request.UpdateKnowledgeRequest;
import com.eureka.session.model.response.KnowledgeEntry;
import com.eureka.session.model.response.KnowledgeListResponse;
import com.eureka.session.service.DynamoDbSessionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/orgs/{orgId}/teams/{teamId}/projects/{projectId}/knowledge")
@Validated
public class KnowledgeController {

    private final DynamoDbSessionService service;

    public KnowledgeController(DynamoDbSessionService service) {
        this.service = service;
    }

    @GetMapping
    public KnowledgeListResponse list(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId) {
        return service.listKnowledge(orgId, teamId, projectId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public KnowledgeEntry create(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @Valid @RequestBody CreateKnowledgeRequest request) {
        String entryId = UUID.randomUUID().toString().replace("-", "");
        return service.createKnowledge(orgId, teamId, projectId, entryId, request);
    }

    @PutMapping("/{entryId}")
    public KnowledgeEntry update(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable String entryId,
            @Valid @RequestBody UpdateKnowledgeRequest request) {
        return service.updateKnowledge(orgId, teamId, projectId, entryId, request);
    }

    @DeleteMapping("/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable String entryId,
            @RequestHeader(value = "X-User-Role", defaultValue = "member") String userRole) {
        if (!"admin".equals(userRole)) {
            throw new PermissionException("Only admins can delete knowledge entries");
        }
        service.deleteKnowledge(orgId, teamId, projectId, entryId);
    }
}
