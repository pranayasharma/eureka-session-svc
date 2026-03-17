package com.eureka.session.model;

import com.fasterxml.jackson.annotation.JsonValue;

public enum TaskStatus {

    QUEUED("queued"),
    PROCESSING("processing"),
    COMPLETE("complete"),
    FAILED("failed");

    private final String value;

    TaskStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    public static TaskStatus fromValue(String value) {
        for (TaskStatus s : values()) {
            if (s.value.equalsIgnoreCase(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("Unknown task status: " + value);
    }
}
