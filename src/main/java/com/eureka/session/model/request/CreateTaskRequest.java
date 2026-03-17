package com.eureka.session.model.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class CreateTaskRequest {

    @Pattern(regexp = "^[a-zA-Z0-9_-]{1,64}$",
             message = "task_id must be 1-64 alphanumeric, hyphen, or underscore characters")
    private String taskId;

    private String jiraKey;

    @Pattern(regexp = "^[a-zA-Z0-9_-]{1,64}$",
             message = "session_id must be 1-64 alphanumeric, hyphen, or underscore characters")
    private String sessionId;

    @NotBlank(message = "user_prompt is required")
    private String userPrompt;

    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }

    public String getJiraKey() { return jiraKey; }
    public void setJiraKey(String jiraKey) { this.jiraKey = jiraKey; }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public String getUserPrompt() { return userPrompt; }
    public void setUserPrompt(String userPrompt) { this.userPrompt = userPrompt; }
}
