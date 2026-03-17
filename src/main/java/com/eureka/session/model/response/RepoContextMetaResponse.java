package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Lightweight metadata response — no summary payload, no decompression.
 * Used by the orchestrator for a fast hash-equality check before deciding
 * whether to re-summarize and overwrite the stored context.
 *
 * Returned by GET /context/{contextType}/meta
 */
public class RepoContextMetaResponse {

    private boolean exists;

    @JsonProperty("context_type")
    private String contextType;

    @JsonProperty("content_hash")
    private String contentHash;

    @JsonProperty("repo_full_name")
    private String repoFullName;

    private String branch;

    private int version;

    @JsonProperty("updated_at")
    private String updatedAt;

    public RepoContextMetaResponse() {}

    // ── Getters / setters ────────────────────────────────────────────────────

    public boolean isExists() { return exists; }
    public void setExists(boolean exists) { this.exists = exists; }

    public String getContextType() { return contextType; }
    public void setContextType(String contextType) { this.contextType = contextType; }

    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }

    public String getRepoFullName() { return repoFullName; }
    public void setRepoFullName(String repoFullName) { this.repoFullName = repoFullName; }

    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
