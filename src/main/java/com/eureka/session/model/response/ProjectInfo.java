package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ProjectInfo {

    @JsonProperty("project_id")
    private String projectId;

    @JsonProperty("num_sessions")
    private long numSessions;

    public ProjectInfo() {}

    public ProjectInfo(String projectId, long numSessions) {
        this.projectId = projectId;
        this.numSessions = numSessions;
    }

    public String getProjectId() { return projectId; }
    public void setProjectId(String projectId) { this.projectId = projectId; }

    public long getNumSessions() { return numSessions; }
    public void setNumSessions(long numSessions) { this.numSessions = numSessions; }
}
