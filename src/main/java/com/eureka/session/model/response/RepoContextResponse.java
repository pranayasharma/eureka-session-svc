package com.eureka.session.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Full repo context response — summary is decompressed and returned as plain text.
 * Returned by GET /context/{contextType}
 */
public class RepoContextResponse {

    @JsonProperty("context_type")
    private String contextType;

    /** Decompressed LLM summary (plain text or JSON string). */
    private String summary;

    /** Decompressed raw fingerprint text (for client-side diffing if needed). */
    private String fingerprint;

    @JsonProperty("content_hash")
    private String contentHash;

    @JsonProperty("repo_full_name")
    private String repoFullName;

    private String branch;

    @JsonProperty("compressed_size_bytes")
    private int compressedSizeBytes;

    private int version;

    @JsonProperty("created_at")
    private String createdAt;

    @JsonProperty("updated_at")
    private String updatedAt;

    public RepoContextResponse() {}

    // ── Getters / setters ────────────────────────────────────────────────────

    public String getContextType() { return contextType; }
    public void setContextType(String contextType) { this.contextType = contextType; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public String getFingerprint() { return fingerprint; }
    public void setFingerprint(String fingerprint) { this.fingerprint = fingerprint; }

    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }

    public String getRepoFullName() { return repoFullName; }
    public void setRepoFullName(String repoFullName) { this.repoFullName = repoFullName; }

    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }

    public int getCompressedSizeBytes() { return compressedSizeBytes; }
    public void setCompressedSizeBytes(int compressedSizeBytes) { this.compressedSizeBytes = compressedSizeBytes; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
