package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class ProjectListResponse {

    @JsonProperty("team_id")
    private String teamId;

    private List<ProjectInfo> projects;

    public ProjectListResponse() {}

    public ProjectListResponse(String teamId, List<ProjectInfo> projects) {
        this.teamId = teamId;
        this.projects = projects;
    }

    public String getTeamId() { return teamId; }
    public void setTeamId(String teamId) { this.teamId = teamId; }

    public List<ProjectInfo> getProjects() { return projects; }
    public void setProjects(List<ProjectInfo> projects) { this.projects = projects; }
}
