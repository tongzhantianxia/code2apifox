package com.jerry.code2apifox.ui;

import com.jerry.code2apifox.settings.AnnotationRule;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;

/**
 * Two-column view over the user's custom annotation rules. Each row shows the
 * annotation and what it maps to; the description column is human readable
 * because a rule can carry several attributes at once.
 */
public class AnnotationRuleTableModel extends AbstractTableModel {

    private static final String[] COLUMNS = {"注解", "用途", "映射说明"};

    private final List<AnnotationRule> rules;

    public AnnotationRuleTableModel(List<AnnotationRule> source) {
        this.rules = new ArrayList<>(source);
    }

    @Override
    public int getRowCount() {
        return rules.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return columnIndex == 0;
    }

    @Override
    public Object getValueAt(int row, int column) {
        AnnotationRule rule = rules.get(row);
        return switch (column) {
            case 0 -> rule.annotation == null ? "" : rule.annotation;
            case 1 -> targetLabel(rule.target);
            default -> rule.describe();
        };
    }

    @Override
    public void setValueAt(Object value, int row, int column) {
        if (column == 0) {
            rules.get(row).annotation = String.valueOf(value).trim();
            fireTableRowsUpdated(row, row);
        }
    }

    private static String targetLabel(String target) {
        if (target == null) {
            return "路由";
        }
        return switch (target) {
            case "route" -> "路由";
            case "controller" -> "控制器";
            case "param" -> "参数";
            case "body" -> "请求体";
            case "description" -> "描述";
            case "tag" -> "分组";
            case "ignore" -> "忽略";
            case "required" -> "必填";
            default -> target;
        };
    }

    public List<AnnotationRule> snapshot() {
        List<AnnotationRule> copy = new ArrayList<>(rules.size());
        for (AnnotationRule rule : rules) {
            copy.add(rule.copy());
        }
        return copy;
    }

    public void addRule(AnnotationRule rule) {
        rules.add(rule);
        int row = rules.size() - 1;
        fireTableRowsInserted(row, row);
    }

    public void removeRow(int row) {
        if (row < 0 || row >= rules.size()) {
            return;
        }
        rules.remove(row);
        fireTableRowsDeleted(row, row);
    }

    public AnnotationRule getRow(int row) {
        return row >= 0 && row < rules.size() ? rules.get(row) : null;
    }

    public void replaceAll(List<AnnotationRule> newRules) {
        rules.clear();
        if (newRules != null) {
            rules.addAll(newRules);
        }
        fireTableDataChanged();
    }
}
