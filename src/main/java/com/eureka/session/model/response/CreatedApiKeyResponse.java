package com.eureka.session.model.response;

/**
 * Returned only once when a key is first created.
 * Contains the plain-text key which must be shown to the user immediately
 * and is never stored or returned again.
 */
public class CreatedApiKeyResponse extends ApiKeyResponse {

    /** Plain-text key — shown ONCE. Null in all subsequent responses. */
    private String plainText;

    public CreatedApiKeyResponse() {}

    public CreatedApiKeyResponse(String keyId, String keyPrefix, String name,
                                  String projectId, String createdAt,
                                  String expiresAt, String plainText) {
        super(keyId, keyPrefix, name, projectId, createdAt, null, expiresAt, false);
        this.plainText = plainText;
    }

    public String getPlainText()          { return plainText; }
    public void   setPlainText(String v)  { this.plainText = v; }
}
