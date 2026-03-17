package com.eureka.session.model.response;

import java.util.List;

public class ApiKeyListResponse {

    private List<ApiKeyResponse> keys;

    public ApiKeyListResponse() {}

    public ApiKeyListResponse(List<ApiKeyResponse> keys) {
        this.keys = keys;
    }

    public List<ApiKeyResponse> getKeys()          { return keys; }
    public void                 setKeys(List<ApiKeyResponse> v) { this.keys = v; }
}
