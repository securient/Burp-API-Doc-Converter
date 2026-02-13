package com.apidocconverter.analyzer;

import burp.api.montoya.http.message.HttpHeader;
import burp.api.montoya.http.message.requests.HttpRequest;
import com.apidocconverter.model.AuthInfo;
import com.apidocconverter.model.AuthInfo.AuthType;

import java.util.*;

/**
 * Detects authentication schemes from HTTP request headers and query parameters.
 * 
 * Supported schemes:
 * - Cookie-based sessions
 * - Bearer token (Authorization: Bearer ...)
 * - Basic auth (Authorization: Basic ...)
 * - API key in header (X-API-Key, X-Auth-Token, etc.)
 * - API key in query parameter (api_key, access_token, etc.)
 * - CSRF tokens (X-CSRF-Token, X-XSRF-Token)
 */
public class AuthDetector {

    // Headers that indicate API key authentication
    private static final Set<String> API_KEY_HEADERS = new HashSet<>(Arrays.asList(
            "x-api-key",
            "x-auth-token",
            "x-access-token",
            "api-key",
            "apikey",
            "x-apikey",
            "x-token",
            "x-auth",
            "x-session-token"
    ));

    // Query parameter names that indicate API key authentication
    private static final Set<String> API_KEY_QUERY_PARAMS = new HashSet<>(Arrays.asList(
            "api_key",
            "apikey",
            "api-key",
            "access_token",
            "token",
            "auth_token",
            "key",
            "api_token"
    ));

    // Headers that indicate CSRF protection
    private static final Set<String> CSRF_HEADERS = new HashSet<>(Arrays.asList(
            "x-csrf-token",
            "x-xsrf-token",
            "x-csrftoken",
            "csrf-token",
            "x-requested-with"
    ));

    // Standard headers to skip when looking for API key headers
    private static final Set<String> STANDARD_HEADERS = new HashSet<>(Arrays.asList(
            "host", "user-agent", "accept", "accept-language", "accept-encoding",
            "connection", "content-type", "content-length", "origin", "referer",
            "sec-fetch-dest", "sec-fetch-mode", "sec-fetch-site", "sec-ch-ua",
            "sec-ch-ua-mobile", "sec-ch-ua-platform", "pragma", "cache-control",
            "upgrade-insecure-requests", "dnt", "te", "if-modified-since",
            "if-none-match", "range"
    ));

    /**
     * Analyzes an HTTP request and returns detected authentication info.
     */
    public AuthInfo detect(HttpRequest request) {
        AuthInfo authInfo = new AuthInfo();

        List<HttpHeader> headers = request.headers();

        for (HttpHeader header : headers) {
            String name = header.name().toLowerCase();
            String value = header.value();

            // Check Cookie header
            if ("cookie".equals(name) && value != null && !value.isEmpty()) {
                authInfo.addAuthType(AuthType.COOKIE_SESSION);
            }

            // Check Authorization header
            if ("authorization".equals(name) && value != null) {
                if (value.toLowerCase().startsWith("bearer ")) {
                    authInfo.addAuthType(AuthType.BEARER_TOKEN);
                } else if (value.toLowerCase().startsWith("basic ")) {
                    authInfo.addAuthType(AuthType.BASIC_AUTH);
                }
            }

            // Check for CSRF tokens
            if (CSRF_HEADERS.contains(name)) {
                authInfo.addAuthType(AuthType.CSRF_TOKEN);
                authInfo.addCsrfHeaderName(header.name());
            }

            // Check for API key headers
            if (API_KEY_HEADERS.contains(name)) {
                authInfo.addAuthType(AuthType.API_KEY_HEADER);
                authInfo.setApiKeyHeaderName(header.name());
            }
        }

        // Check query parameters for API keys
        detectApiKeyQueryParams(request, authInfo);

        // If no auth detected, mark as NONE
        if (!authInfo.hasAuth()) {
            authInfo.addAuthType(AuthType.NONE);
        }

        return authInfo;
    }

    private void detectApiKeyQueryParams(HttpRequest request, AuthInfo authInfo) {
        String path = request.path();
        int queryIdx = path.indexOf('?');
        if (queryIdx < 0) return;

        String queryString = path.substring(queryIdx + 1);
        String[] pairs = queryString.split("&");

        for (String pair : pairs) {
            String[] parts = pair.split("=", 2);
            String name = parts[0].toLowerCase();

            if (API_KEY_QUERY_PARAMS.contains(name)) {
                authInfo.addAuthType(AuthType.API_KEY_QUERY);
                authInfo.setApiKeyQueryParamName(parts[0]);
                break;
            }
        }
    }
}
