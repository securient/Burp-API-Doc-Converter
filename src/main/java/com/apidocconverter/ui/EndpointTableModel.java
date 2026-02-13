package com.apidocconverter.ui;

import com.apidocconverter.model.EndpointData;

import javax.swing.table.AbstractTableModel;
import java.util.*;

/**
 * Table model for displaying captured endpoints in a JTable.
 */
public class EndpointTableModel extends AbstractTableModel {

    private static final String[] COLUMN_NAMES = {
            "Host", "Method", "Path Template", "Auth", "Hits", "Request Content-Type", "Response Content-Type", "GraphQL"
    };

    private static final Class<?>[] COLUMN_CLASSES = {
            String.class, String.class, String.class, String.class, Integer.class, String.class, String.class, Boolean.class
    };

    private final List<EndpointData> endpoints = new ArrayList<>();

    @Override
    public int getRowCount() {
        return endpoints.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMN_NAMES.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMN_NAMES[column];
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return COLUMN_CLASSES[columnIndex];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        if (rowIndex < 0 || rowIndex >= endpoints.size()) return null;
        EndpointData ep = endpoints.get(rowIndex);

        switch (columnIndex) {
            case 0: return ep.getHost() != null ? ep.getHost() : "";
            case 1: return ep.getMethod();
            case 2: return ep.getPathTemplate();
            case 3: return ep.getAuthInfo().toDisplayString();
            case 4: return ep.getHitCount();
            case 5: return String.join(", ", ep.getRequestContentTypes());
            case 6: return String.join(", ", ep.getResponseContentTypes());
            case 7: return ep.isGraphQL();
            default: return null;
        }
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return false;
    }

    /**
     * Updates the table data with a fresh list of endpoints.
     */
    public void updateData(Collection<EndpointData> newEndpoints) {
        endpoints.clear();
        endpoints.addAll(newEndpoints);
        // Sort by path, then method
        endpoints.sort(Comparator.comparing((EndpointData e) -> e.getHost() != null ? e.getHost() : "")
                .thenComparing(EndpointData::getPathTemplate)
                .thenComparing(EndpointData::getMethod));
        fireTableDataChanged();
    }

    /**
     * Returns the endpoint at the given row index.
     */
    public EndpointData getEndpointAt(int rowIndex) {
        if (rowIndex < 0 || rowIndex >= endpoints.size()) return null;
        return endpoints.get(rowIndex);
    }

    /**
     * Returns the number of endpoints.
     */
    public int getEndpointCount() {
        return endpoints.size();
    }
}
