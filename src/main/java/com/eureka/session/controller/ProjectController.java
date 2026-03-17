package com.eureka.session.controller;

import com.eureka.session.model.response.ProjectListResponse;
import com.eureka.session.service.DynamoDbSessionService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/orgs/{orgId}/teams/{teamId}/projects")
@Validated
public class ProjectController {

    private final DynamoDbSessionService service;

    public ProjectController(DynamoDbSessionService service) {
        this.service = service;
    }

    @GetMapping
    public ProjectListResponse listProjects(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit) {
        return service.listProjects(orgId, teamId, limit);
    }
}
