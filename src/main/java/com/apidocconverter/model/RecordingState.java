package com.apidocconverter.model;

/**
 * Represents the current state of the traffic recorder.
 */
public enum RecordingState {
    STOPPED("Stopped"),
    RECORDING("Recording"),
    PAUSED("Paused");

    private final String displayName;

    RecordingState(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
