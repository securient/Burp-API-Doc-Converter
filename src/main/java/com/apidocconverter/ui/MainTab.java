package com.apidocconverter.ui;

import com.apidocconverter.exporter.GraphQLSchemaExporter;
import com.apidocconverter.exporter.OpenAPIExporter;
import com.apidocconverter.exporter.PostmanExporter;
import com.apidocconverter.model.EndpointData;
import com.apidocconverter.model.RecordingState;
import com.apidocconverter.recorder.TrafficRecorder;

import javax.swing.*;
import javax.swing.event.ListSelectionEvent;
import java.awt.*;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Main extension tab that contains the toolbar, endpoint table, and detail panel.
 * This is registered as a Burp Suite tab.
 */
public class MainTab extends JPanel implements TrafficRecorder.RecordingStateListener {

    private final TrafficRecorder recorder;
    private final ToolbarPanel toolbar;
    private final EndpointTableModel tableModel;
    private final EndpointDetailPanel detailPanel;
    private final JTable endpointTable;
    private Timer refreshTimer;
    private volatile String selectedHost; // null means "All Hosts"
    private volatile int lastRefreshedVersion = -1;

    public MainTab(TrafficRecorder recorder) {
        super(new BorderLayout());
        this.recorder = recorder;

        // Toolbar
        toolbar = new ToolbarPanel(recorder);
        toolbar.setExportListener(this::handleExport);
        toolbar.setHostFilterListener(host -> {
            this.selectedHost = host;
            refreshTable();
        });

        // Table model and table
        tableModel = new EndpointTableModel();
        endpointTable = new JTable(tableModel);
        endpointTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        endpointTable.setAutoCreateRowSorter(true);
        endpointTable.getSelectionModel().addListSelectionListener(this::onEndpointSelected);

        // Set column widths
        endpointTable.getColumnModel().getColumn(0).setPreferredWidth(150);  // Host
        endpointTable.getColumnModel().getColumn(1).setPreferredWidth(60);   // Method
        endpointTable.getColumnModel().getColumn(2).setPreferredWidth(250);  // Path
        endpointTable.getColumnModel().getColumn(3).setPreferredWidth(100);  // Auth
        endpointTable.getColumnModel().getColumn(4).setPreferredWidth(45);   // Hits
        endpointTable.getColumnModel().getColumn(5).setPreferredWidth(120);  // Req CT
        endpointTable.getColumnModel().getColumn(6).setPreferredWidth(120);  // Res CT
        endpointTable.getColumnModel().getColumn(7).setPreferredWidth(55);   // GraphQL

        JScrollPane tableScrollPane = new JScrollPane(endpointTable);

        // Detail panel
        detailPanel = new EndpointDetailPanel();

        // Split pane: table on top, detail on bottom
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                tableScrollPane, detailPanel);
        splitPane.setDividerLocation(300);
        splitPane.setResizeWeight(0.5);

        // Path param config button (small, bottom-right)
        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton pathParamButton = new JButton("Path Parameters...");
        pathParamButton.setToolTipText("Configure path parameter templates");
        pathParamButton.addActionListener(e -> {
            Frame frame = (Frame) SwingUtilities.getWindowAncestor(this);
            PathParameterDialog dialog = new PathParameterDialog(frame, recorder.getPathParameterizer());
            dialog.setVisible(true);
        });
        bottomPanel.add(pathParamButton);

        // Layout
        add(toolbar, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);

        // Register as state listener
        recorder.setStateListener(this);

        // Set up refresh timer (refreshes table every 5 seconds, only when data changes)
        refreshTimer = new Timer(5000, e -> refreshTableIfNeeded());
        refreshTimer.setRepeats(true);
        refreshTimer.start();
    }

    /**
     * Called when the recording state changes.
     */
    @Override
    public void onStateChanged(RecordingState newState, String message) {
        SwingUtilities.invokeLater(() -> {
            toolbar.updateButtonStates(newState);
            if (message != null) {
                toolbar.updateStatus(message);
            }
            refreshTable();

            // Show a dialog for important state changes
            if (newState == RecordingState.PAUSED && message != null
                    && message.contains("removed from scope")) {
                JOptionPane.showMessageDialog(this,
                        message,
                        "Recording Paused",
                        JOptionPane.WARNING_MESSAGE);
            }
        });
    }

    /**
     * Called by the timer. Only refreshes if the data version has changed.
     */
    private void refreshTableIfNeeded() {
        int currentVersion = recorder.getDataVersion();
        if (currentVersion == lastRefreshedVersion) {
            return; // Nothing changed, skip the refresh
        }
        lastRefreshedVersion = currentVersion;
        refreshTable();
    }

    /**
     * Refreshes the endpoint table with current data, filtered by selected host.
     */
    private void refreshTable() {
        List<EndpointData> endpoints = recorder.getEndpointListForHost(selectedHost);
        int selectedRow = endpointTable.getSelectedRow();

        tableModel.updateData(endpoints);

        int totalEndpoints = recorder.getEndpointCount();
        int filteredEndpoints = endpoints.size();
        Set<String> hosts = recorder.getActiveHosts();
        if (selectedHost != null) {
            toolbar.updateCounts(filteredEndpoints, hosts.size());
        } else {
            toolbar.updateCounts(totalEndpoints, hosts.size());
        }

        // Update host dropdown (preserves current selection, suppresses events)
        toolbar.updateHostList(recorder.getActiveHostsSorted());

        // Restore selection
        if (selectedRow >= 0 && selectedRow < tableModel.getRowCount()) {
            endpointTable.setRowSelectionInterval(selectedRow, selectedRow);
        }
    }

    /**
     * Called when a row is selected in the endpoint table.
     */
    private void onEndpointSelected(ListSelectionEvent e) {
        if (e.getValueIsAdjusting()) return;

        int selectedRow = endpointTable.getSelectedRow();
        if (selectedRow >= 0) {
            // Convert from view index to model index (for sorted table)
            int modelRow = endpointTable.convertRowIndexToModel(selectedRow);
            EndpointData endpoint = tableModel.getEndpointAt(modelRow);
            detailPanel.showEndpoint(endpoint);
        } else {
            detailPanel.showEndpoint(null);
        }
    }

    /**
     * Handles export button clicks. Exports only the currently filtered host's data.
     */
    private void handleExport(String format) {
        String hostFilter = toolbar.getSelectedHost();
        List<EndpointData> endpoints = recorder.getEndpointListForHost(hostFilter);
        Set<String> baseUrls = recorder.getBaseUrlsForHost(hostFilter);

        if (endpoints.isEmpty()) {
            String msg = hostFilter != null
                    ? "No endpoints captured for host: " + hostFilter
                    : "No endpoints captured yet. Start recording and browse the target application.";
            JOptionPane.showMessageDialog(this, msg, "No Data", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        File file = ExportDialog.showExportDialog(this, format);
        if (file == null) return; // User cancelled

        try {
            String content;
            String validationSummary = null;
            switch (format) {
                case "OpenAPI 3.0 (JSON)": {
                    OpenAPIExporter exporter = new OpenAPIExporter();
                    content = exporter.exportJson(endpoints, baseUrls);
                    if (exporter.getLastValidationResult() != null) {
                        validationSummary = exporter.getLastValidationResult().toSummary();
                    }
                    break;
                }
                case "OpenAPI 3.0 (YAML)": {
                    OpenAPIExporter exporter = new OpenAPIExporter();
                    content = exporter.exportYaml(endpoints, baseUrls);
                    if (exporter.getLastValidationResult() != null) {
                        validationSummary = exporter.getLastValidationResult().toSummary();
                    }
                    break;
                }
                case "Postman Collection v2.1":
                    content = new PostmanExporter().export(endpoints, baseUrls);
                    break;
                case "GraphQL Schema (SDL)":
                    content = new GraphQLSchemaExporter().export(endpoints);
                    break;
                default:
                    JOptionPane.showMessageDialog(this, "Unknown format: " + format,
                            "Error", JOptionPane.ERROR_MESSAGE);
                    return;
            }

            try (FileWriter writer = new FileWriter(file)) {
                writer.write(content);
            }

            String exportedFor = hostFilter != null ? " (host: " + hostFilter + ")" : " (all hosts)";
            String message = "Exported " + endpoints.size() + " endpoints" + exportedFor
                    + " to:\n" + file.getAbsolutePath();
            if (validationSummary != null && !validationSummary.isEmpty()) {
                message += "\n\nValidation:\n" + validationSummary;
            }
            JOptionPane.showMessageDialog(this, message,
                    "Export Complete", JOptionPane.INFORMATION_MESSAGE);

        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Error writing file: " + ex.getMessage(),
                    "Export Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Called when the extension is being unloaded.
     */
    public void dispose() {
        if (refreshTimer != null) {
            refreshTimer.stop();
        }
    }
}
