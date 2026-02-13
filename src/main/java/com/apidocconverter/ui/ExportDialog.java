package com.apidocconverter.ui;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;

/**
 * File chooser dialog for exporting captured data.
 */
public class ExportDialog {

    /**
     * Shows a file save dialog and returns the selected file, or null if cancelled.
     */
    public static File showExportDialog(Component parent, String format) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export API Documentation");

        String defaultFileName;
        FileNameExtensionFilter filter;

        switch (format) {
            case "OpenAPI 3.0 (JSON)":
                defaultFileName = "openapi-spec.json";
                filter = new FileNameExtensionFilter("JSON Files", "json");
                break;
            case "OpenAPI 3.0 (YAML)":
                defaultFileName = "openapi-spec.yaml";
                filter = new FileNameExtensionFilter("YAML Files", "yaml", "yml");
                break;
            case "Postman Collection v2.1":
                defaultFileName = "postman-collection.json";
                filter = new FileNameExtensionFilter("JSON Files", "json");
                break;
            case "GraphQL Schema (SDL)":
                defaultFileName = "schema.graphql";
                filter = new FileNameExtensionFilter("GraphQL Files", "graphql", "gql");
                break;
            default:
                defaultFileName = "api-export.json";
                filter = new FileNameExtensionFilter("JSON Files", "json");
                break;
        }

        chooser.setSelectedFile(new File(defaultFileName));
        chooser.setFileFilter(filter);

        int result = chooser.showSaveDialog(parent);
        if (result == JFileChooser.APPROVE_OPTION) {
            File file = chooser.getSelectedFile();
            // Add extension if missing
            String path = file.getAbsolutePath();
            String ext = getExtension(defaultFileName);
            if (!path.toLowerCase().endsWith("." + ext)) {
                file = new File(path + "." + ext);
            }
            return file;
        }
        return null;
    }

    private static String getExtension(String filename) {
        int dotIdx = filename.lastIndexOf('.');
        return dotIdx >= 0 ? filename.substring(dotIdx + 1) : "";
    }
}
