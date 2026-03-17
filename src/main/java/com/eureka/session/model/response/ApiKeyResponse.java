package com.eureka.session.model.response;

/**
 * A single API key entry returned in list responses.
 * The plain-text key is NEVER included here — only the display prefix.
 */
public class ApiKeyResponse {

    private String  keyId;
    private String  keyPrefix;
    private String  name;
    private String  projectId;
    private String  createdAt;
    private String  lastUsedAt;
    private String  expiresAt;
    private boolean revoked;

    public ApiKeyResponse() {}

    public ApiKeyResponse(String keyId, String keyPrefix, String name,
                          String projectId, String createdAt,
                          String lastUsedAt, String expiresAt, boolean revoked) {
        this.keyId      = keyId;
        this.keyPrefix  = keyPrefix;
        this.name       = name;
        this.projectId  = projectId;
        this.createdAt  = createdAt;
        this.lastUsedAt = lastUsedAt;
        this.expiresAt  = expiresAt;
        this.revoked    = revoked;
    }

    public String  getKeyId()            { return keyId; }
    public void    setKeyId(String v)    { this.keyId = v; }

    public String  getKeyPrefix()        { return keyPrefix; }
    public void    setKeyPrefix(String v){ this.keyPrefix = v; }

    public String  getName()             { return name; }
    public void    setName(String v)     { this.name = v; }

    public String  getProjectId()        { return projectId; }
    public void    setProjectId(String v){ this.projectId = v; }

    public String  getCreatedAt()        { return createdAt; }
    public void    setCreatedAt(String v){ this.createdAt = v; }

    public String  getLastUsedAt()       { return lastUsedAt; }
    public void    setLastUsedAt(String v){ this.lastUsedAt = v; }

    public String  getExpiresAt()        { return expiresAt; }
    public void    setExpiresAt(String v){ this.expiresAt = v; }

    public boolean isRevoked()           { return revoked; }
    public void    setRevoked(boolean v) { this.revoked = v; }
}
