package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class SessionSearchResult {

    @JsonProperty("session_id")
    private String sessionId;

    private double score;

    @JsonProperty("user_prompt")
    private String userPrompt;

    @JsonProperty("files_changed")
    private List<String> filesChanged;

    private String timestamp;

    public SessionSearchResult() {}

    public SessionSearchResult(String sessionId, double score, String userPrompt,
                                List<String> filesChanged, String timestamp) {
        this.sessionId = sessionId;
        this.score = score;
        this.userPrompt = userPrompt;
        this.filesChanged = filesChanged;
        this.timestamp = timestamp;
    }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public double getScore() { return score; }
    public void setScore(double score) { this.score = score; }

    public String getUserPrompt() { return userPrompt; }
    public void setUserPrompt(String userPrompt) { this.userPrompt = userPrompt; }

    public List<String> getFilesChanged() { return filesChanged; }
    public void setFilesChanged(List<String> filesChanged) { this.filesChanged = filesChanged; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
}
