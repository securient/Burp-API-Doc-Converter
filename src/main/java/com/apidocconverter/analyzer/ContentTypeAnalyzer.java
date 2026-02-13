package com.apidocconverter.analyzer;

/**
 * Parses and categorizes HTTP Content-Type headers.
 */
public class ContentTypeAnalyzer {

    /**
     * Extracts the MIME type from a Content-Type header value,
     * stripping parameters like charset.
     */
    public String extractMimeType(String contentType) {
        if (contentType == null || contentType.isEmpty()) {
            return null;
        }
        String ct = contentType.trim();
        int semicolonIdx = ct.indexOf(';');
        if (semicolonIdx >= 0) {
            ct = ct.substring(0, semicolonIdx).trim();
        }
        return ct.toLowerCase();
    }

    /**
     * Returns true if the content type indicates JSON.
     */
    public boolean isJsonContentType(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.equals("application/json")
                || mimeType.endsWith("+json")
                || mimeType.equals("text/json");
    }

    /**
     * Returns true if the content type indicates URL-encoded form data.
     */
    public boolean isFormUrlEncoded(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.equals("application/x-www-form-urlencoded");
    }

    /**
     * Returns true if the content type indicates multipart form data.
     */
    public boolean isMultipartFormData(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.startsWith("multipart/form-data");
    }

    /**
     * Returns true if the content type indicates XML.
     */
    public boolean isXmlContentType(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.equals("application/xml")
                || mimeType.equals("text/xml")
                || mimeType.endsWith("+xml");
    }

    /**
     * Returns true if the content type indicates HTML.
     */
    public boolean isHtmlContentType(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.equals("text/html") || mimeType.equals("application/xhtml+xml");
    }

    /**
     * Returns a user-friendly display name for a MIME type.
     */
    public String getDisplayName(String mimeType) {
        if (mimeType == null) return "unknown";
        switch (mimeType) {
            case "application/json": return "JSON";
            case "application/xml": return "XML";
            case "text/xml": return "XML";
            case "text/html": return "HTML";
            case "text/plain": return "Plain Text";
            case "application/x-www-form-urlencoded": return "Form URL-Encoded";
            case "multipart/form-data": return "Multipart";
            default:
                if (mimeType.endsWith("+json")) return "JSON (" + mimeType + ")";
                if (mimeType.endsWith("+xml")) return "XML (" + mimeType + ")";
                return mimeType;
        }
    }
}
