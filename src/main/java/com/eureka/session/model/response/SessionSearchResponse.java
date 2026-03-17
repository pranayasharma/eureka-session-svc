package com.eureka.session.model.response;

import java.util.List;

public class SessionSearchResponse {

    private List<SessionSearchResult> sessions;

    public SessionSearchResponse() {}

    public SessionSearchResponse(List<SessionSearchResult> sessions) {
        this.sessions = sessions;
    }

    public List<SessionSearchResult> getSessions() { return sessions; }
    public void setSessions(List<SessionSearchResult> sessions) { this.sessions = sessions; }
}
