package com.apidocconverter.recorder;

import java.util.*;

/**
 * Filters out static assets (JS, CSS, images, fonts, etc.) from recording.
 */
public class StaticAssetFilter {

    private static final Set<String> STATIC_EXTENSIONS = new HashSet<>(Arrays.asList(
            ".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".svg", ".ico",
            ".woff", ".woff2", ".ttf", ".eot", ".otf",
            ".map", ".br", ".gz",
            ".mp4", ".webm", ".ogg", ".mp3", ".wav",
            ".pdf", ".zip", ".tar", ".rar"
    ));

    private static final Set<String> STATIC_CONTENT_TYPE_PREFIXES = new HashSet<>(Arrays.asList(
            "image/",
            "font/",
            "audio/",
            "video/"
    ));

    private static final Set<String> STATIC_CONTENT_TYPES = new HashSet<>(Arrays.asList(
            "text/css",
            "application/javascript",
            "text/javascript",
            "application/x-javascript",
            "application/font-woff",
            "application/font-woff2",
            "application/vnd.ms-fontobject",
            "application/x-font-ttf",
            "application/x-font-opentype"
    ));

    /**
     * Returns true if the request path indicates a static asset.
     */
    public boolean isStaticAssetPath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        // Strip query string
        int queryIdx = path.indexOf('?');
        String cleanPath = queryIdx >= 0 ? path.substring(0, queryIdx) : path;
        cleanPath = cleanPath.toLowerCase();

        for (String ext : STATIC_EXTENSIONS) {
            if (cleanPath.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true if the response Content-Type indicates a static asset.
     */
    public boolean isStaticAssetContentType(String contentType) {
        if (contentType == null || contentType.isEmpty()) {
            return false;
        }
        String ct = contentType.toLowerCase().trim();
        // Strip parameters (e.g., charset)
        int semicolonIdx = ct.indexOf(';');
        if (semicolonIdx >= 0) {
            ct = ct.substring(0, semicolonIdx).trim();
        }

        if (STATIC_CONTENT_TYPES.contains(ct)) {
            return true;
        }
        for (String prefix : STATIC_CONTENT_TYPE_PREFIXES) {
            if (ct.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true if either the path or content type indicates a static asset.
     */
    public boolean shouldFilter(String path, String responseContentType) {
        return isStaticAssetPath(path) || isStaticAssetContentType(responseContentType);
    }
}
