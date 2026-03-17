package com.eureka.session.model.response;

public class HealthResponse {

    private final String status = "ok";
    private final String service = "eureka-sessions";
    private final String version = "2.0.0";

    public String getStatus() { return status; }
    public String getService() { return service; }
    public String getVersion() { return version; }
}
