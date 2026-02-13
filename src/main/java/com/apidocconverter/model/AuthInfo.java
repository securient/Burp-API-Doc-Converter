package com.apidocconverter.model;

import java.util.*;

/**
 * Tracks authentication schemes detected for an endpoint.
 */
public class AuthInfo {

    public enum AuthType {
        NONE("None"),
        COOKIE_SESSION("Cookie Session"),
        BEARER_TOKEN("Bearer Token"),
        BASIC_AUTH("Basic Auth"),
        API_KEY_HEADER("API Key (Header)"),
        API_KEY_QUERY("API Key (Query)"),
        CSRF_TOKEN("CSRF Token");

        private final String displayName;

        AuthType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final Set<AuthType> detectedTypes = new LinkedHashSet<>();
    private String apiKeyHeaderName;
    private String apiKeyQueryParamName;
    private final Set<String> csrfHeaderNames = new LinkedHashSet<>();

    public void addAuthType(AuthType type) {
        detectedTypes.add(type);
    }

    public Set<AuthType> getDetectedTypes() {
        return Collections.unmodifiableSet(detectedTypes);
    }

    public boolean hasAuth() {
        return !detectedTypes.isEmpty() && !(detectedTypes.size() == 1 && detectedTypes.contains(AuthType.NONE));
    }

    public String getApiKeyHeaderName() {
        return apiKeyHeaderName;
    }

    public void setApiKeyHeaderName(String apiKeyHeaderName) {
        this.apiKeyHeaderName = apiKeyHeaderName;
    }

    public String getApiKeyQueryParamName() {
        return apiKeyQueryParamName;
    }

    public void setApiKeyQueryParamName(String apiKeyQueryParamName) {
        this.apiKeyQueryParamName = apiKeyQueryParamName;
    }

    public Set<String> getCsrfHeaderNames() {
        return Collections.unmodifiableSet(csrfHeaderNames);
    }

    public void addCsrfHeaderName(String name) {
        csrfHeaderNames.add(name);
    }

    /**
     * Merges another AuthInfo into this one.
     */
    public void merge(AuthInfo other) {
        detectedTypes.addAll(other.detectedTypes);
        if (other.apiKeyHeaderName != null) {
            this.apiKeyHeaderName = other.apiKeyHeaderName;
        }
        if (other.apiKeyQueryParamName != null) {
            this.apiKeyQueryParamName = other.apiKeyQueryParamName;
        }
        csrfHeaderNames.addAll(other.csrfHeaderNames);
    }

    /**
     * Returns a concise display string for the UI table.
     */
    public String toDisplayString() {
        if (detectedTypes.isEmpty()) {
            return "None";
        }
        List<String> parts = new ArrayList<>();
        for (AuthType type : detectedTypes) {
            if (type != AuthType.NONE) {
                parts.add(type.getDisplayName());
            }
        }
        return parts.isEmpty() ? "None" : String.join(", ", parts);
    }
}
