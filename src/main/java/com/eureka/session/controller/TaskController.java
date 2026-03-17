package com.eureka.session.controller;

import com.eureka.session.model.request.CreateTaskRequest;
import com.eureka.session.model.request.UpdateTaskRequest;
import com.eureka.session.model.response.TaskListResponse;
import com.eureka.session.model.response.TaskResponse;
import com.eureka.session.service.DynamoDbSessionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/orgs/{orgId}/teams/{teamId}/projects/{projectId}/tasks")
@Validated
public class TaskController {

    private final DynamoDbSessionService service;

    public TaskController(DynamoDbSessionService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TaskResponse create(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @Valid @RequestBody CreateTaskRequest request) {
        return service.createTask(orgId, teamId, projectId, request);
    }

    @GetMapping("/{taskId}")
    public TaskResponse get(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable String taskId) {
        return service.getTask(orgId, teamId, projectId, taskId);
    }

    @GetMapping
    public TaskListResponse list(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return service.listTasks(orgId, teamId, projectId, limit);
    }

    @PatchMapping("/{taskId}")
    public TaskResponse update(
            @PathVariable String orgId,
            @PathVariable String teamId,
            @PathVariable String projectId,
            @PathVariable String taskId,
            @Valid @RequestBody UpdateTaskRequest request) {
        return service.updateTask(orgId, teamId, projectId, taskId, request);
    }
}
