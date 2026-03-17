package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

public class SessionSummary {

    @JsonProperty("session_id")
    private String sessionId;

    @JsonProperty("size_kb")
    private double sizeKb;

    private String timestamp;

    private boolean deleted;

    public SessionSummary() {}

    public SessionSummary(String sessionId, double sizeKb, String timestamp, boolean deleted) {
        this.sessionId = sessionId;
        this.sizeKb = sizeKb;
        this.timestamp = timestamp;
        this.deleted = deleted;
    }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public double getSizeKb() { return sizeKb; }
    public void setSizeKb(double sizeKb) { this.sizeKb = sizeKb; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
