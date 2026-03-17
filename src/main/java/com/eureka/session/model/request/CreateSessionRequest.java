package com.eureka.session.model.request;

import com.eureka.session.model.ChatMessage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public class CreateSessionRequest {

    @Pattern(regexp = "^[a-zA-Z0-9_-]{1,64}$",
             message = "session_id must be 1-64 alphanumeric, hyphen, or underscore characters")
    private String sessionId;

    @NotEmpty(message = "chat_history must contain at least one message")
    @Size(min = 1)
    @Valid
    private List<ChatMessage> chatHistory;

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public List<ChatMessage> getChatHistory() { return chatHistory; }
    public void setChatHistory(List<ChatMessage> chatHistory) { this.chatHistory = chatHistory; }
}
