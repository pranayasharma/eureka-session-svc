package com.eureka.session.model.request;

import com.eureka.session.model.TaskStatus;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

public class UpdateTaskRequest {

    @NotNull(message = "status is required")
    private TaskStatus status;

    private Map<String, Object> output;

    private String error;

    public TaskStatus getStatus() { return status; }
    public void setStatus(TaskStatus status) { this.status = status; }

    public Map<String, Object> getOutput() { return output; }
    public void setOutput(Map<String, Object> output) { this.output = output; }

    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
}
