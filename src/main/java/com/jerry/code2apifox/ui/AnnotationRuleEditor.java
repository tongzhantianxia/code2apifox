package com.jerry.code2apifox.ui;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.jerry.code2apifox.settings.AnnotationRule;
import org.jetbrains.annotations.Nullable;

import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Editors for one {@link AnnotationRule}. Only the attributes relevant to the
 * chosen target are enabled so the dialog stays approachable.
 */
public class AnnotationRuleEditor extends DialogWrapper {

    private static final String[] TARGETS = {
            "route", "controller", "param", "body", "description", "tag", "ignore", "required"
    };
    private static final String[] TARGET_LABELS = {
            "路由（匹配 URL 与 HTTP 方法）", "控制器（类级标记）", "参数（单个参数绑定）",
            "请求体（整个 Body）", "描述（方法/document 文本）", "分组（Tag）",
            "忽略（不生成该字段/方法）", "必填（参数必填）"
    };
    private static final String[] METHODS = {"", "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS"};
    private static final String[] PARAM_IN = {"", "query", "path", "header", "cookie", "body"};

    private final AnnotationRule working;
    private final boolean editingExisting;

    private final JBTextField annotationField = new JBTextField();
    private final ComboBox<String> targetBox = new ComboBox<>(TARGET_LABELS);
    private final JBTextField pathAttributeField = new JBTextField();
    private final ComboBox<String> httpMethodBox = new ComboBox<>(METHODS);
    private final JBTextField httpMethodAttributeField = new JBTextField();
    private final JBTextField httpMethodEnumPrefixField = new JBTextField();
    private final ComboBox<String> paramInBox = new ComboBox<>(PARAM_IN);
    private final JBTextField nameAttributeField = new JBTextField();
    private final JBTextField requiredAttributeField = new JBTextField();
    private final JBTextField descriptionAttributeField = new JBTextField();
    private final JCheckBox classLevelBox = new JCheckBox("类级注解（用于识别控制器类型）");

    public AnnotationRuleEditor(@Nullable Project project, AnnotationRule rule, boolean editingExisting) {
        super(project, true);
        this.working = rule == null ? new AnnotationRule() : rule.copy();
        this.editingExisting = editingExisting;
        setTitle(editingExisting ? "编辑注解规则" : "新建注解规则");
        setOKButtonText("确定");
        load();
        init();
    }

    private void load() {
        if (working.annotation != null) {
            annotationField.setText(working.annotation);
        }
        if (working.target != null) {
            for (int i = 0; i < TARGETS.length; i++) {
                if (TARGETS[i].equals(working.target)) {
                    targetBox.setSelectedIndex(i);
                    break;
                }
            }
        }
        pathAttributeField.setText(working.pathAttribute);
        httpMethodAttributeField.setText(working.httpMethodAttribute);
        httpMethodEnumPrefixField.setText(working.httpMethodEnumPrefix);
        if (working.httpMethod != null && !working.httpMethod.isBlank()) {
            httpMethodBox.setSelectedItem(working.httpMethod.toUpperCase());
        }
        if (working.paramIn != null) {
            paramInBox.setSelectedItem(working.paramIn);
        }
        nameAttributeField.setText(working.nameAttribute);
        requiredAttributeField.setText(working.requiredAttribute);
        descriptionAttributeField.setText(working.descriptionAttribute);
        classLevelBox.setSelected(working.classLevel);
    }

    private void apply() {
        working.annotation = text(annotationField);
        int index = targetBox.getSelectedIndex();
        working.target = index >= 0 ? TARGETS[index] : "route";
        working.pathAttribute = text(pathAttributeField);
        Object verb = httpMethodBox.getSelectedItem();
        working.httpMethod = verb == null ? "" : verb.toString();
        working.httpMethodAttribute = text(httpMethodAttributeField);
        working.httpMethodEnumPrefix = text(httpMethodEnumPrefixField);
        Object in = paramInBox.getSelectedItem();
        working.paramIn = in == null ? "" : in.toString();
        working.nameAttribute = text(nameAttributeField);
        working.requiredAttribute = text(requiredAttributeField);
        working.descriptionAttribute = text(descriptionAttributeField);
        working.classLevel = classLevelBox.isSelected();
    }

    private static String text(JBTextField field) {
        String value = field.getText();
        return value == null ? "" : value.trim();
    }

    public AnnotationRule result() {
        return working;
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        annotationField.getEmptyText().setText("例如 GetMapping 或 com.acme.MyRoute");
        pathAttributeField.getEmptyText().setText("默认 value，多个路径属性用逗号分隔");
        httpMethodAttributeField.getEmptyText().setText("如 method");
        httpMethodEnumPrefixField.getEmptyText().setText("如 RequestMethod.");
        nameAttributeField.getEmptyText().setText("如 name");
        requiredAttributeField.getEmptyText().setText("如 required");
        descriptionAttributeField.getEmptyText().setText("如 value");

        JPanel panel = FormBuilder.createFormBuilder()
                .addLabeledComponent(new JBLabel("注解名："), annotationField)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>填写简单名（如 GetMapping）或全限定名。"
                                + "简单名会自动匹配任意包下的同名注解。</font></html>"))
                .addLabeledComponent(new JBLabel("用途："), targetBox)
                .addComponentToRightColumn(new JBLabel(" "))
                .addLabeledComponent(new JBLabel("路径属性："), pathAttributeField)
                .addLabeledComponent(new JBLabel("类级注解："), classLevelBox)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>任何路径注解写在类上都会自动作为前缀，"
                                + "无需勾选此项；勾选仅表示该注解通常出现在类上。</font></html>"))
                .addSeparator()
                .addLabeledComponent(new JBLabel("固定 HTTP 方法："), httpMethodBox)
                .addLabeledComponent(new JBLabel("方法属性："), httpMethodAttributeField)
                .addLabeledComponent(new JBLabel("枚举前缀："), httpMethodEnumPrefixField)
                .addSeparator()
                .addLabeledComponent(new JBLabel("参数位置："), paramInBox)
                .addLabeledComponent(new JBLabel("名称属性："), nameAttributeField)
                .addLabeledComponent(new JBLabel("必填属性："), requiredAttributeField)
                .addLabeledComponent(new JBLabel("描述属性："), descriptionAttributeField)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        panel.setPreferredSize(new java.awt.Dimension(JBUI.scale(560), JBUI.scale(460)));
        return panel;
    }

    @Override
    protected void doOKAction() {
        if (annotationField.getText() == null || annotationField.getText().isBlank()) {
            annotationField.requestFocusInWindow();
            return;
        }
        apply();
        super.doOKAction();
    }
}
