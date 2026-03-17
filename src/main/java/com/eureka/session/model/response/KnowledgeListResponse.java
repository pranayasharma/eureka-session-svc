package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class KnowledgeListResponse {

    @JsonProperty("team_id")
    private String teamId;

    @JsonProperty("project_id")
    private String projectId;

    private List<KnowledgeEntry> entries;

    public KnowledgeListResponse() {}

    public KnowledgeListResponse(String teamId, String projectId, List<KnowledgeEntry> entries) {
        this.teamId = teamId;
        this.projectId = projectId;
        this.entries = entries;
    }

    public String getTeamId() { return teamId; }
    public void setTeamId(String teamId) { this.teamId = teamId; }

    public String getProjectId() { return projectId; }
    public void setProjectId(String projectId) { this.projectId = projectId; }

    public List<KnowledgeEntry> getEntries() { return entries; }
    public void setEntries(List<KnowledgeEntry> entries) { this.entries = entries; }
}
