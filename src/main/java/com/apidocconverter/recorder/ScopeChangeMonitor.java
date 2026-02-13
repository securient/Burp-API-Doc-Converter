package com.apidocconverter.recorder;

import burp.api.montoya.scope.ScopeChange;
import burp.api.montoya.scope.ScopeChangeHandler;

/**
 * Monitors scope changes in Burp Suite and notifies the TrafficRecorder
 * when a tracked host is removed from scope.
 */
public class ScopeChangeMonitor implements ScopeChangeHandler {

    private final TrafficRecorder recorder;

    public ScopeChangeMonitor(TrafficRecorder recorder) {
        this.recorder = recorder;
    }

    @Override
    public void scopeChanged(ScopeChange scopeChange) {
        recorder.onScopeChanged();
    }
}
