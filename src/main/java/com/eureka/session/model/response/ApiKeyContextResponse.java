package com.eureka.session.model.response;

/**
 * Returned by {@code GET /api-keys/me}.
 *
 * <p>Allows callers (e.g. the MCP server) to exchange a raw API key for
 * the org/team/user context associated with it — without needing to know
 * the org ID upfront.</p>
 */
public class ApiKeyContextResponse {

    private String userId;
    private String orgId;
    private String teamId;
    private String projectId;   // null if the key is not project-scoped

    public ApiKeyContextResponse() {}

    public ApiKeyContextResponse(String userId, String orgId,
                                  String teamId, String projectId) {
        this.userId    = userId;
        this.orgId     = orgId;
        this.teamId    = teamId;
        this.projectId = projectId;
    }

    public String getUserId()           { return userId; }
    public void   setUserId(String v)   { this.userId = v; }

    public String getOrgId()            { return orgId; }
    public void   setOrgId(String v)    { this.orgId = v; }

    public String getTeamId()           { return teamId; }
    public void   setTeamId(String v)   { this.teamId = v; }

    public String getProjectId()        { return projectId; }
    public void   setProjectId(String v){ this.projectId = v; }
}
