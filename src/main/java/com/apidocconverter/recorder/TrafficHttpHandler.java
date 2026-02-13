package com.apidocconverter.recorder;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.handler.*;
import burp.api.montoya.http.message.requests.HttpRequest;

import static burp.api.montoya.http.handler.RequestToBeSentAction.continueWith;
import static burp.api.montoya.http.handler.ResponseReceivedAction.continueWith;

/**
 * Burp HTTP handler that captures all HTTP traffic and delegates to TrafficRecorder
 * when recording is active and the URL is in scope.
 */
public class TrafficHttpHandler implements HttpHandler {

    private final MontoyaApi api;
    private final TrafficRecorder recorder;

    public TrafficHttpHandler(MontoyaApi api, TrafficRecorder recorder) {
        this.api = api;
        this.recorder = recorder;
    }

    @Override
    public RequestToBeSentAction handleHttpRequestToBeSent(HttpRequestToBeSent requestToBeSent) {
        // We don't modify requests, just pass through
        return continueWith(requestToBeSent);
    }

    @Override
    public ResponseReceivedAction handleHttpResponseReceived(HttpResponseReceived responseReceived) {
        try {
            if (recorder.isRecording()) {
                HttpRequest request = responseReceived.initiatingRequest();
                String url = request.url();

                if (api.scope().isInScope(url)) {
                    recorder.record(request, responseReceived);
                }
            }
        } catch (Exception e) {
            api.logging().logToError("[API Doc Converter] Error in HTTP handler: " + e.getMessage());
        }

        // Never modify the response
        return continueWith(responseReceived);
    }
}
