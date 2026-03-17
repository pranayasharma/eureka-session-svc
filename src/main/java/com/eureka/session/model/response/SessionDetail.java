package com.eureka.session.model.response;

import com.eureka.session.model.ChatMessage;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class SessionDetail {

    @JsonProperty("team_id")
    private String teamId;

    @JsonProperty("project_id")
    private String projectId;

    @JsonProperty("session_id")
    private String sessionId;

    @JsonProperty("chat_history")
    private List<ChatMessage> chatHistory;

    @JsonProperty("size_kb")
    private double sizeKb;

    private String timestamp;

    private boolean deleted;

    public SessionDetail() {}

    public String getTeamId() { return teamId; }
    public void setTeamId(String teamId) { this.teamId = teamId; }

    public String getProjectId() { return projectId; }
    public void setProjectId(String projectId) { this.projectId = projectId; }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public List<ChatMessage> getChatHistory() { return chatHistory; }
    public void setChatHistory(List<ChatMessage> chatHistory) { this.chatHistory = chatHistory; }

    public double getSizeKb() { return sizeKb; }
    public void setSizeKb(double sizeKb) { this.sizeKb = sizeKb; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
