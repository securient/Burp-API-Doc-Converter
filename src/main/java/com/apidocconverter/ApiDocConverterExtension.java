package com.apidocconverter;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;
import com.apidocconverter.recorder.ScopeChangeMonitor;
import com.apidocconverter.recorder.TrafficHttpHandler;
import com.apidocconverter.recorder.TrafficRecorder;
import com.apidocconverter.ui.MainTab;

/**
 * Burp Suite extension entry point.
 * 
 * API Doc Converter passively records in-scope HTTP traffic, infers schemas,
 * detects authentication, handles GraphQL, and exports OpenAPI 3.0.3,
 * Postman Collection, and GraphQL SDL specifications.
 * 
 * Uses the Montoya API (modern Burp extension API).
 */
public class ApiDocConverterExtension implements BurpExtension {

    private MainTab mainTab;

    @Override
    public void initialize(MontoyaApi api) {
        // Set extension name
        api.extension().setName("API Doc Converter");

        // Log startup
        api.logging().logToOutput("API Doc Converter v1.0.0 loading...");

        // Create the traffic recorder (core engine)
        TrafficRecorder recorder = new TrafficRecorder(api);

        // Create and register the HTTP handler (captures all traffic)
        TrafficHttpHandler httpHandler = new TrafficHttpHandler(api, recorder);
        api.http().registerHttpHandler(httpHandler);

        // Create and register the scope change monitor
        ScopeChangeMonitor scopeMonitor = new ScopeChangeMonitor(recorder);
        api.scope().registerScopeChangeHandler(scopeMonitor);

        // Create and register the UI tab
        mainTab = new MainTab(recorder);
        api.userInterface().registerSuiteTab("API Doc Converter", mainTab);

        // Register extension unload handler
        api.extension().registerUnloadingHandler(() -> {
            api.logging().logToOutput("API Doc Converter unloading...");
            if (mainTab != null) {
                mainTab.dispose();
            }
            recorder.stopRecording();
            recorder.shutdown();
        });

        api.logging().logToOutput("API Doc Converter v1.0.0 loaded successfully!");
        api.logging().logToOutput("  - Add targets to scope, then click 'Start Recording' in the extension tab.");
        api.logging().logToOutput("  - Browse the target application to capture API traffic.");
        api.logging().logToOutput("  - Export as OpenAPI 3.0, Postman Collection, or GraphQL SDL.");
    }
}
