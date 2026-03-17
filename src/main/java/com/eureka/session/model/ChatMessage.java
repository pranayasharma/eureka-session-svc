package com.eureka.session.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class ChatMessage {

    @NotBlank
    @Pattern(regexp = "^(user|assistant|system)$", message = "role must be user, assistant, or system")
    private String role;

    @NotBlank
    private String content;

    public ChatMessage() {}

    public ChatMessage(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
