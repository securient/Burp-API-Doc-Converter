package com.apidocconverter.recorder;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.handler.*;
import burp.api.montoya.http.message.requests.HttpRequest;

import static burp.api.montoya.http.handler.RequestToBeSentAction.continueWith;
import static burp.api.montoya.http.handler.ResponseReceivedAction.continueWith;

/**
 * Burp HTTP handler that captures all HTTP traffic and delegates to TrafficRecorder
 * when recording is active and the URL is in scope.
 *
 * CRITICAL: This handler runs on Burp's HTTP processing thread. It must return
 * as fast as possible. All heavy work is delegated to the recorder's background
 * thread pool via enqueueRecord().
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
        return continueWith(requestToBeSent);
    }

    @Override
    public ResponseReceivedAction handleHttpResponseReceived(HttpResponseReceived responseReceived) {
        try {
            if (recorder.isRecording()) {
                HttpRequest request = responseReceived.initiatingRequest();
                String url = request.url();

                if (api.scope().isInScope(url)) {
                    // Extract data we need NOW (on Burp's thread) since the
                    // request/response objects may not be safe to access later.
                    // bodyToString() is called once here, not multiple times later.
                    String requestBody = request.bodyToString();
                    String responseBody = responseReceived.bodyToString();

                    recorder.enqueueRecord(request, responseReceived, requestBody, responseBody);
                }
            }
        } catch (Exception e) {
            // Never let an exception escape -- it would break Burp's proxy pipeline
            try {
                api.logging().logToError("[API Doc Converter] Error in HTTP handler: " + e.getMessage());
            } catch (Exception ignored) {
            }
        }

        return continueWith(responseReceived);
    }
}
