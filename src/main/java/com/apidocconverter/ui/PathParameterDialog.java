package com.apidocconverter.ui;

import com.apidocconverter.analyzer.PathParameterizer;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Dialog for viewing and editing path parameter templates.
 * Users can override the automatic parameterization.
 */
public class PathParameterDialog extends JDialog {

    private final PathParameterizer pathParameterizer;
    private final OverrideTableModel tableModel;

    public PathParameterDialog(Frame parent, PathParameterizer pathParameterizer) {
        super(parent, "Path Parameter Configuration", true);
        this.pathParameterizer = pathParameterizer;
        this.tableModel = new OverrideTableModel();

        initUI();
        loadData();

        setSize(700, 450);
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout(8, 8));

        // Info label
        JLabel infoLabel = new JLabel(
                "<html><b>Path Parameter Overrides</b><br>"
                        + "Add path prefix -> template mappings to override automatic parameterization.<br>"
                        + "Example: /api/users/ -> /api/users/{userId}/</html>"
        );
        infoLabel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        add(infoLabel, BorderLayout.NORTH);

        // Table
        JTable table = new JTable(tableModel);
        table.getColumnModel().getColumn(0).setPreferredWidth(300);
        table.getColumnModel().getColumn(1).setPreferredWidth(300);
        JScrollPane scrollPane = new JScrollPane(table);
        add(scrollPane, BorderLayout.CENTER);

        // Buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));

        JButton addButton = new JButton("Add Override");
        addButton.addActionListener(e -> {
            String prefix = JOptionPane.showInputDialog(this, "Path prefix (e.g., /api/users/):");
            if (prefix != null && !prefix.isEmpty()) {
                String template = JOptionPane.showInputDialog(this,
                        "Template (e.g., /api/users/{userId}):");
                if (template != null && !template.isEmpty()) {
                    pathParameterizer.addOverride(prefix, template);
                    loadData();
                }
            }
        });

        JButton removeButton = new JButton("Remove Selected");
        removeButton.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) {
                String prefix = (String) tableModel.getValueAt(row, 0);
                pathParameterizer.removeOverride(prefix);
                loadData();
            }
        });

        JButton closeButton = new JButton("Close");
        closeButton.addActionListener(e -> dispose());

        buttonPanel.add(addButton);
        buttonPanel.add(removeButton);
        buttonPanel.add(Box.createHorizontalStrut(16));
        buttonPanel.add(closeButton);
        add(buttonPanel, BorderLayout.SOUTH);
    }

    private void loadData() {
        List<String[]> rows = new ArrayList<>();
        for (Map.Entry<String, String> entry : pathParameterizer.getUserOverrides().entrySet()) {
            rows.add(new String[]{entry.getKey(), entry.getValue()});
        }
        tableModel.setData(rows);
    }

    /**
     * Simple table model for override entries.
     */
    private static class OverrideTableModel extends AbstractTableModel {
        private final String[] columns = {"Path Prefix", "Template"};
        private List<String[]> data = new ArrayList<>();

        @Override
        public int getRowCount() {
            return data.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            return data.get(rowIndex)[columnIndex];
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return false;
        }

        void setData(List<String[]> newData) {
            this.data = newData;
            fireTableDataChanged();
        }
    }
}
