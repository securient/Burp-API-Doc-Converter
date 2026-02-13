package com.apidocconverter.ui;

import com.apidocconverter.model.RecordingState;
import com.apidocconverter.recorder.TrafficRecorder;

import javax.swing.*;
import java.awt.*;

/**
 * Toolbar panel with Start/Stop/Pause recording buttons, export controls,
 * and status indicators.
 */
public class ToolbarPanel extends JPanel {

    private static final String ALL_HOSTS = "All Hosts";

    private final JButton startButton;
    private final JButton pauseButton;
    private final JButton stopButton;
    private final JButton clearButton;
    private final JButton exportButton;
    private final JComboBox<String> exportFormatCombo;
    private final JComboBox<String> hostFilterCombo;
    private final JLabel statusLabel;
    private final JLabel endpointCountLabel;
    private final JLabel hostCountLabel;

    private ExportListener exportListener;
    private HostFilterListener hostFilterListener;
    private volatile boolean suppressHostFilterEvents = false;

    public interface ExportListener {
        void onExport(String format);
    }

    public interface HostFilterListener {
        void onHostFilterChanged(String selectedHost);
    }

    public ToolbarPanel(TrafficRecorder recorder) {
        setLayout(new BorderLayout());

        // Top row: recording controls
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));

        startButton = new JButton("\u25B6 Start Recording");
        startButton.setToolTipText("Start recording in-scope HTTP traffic");
        startButton.addActionListener(e -> {
            if (recorder.getState() == RecordingState.PAUSED) {
                recorder.resumeRecording();
            } else {
                recorder.startRecording();
            }
            updateButtonStates(recorder.getState());
        });

        pauseButton = new JButton("\u23F8 Pause");
        pauseButton.setToolTipText("Pause recording");
        pauseButton.setEnabled(false);
        pauseButton.addActionListener(e -> {
            recorder.pauseRecording("Manually paused");
            updateButtonStates(recorder.getState());
        });

        stopButton = new JButton("\u23F9 Stop");
        stopButton.setToolTipText("Stop recording (data is preserved)");
        stopButton.setEnabled(false);
        stopButton.addActionListener(e -> {
            recorder.stopRecording();
            updateButtonStates(recorder.getState());
        });

        clearButton = new JButton("\u2716 Clear");
        clearButton.setToolTipText("Clear all captured data");
        clearButton.addActionListener(e -> {
            int confirm = JOptionPane.showConfirmDialog(
                    this, "Clear all captured endpoint data?",
                    "Confirm Clear", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                recorder.stopRecording();
                recorder.clearData();
                updateButtonStates(recorder.getState());
            }
        });

        statusLabel = new JLabel("Status: Stopped");
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD));

        controlPanel.add(startButton);
        controlPanel.add(pauseButton);
        controlPanel.add(stopButton);
        controlPanel.add(Box.createHorizontalStrut(16));
        controlPanel.add(clearButton);
        controlPanel.add(Box.createHorizontalStrut(24));
        controlPanel.add(statusLabel);

        // Bottom row: host filter, export controls, and stats
        JPanel exportPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));

        hostFilterCombo = new JComboBox<>(new String[]{ALL_HOSTS});
        hostFilterCombo.setToolTipText("Filter endpoints by host (also controls which host is exported)");
        hostFilterCombo.addActionListener(e -> {
            if (!suppressHostFilterEvents && hostFilterListener != null) {
                String selected = (String) hostFilterCombo.getSelectedItem();
                hostFilterListener.onHostFilterChanged(
                        ALL_HOSTS.equals(selected) ? null : selected);
            }
        });

        exportFormatCombo = new JComboBox<>(new String[]{
                "OpenAPI 3.0 (JSON)",
                "OpenAPI 3.0 (YAML)",
                "Postman Collection v2.1",
                "GraphQL Schema (SDL)"
        });

        exportButton = new JButton("Export");
        exportButton.setToolTipText("Export captured data for the selected host in the selected format");
        exportButton.addActionListener(e -> {
            if (exportListener != null) {
                exportListener.onExport((String) exportFormatCombo.getSelectedItem());
            }
        });

        endpointCountLabel = new JLabel("Endpoints: 0");
        hostCountLabel = new JLabel("Hosts: 0");

        exportPanel.add(new JLabel("Host:"));
        exportPanel.add(hostFilterCombo);
        exportPanel.add(Box.createHorizontalStrut(12));
        exportPanel.add(new JLabel("Export as:"));
        exportPanel.add(exportFormatCombo);
        exportPanel.add(exportButton);
        exportPanel.add(Box.createHorizontalStrut(24));
        exportPanel.add(endpointCountLabel);
        exportPanel.add(Box.createHorizontalStrut(12));
        exportPanel.add(hostCountLabel);

        // Combine rows
        JPanel container = new JPanel();
        container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));
        container.add(controlPanel);
        container.add(new JSeparator(SwingConstants.HORIZONTAL));
        container.add(exportPanel);

        add(container, BorderLayout.CENTER);
    }

    /**
     * Updates button enabled states based on the current recording state.
     */
    public void updateButtonStates(RecordingState state) {
        SwingUtilities.invokeLater(() -> {
            switch (state) {
                case STOPPED:
                    startButton.setEnabled(true);
                    startButton.setText("\u25B6 Start Recording");
                    pauseButton.setEnabled(false);
                    stopButton.setEnabled(false);
                    statusLabel.setText("Status: Stopped");
                    statusLabel.setForeground(Color.DARK_GRAY);
                    break;
                case RECORDING:
                    startButton.setEnabled(false);
                    pauseButton.setEnabled(true);
                    stopButton.setEnabled(true);
                    statusLabel.setText("Status: Recording...");
                    statusLabel.setForeground(new Color(0, 128, 0));
                    break;
                case PAUSED:
                    startButton.setEnabled(true);
                    startButton.setText("\u25B6 Resume");
                    pauseButton.setEnabled(false);
                    stopButton.setEnabled(true);
                    statusLabel.setText("Status: Paused");
                    statusLabel.setForeground(new Color(200, 150, 0));
                    break;
            }
        });
    }

    public void updateStatus(String message) {
        SwingUtilities.invokeLater(() -> statusLabel.setText("Status: " + message));
    }

    public void updateCounts(int endpointCount, int hostCount) {
        SwingUtilities.invokeLater(() -> {
            endpointCountLabel.setText("Endpoints: " + endpointCount);
            hostCountLabel.setText("Hosts: " + hostCount);
        });
    }

    public void setExportListener(ExportListener listener) {
        this.exportListener = listener;
    }

    public void setHostFilterListener(HostFilterListener listener) {
        this.hostFilterListener = listener;
    }

    /**
     * Updates the host filter dropdown with current list of hosts.
     * Preserves the current selection if it still exists.
     */
    public void updateHostList(java.util.List<String> hosts) {
        SwingUtilities.invokeLater(() -> {
            // Check if the list actually changed to avoid unnecessary rebuilds
            boolean changed = false;
            if (hostFilterCombo.getItemCount() != hosts.size() + 1) {
                changed = true;
            } else {
                for (int i = 0; i < hosts.size(); i++) {
                    if (!hosts.get(i).equals(hostFilterCombo.getItemAt(i + 1))) {
                        changed = true;
                        break;
                    }
                }
            }
            if (!changed) return;

            // Suppress action listener events while we rebuild the combo box
            suppressHostFilterEvents = true;
            try {
                String currentSelection = (String) hostFilterCombo.getSelectedItem();
                hostFilterCombo.removeAllItems();
                hostFilterCombo.addItem(ALL_HOSTS);
                for (String host : hosts) {
                    hostFilterCombo.addItem(host);
                }
                // Restore selection
                if (currentSelection != null) {
                    for (int i = 0; i < hostFilterCombo.getItemCount(); i++) {
                        if (currentSelection.equals(hostFilterCombo.getItemAt(i))) {
                            hostFilterCombo.setSelectedIndex(i);
                            return;
                        }
                    }
                }
                hostFilterCombo.setSelectedIndex(0);
            } finally {
                suppressHostFilterEvents = false;
            }
        });
    }

    /**
     * Returns the currently selected host, or null for "All Hosts".
     */
    public String getSelectedHost() {
        String selected = (String) hostFilterCombo.getSelectedItem();
        return ALL_HOSTS.equals(selected) ? null : selected;
    }
}
