package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class SessionListResponse {

    private List<SessionSummary> items;

    @JsonProperty("last_evaluated_key")
    private String lastEvaluatedKey;

    public SessionListResponse() {}

    public SessionListResponse(List<SessionSummary> items, String lastEvaluatedKey) {
        this.items = items;
        this.lastEvaluatedKey = lastEvaluatedKey;
    }

    public List<SessionSummary> getItems() { return items; }
    public void setItems(List<SessionSummary> items) { this.items = items; }

    public String getLastEvaluatedKey() { return lastEvaluatedKey; }
    public void setLastEvaluatedKey(String lastEvaluatedKey) { this.lastEvaluatedKey = lastEvaluatedKey; }
}
