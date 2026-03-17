package com.eureka.session.model.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for PUT /orgs/{orgId}/teams/{teamId}/projects/{projectId}/context/{contextType}
 *
 * The orchestrator sends the raw (uncompressed) summary and fingerprint.
 * The session service compresses them before writing to DynamoDB, matching the
 * existing pattern used for chat_history in sessions.
 */
public class StoreContextRequest {

    /**
     * LLM-generated summary text.
     * For README: full prose summary — no word/length cap; store as much context as available.
     * For STRUCTURE: JSON string with top_level_dirs, entry_points, key_files, etc.
     * Compressed with gzip before writing to DynamoDB (stays well under 400 KB item limit).
     */
    @NotBlank(message = "summary is required")
    @Size(max = 2_097_152, message = "summary must be ≤ 2 MB")
    private String summary;

    /**
     * Raw text used for future change-detection (difflib on the Python side).
     * For README: raw README text (up to 500 KB).
     * For STRUCTURE: newline-separated sorted file paths.
     */
    @NotBlank(message = "fingerprint is required")
    @Size(max = 524_288, message = "fingerprint must be ≤ 512 KB")
    private String fingerprint;

    /** SHA-256 hex of the raw fingerprint text. Computed by orchestrator. */
    @NotBlank(message = "content_hash is required")
    @JsonProperty("content_hash")
    private String contentHash;

    /** e.g. "owner/repo" */
    @NotBlank(message = "repo_full_name is required")
    @JsonProperty("repo_full_name")
    private String repoFullName;

    /** git ref / branch name */
    @NotBlank(message = "branch is required")
    private String branch;

    // ── Getters / setters ────────────────────────────────────────────────────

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
}
