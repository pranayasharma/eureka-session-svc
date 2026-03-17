package com.eureka.session.model.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CreateApiKeyRequest {

    @NotBlank(message = "name is required")
    @Size(max = 64, message = "name must be 64 characters or fewer")
    private String name;

    /** Optional — scopes the key to a single team (B2B only). */
    @Size(max = 64, message = "project_id must be 64 characters or fewer")
    private String projectId;

    public String getName()               { return name; }
    public void   setName(String v)       { this.name = v; }

    public String getProjectId()          { return projectId; }
    public void   setProjectId(String v)  { this.projectId = v; }
}
