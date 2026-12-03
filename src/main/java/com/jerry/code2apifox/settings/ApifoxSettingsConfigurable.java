package com.jerry.code2apifox.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.JBColor;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.jerry.code2apifox.apifox.ApifoxMetadataClient;
import com.jerry.code2apifox.ui.AnnotationRuleEditor;
import com.jerry.code2apifox.ui.AnnotationRuleTableModel;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import java.awt.BorderLayout;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Settings page: Apifox connection (picked from the live team / project / module
 * tree), generated-document metadata, scan scope and the custom annotation rules
 * that make the scanner adaptable to any framework.
 */
public class ApifoxSettingsConfigurable implements SearchableConfigurable {

    private static final String[] OVERWRITE_BEHAVIORS = {
            "OVERWRITE_EXISTING", "AUTO_MERGE", "KEEP_EXISTING", "CREATE_NEW"
    };

    private final Project project;

    private JBTextField hostField;
    private JBPasswordField tokenField;
    private ComboBox<ApifoxMetadataClient.Option> teamBox;
    private ComboBox<ApifoxMetadataClient.Option> projectBox;
    private ComboBox<ApifoxMetadataClient.Option> moduleBox;
    private JButton refreshButton;
    private JBLabel statusLabel;
    private ComboBox<String> endpointBehaviorBox;
    private ComboBox<String> schemaBehaviorBox;
    private JCheckBox prependBasePathBox;
    private JCheckBox updateFolderBox;

    private JBTextField titleField;
    private JBTextField versionField;

    private JBTextField controllerAnnotationsField;
    private JCheckBox requireControllerBox;
    private JBTextField ignoredFieldsField;
    private JBTextField prefixField;

    private AnnotationRuleTableModel ruleModel;
    private JBTable ruleTable;

    /**
     * Set while combo boxes are filled programmatically, so the selection
     * listeners do not start a reload for every intermediate state.
     */
    private boolean populating;
    /** Bumped on every refresh so late responses cannot overwrite newer ones. */
    private final AtomicInteger loadToken = new AtomicInteger();

    public ApifoxSettingsConfigurable(Project project) {
        this.project = project;
    }

    @Override
    public @NotNull String getId() {
        return "com.jerry.code2apifox.settings";
    }

    @Override
    public @Nls String getDisplayName() {
        return "Code2Apifox";
    }

    @Override
    public @Nullable JComponent createComponent() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Apifox", createApifoxPanel());
        tabs.addTab("文档", createDocumentPanel());
        tabs.addTab("扫描范围", createScopePanel());
        tabs.addTab("自定义注解", createRulePanel());
        reset();
        // Opening the page once is enough to seed the pickers; the refresh button
        // exists for when the project or module was changed inside Apifox since.
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        if (credentials != null && credentials.hasToken()) {
            reloadAll(false);
        }
        return tabs;
    }

    private JPanel createApifoxPanel() {
        hostField = new JBTextField();
        hostField.getEmptyText().setText("https://api.apifox.com");
        tokenField = new JBPasswordField();
        tokenField.getEmptyText().setText("Apifox 账号设置 → API 访问令牌");

        teamBox = new ComboBox<>();
        teamBox.setToolTipText("读取令牌所属的团队");
        projectBox = new ComboBox<>();
        projectBox.setToolTipText("所选团队下的项目");
        moduleBox = new ComboBox<>();
        moduleBox.setToolTipText("接口与数据模型都会导入到该模块");
        for (ComboBox<ApifoxMetadataClient.Option> box : List.of(teamBox, projectBox, moduleBox)) {
            box.setMinimumAndPreferredWidth(JBUI.scale(260));
        }

        teamBox.addActionListener(event -> {
            if (!populating) {
                // A newer selection wins over whatever is still in flight.
                loadToken.incrementAndGet();
                reloadProjects(false);
            }
        });
        projectBox.addActionListener(event -> {
            if (!populating) {
                loadToken.incrementAndGet();
                reloadModules(false);
            }
        });

        refreshButton = new JButton("刷新（读取团队 / 项目 / 模块）");
        refreshButton.setToolTipText("用当前令牌重新读取 Apifox 上的团队、项目与模块");
        refreshButton.addActionListener(event -> reloadAll(true));
        statusLabel = new JBLabel(" ");
        statusLabel.setForeground(JBColor.GRAY);

        // The button gets a row of its own: putting it inside the module row made
        // it easy to miss when the settings panel was narrow.
        JPanel refreshRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        refreshRow.add(refreshButton, BorderLayout.WEST);
        refreshRow.add(statusLabel, BorderLayout.CENTER);

        endpointBehaviorBox = new ComboBox<>(OVERWRITE_BEHAVIORS);
        schemaBehaviorBox = new ComboBox<>(OVERWRITE_BEHAVIORS);
        prependBasePathBox = new JCheckBox("上传时拼接 BasePath 前缀");
        updateFolderBox = new JCheckBox("接口变更时同步移动目录");

        return FormBuilder.createFormBuilder()
                .addLabeledComponent(new JBLabel("Apifox 地址："), hostField)
                .addLabeledComponent(new JBLabel("访问令牌："), tokenField)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>填好令牌后点下面的按钮，"
                                + "即可从 Apifox 读取账号下的团队、项目与模块。</font></html>"))
                .addComponent(refreshRow)
                .addSeparator()
                .addLabeledComponent(new JBLabel("团队："), teamBox)
                .addLabeledComponent(new JBLabel("项目："), projectBox)
                .addLabeledComponent(new JBLabel("模块："), moduleBox)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>接口会进入所选模块的「接口」，"
                                + "数据模型会进入该模块的「数据模型」。</font></html>"))
                .addSeparator()
                .addLabeledComponent(new JBLabel("接口覆盖策略："), endpointBehaviorBox)
                .addLabeledComponent(new JBLabel("模型覆盖策略："), schemaBehaviorBox)
                .addComponent(prependBasePathBox)
                .addComponent(updateFolderBox)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    private JPanel createDocumentPanel() {
        titleField = new JBTextField();
        titleField.getEmptyText().setText("留空则使用项目名");
        versionField = new JBTextField();
        versionField.getEmptyText().setText("1.0.0");
        return FormBuilder.createFormBuilder()
                .addLabeledComponent(new JBLabel("API 标题："), titleField)
                .addLabeledComponent(new JBLabel("版本号："), versionField)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    private JPanel createScopePanel() {
        controllerAnnotationsField = new JBTextField();
        controllerAnnotationsField.getEmptyText().setText("RestController,Controller");
        requireControllerBox = new JCheckBox("只扫描带控制器注解的类");
        ignoredFieldsField = new JBTextField();
        ignoredFieldsField.getEmptyText().setText("JsonIgnore,Transient");
        prefixField = new JBTextField();
        prefixField.getEmptyText().setText("如 /de2api");

        return FormBuilder.createFormBuilder()
                .addLabeledComponent(new JBLabel("控制器注解："), controllerAnnotationsField)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>多个注解用英文逗号分隔，简单名会匹配任意包。</font></html>"))
                .addComponent(requireControllerBox)
                .addSeparator()
                .addLabeledComponent(new JBLabel("忽略字段注解："), ignoredFieldsField)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>带这些注解的字段不会写进数据模型。</font></html>"))
                .addSeparator()
                .addLabeledComponent(new JBLabel("URL 前缀："), prefixField)
                .addComponentToRightColumn(new JBLabel(
                        "<html><font size='2' color='gray'>填统一前缀，如 /de2api，会加到所有接口前面"
                                + "（上传时作为 servers 并配合下面的开关拼接）。<br>"
                                + "个别接口的前缀在源码里找不到时，可另加 类名=前缀，如 FooApi=/foo，"
                                + "多个用英文逗号分隔。</font></html>"))
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    private JPanel createRulePanel() {
        ruleModel = new AnnotationRuleTableModel(new ArrayList<>());
        ruleTable = new JBTable(ruleModel);
        ruleTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        ruleTable.getColumnModel().getColumn(0).setPreferredWidth(JBUI.scale(220));
        ruleTable.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(110));
        ruleTable.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(420));

        ToolbarDecorator decorator = ToolbarDecorator.createDecorator(ruleTable)
                .setAddAction(button -> {
                    AnnotationRuleEditor editor = new AnnotationRuleEditor(project, new AnnotationRule(), false);
                    if (editor.showAndGet()) {
                        ruleModel.addRule(editor.result());
                    }
                })
                .setEditAction(button -> {
                    int row = ruleTable.getSelectedRow();
                    AnnotationRule existing = ruleModel.getRow(row);
                    if (existing == null) {
                        return;
                    }
                    AnnotationRuleEditor editor = new AnnotationRuleEditor(project, existing, true);
                    if (editor.showAndGet()) {
                        ruleModel.replaceAll(replaceAt(ruleModel.snapshot(), row, editor.result()));
                    }
                })
                .setEditActionName("编辑")
                .setAddActionName("新增")
                .setRemoveAction(button -> {
                    int row = ruleTable.getSelectedRow();
                    if (row >= 0) {
                        ruleModel.removeRow(row);
                    }
                })
                .setRemoveActionName("删除");

        JPanel tablePanel = decorator.createPanel();
        tablePanel.setBorder(JBUI.Borders.empty());

        JPanel hint = new JPanel(new BorderLayout());
        hint.add(new JBLabel("<html><font size='2' color='gray'>内置 Spring / JAX-RS 规则始终生效；"
                + "这里新增的规则优先级更高，同名注解会覆盖内置规则。双击“注解”列可直接改名。</font></html>"),
                BorderLayout.NORTH);

        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        panel.add(hint, BorderLayout.NORTH);
        panel.add(tablePanel, BorderLayout.CENTER);
        return panel;
    }

    // ---------------------------------------------------------------- reloading

    /**
     * Reloads teams, then cascades into projects and modules. Network calls run
     * off the EDT; every UI touch is marshalled back with
     * {@link javax.swing.SwingUtilities#invokeLater}.
     */
    private void reloadAll(boolean announce) {
        int token = loadToken.incrementAndGet();
        refreshButton.setEnabled(false);
        statusLabel.setForeground(JBColor.GRAY);
        statusLabel.setText("正在读取 Apifox 配置…");

        String host = blankToDefault(text(hostField), "https://api.apifox.com");
        String accessToken = new String(tokenField.getPassword()).trim();
        ApifoxMetadataClient client = new ApifoxMetadataClient(host, accessToken);

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<ApifoxMetadataClient.Option> teams;
            try {
                teams = client.teams();
            } catch (ApifoxMetadataClient.ApiException e) {
                finish(token, e.getMessage(), true);
                return;
            }
            runOnEdt(() -> {
                if (token != loadToken.get()) {
                    return;
                }
                long wanted = selectedId(teamBox, ApifoxSettings.getInstance().getState().teamId);
                populate(teamBox, teams, wanted);
                reloadProjects(announce);
            });
        });
    }

    private void reloadProjects(boolean announce) {
        long teamId = selectedId(teamBox, "");
        if (teamId <= 0) {
            finish(loadToken.get(), "", false);
            return;
        }
        int token = loadToken.get();
        refreshButton.setEnabled(false);
        statusLabel.setForeground(JBColor.GRAY);
        statusLabel.setText("正在读取项目…");

        String host = blankToDefault(text(hostField), "https://api.apifox.com");
        String accessToken = new String(tokenField.getPassword()).trim();
        ApifoxMetadataClient client = new ApifoxMetadataClient(host, accessToken);

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<ApifoxMetadataClient.Option> projects;
            try {
                projects = client.projects(teamId);
            } catch (ApifoxMetadataClient.ApiException e) {
                finish(token, "读取项目失败: " + e.getMessage(), true);
                return;
            }
            runOnEdt(() -> {
                if (token != loadToken.get()) {
                    return;
                }
                long wanted = selectedId(projectBox, ApifoxSettings.getInstance().getState().projectId);
                populate(projectBox, projects, wanted);
                reloadModules(announce);
            });
        });
    }

    private void reloadModules(boolean announce) {
        long projectId = selectedId(projectBox, "");
        if (projectId <= 0) {
            finish(loadToken.get(), "", false);
            return;
        }
        int token = loadToken.get();
        refreshButton.setEnabled(false);
        statusLabel.setForeground(JBColor.GRAY);
        statusLabel.setText("正在读取模块…");

        String host = blankToDefault(text(hostField), "https://api.apifox.com");
        String accessToken = new String(tokenField.getPassword()).trim();
        ApifoxMetadataClient client = new ApifoxMetadataClient(host, accessToken);

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<ApifoxMetadataClient.Option> modules;
            try {
                modules = client.modules(projectId);
            } catch (ApifoxMetadataClient.ApiException e) {
                finish(token, "读取模块失败: " + e.getMessage(), true);
                return;
            }
            runOnEdt(() -> {
                if (token != loadToken.get()) {
                    return;
                }
                long wanted = selectedId(moduleBox, ApifoxSettings.getInstance().getState().moduleId);
                populate(moduleBox, modules, wanted);
                // Only the explicit refresh announces success; the silent load on
                // page open stays quiet so it does not look like a warning.
                finish(token, announce ? "已读取最新配置" : "", false);
            });
        });
    }

    private void finish(int token, String message, boolean error) {
        runOnEdt(() -> {
            if (token != loadToken.get()) {
                return;
            }
            refreshButton.setEnabled(true);
            statusLabel.setForeground(error ? JBColor.RED : JBColor.GRAY);
            statusLabel.setText(message == null || message.isBlank() ? " " : message);
        });
    }

    private static void runOnEdt(Runnable runnable) {
        javax.swing.SwingUtilities.invokeLater(runnable);
    }

    /** Fills a combo box, keeping {@code wantedId} selected when it still exists. */
    private void populate(ComboBox<ApifoxMetadataClient.Option> box,
                          List<ApifoxMetadataClient.Option> options,
                          long wantedId) {
        populating = true;
        try {
            box.removeAllItems();
            for (ApifoxMetadataClient.Option option : options) {
                box.addItem(option);
            }
            if (wantedId > 0) {
                for (int i = 0; i < box.getItemCount(); i++) {
                    ApifoxMetadataClient.Option option = box.getItemAt(i);
                    if (option != null && option.id == wantedId) {
                        box.setSelectedIndex(i);
                        return;
                    }
                }
            }
            if (box.getItemCount() > 0 && box.getSelectedIndex() < 0) {
                box.setSelectedIndex(0);
            }
        } finally {
            populating = false;
        }
    }

    private static long selectedId(ComboBox<ApifoxMetadataClient.Option> box, String fallback) {
        Object selected = box.getSelectedItem();
        if (selected instanceof ApifoxMetadataClient.Option option && option.id > 0) {
            return option.id;
        }
        try {
            return Long.parseLong(fallback == null ? "" : fallback.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String optionName(ComboBox<ApifoxMetadataClient.Option> box) {
        Object selected = box.getSelectedItem();
        return selected instanceof ApifoxMetadataClient.Option option
                ? (option.name == null ? "" : option.name) : "";
    }

    private static String optionId(ComboBox<ApifoxMetadataClient.Option> box) {
        Object selected = box.getSelectedItem();
        return selected instanceof ApifoxMetadataClient.Option option && option.id > 0
                ? String.valueOf(option.id) : "";
    }

    /** Shows the persisted choice before anything is loaded from the network. */
    private void seedPicker(ComboBox<ApifoxMetadataClient.Option> box, String id, String name) {
        populating = true;
        try {
            box.removeAllItems();
            long value = 0;
            try {
                value = Long.parseLong(id == null ? "" : id.trim());
            } catch (NumberFormatException ignored) {
                // nothing stored yet
            }
            if (value > 0) {
                box.addItem(new ApifoxMetadataClient.Option(value, name));
                box.setSelectedIndex(0);
            }
        } finally {
            populating = false;
        }
    }

    private static List<AnnotationRule> replaceAt(List<AnnotationRule> rules, int index, AnnotationRule rule) {
        List<AnnotationRule> copy = new ArrayList<>(rules);
        if (index >= 0 && index < copy.size()) {
            copy.set(index, rule);
        }
        return copy;
    }

    @Override
    public boolean isModified() {
        ApifoxSettings settings = ApifoxSettings.getInstance();
        ApifoxSettings.State state = settings.getState();
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        if (state == null || credentials == null) {
            return true;
        }
        return !text(hostField).equals(credentials.host())
                || !new String(tokenField.getPassword()).trim().equals(credentials.token())
                || !optionId(projectBox).equals(nullToEmpty(state.projectId))
                || !optionId(moduleBox).equals(nullToEmpty(state.moduleId))
                || !optionId(teamBox).equals(nullToEmpty(state.teamId))
                || !selected(endpointBehaviorBox).equals(nullToEmpty(state.endpointOverwriteBehavior))
                || !selected(schemaBehaviorBox).equals(nullToEmpty(state.schemaOverwriteBehavior))
                || prependBasePathBox.isSelected() != state.prependBasePath
                || updateFolderBox.isSelected() != state.updateFolderOfChangedEndpoint
                || !text(titleField).equals(nullToEmpty(state.apiTitle))
                || !text(versionField).equals(nullToEmpty(state.apiVersion))
                || !prefixMatches(state)
                || !splitList(text(controllerAnnotationsField)).equals(state.controllerAnnotations)
                || requireControllerBox.isSelected() != state.requireControllerAnnotation
                || !splitList(text(ignoredFieldsField)).equals(state.ignoredFieldAnnotations)
                || !rulesEqual(ruleModel == null ? List.of() : ruleModel.snapshot(), settings.userRules());
    }

    /**
     * One box feeds both the document BasePath and the per class overrides, so a
     * plain comparison against a single state field would always report a change.
     */
    private boolean prefixMatches(ApifoxSettings.State state) {
        return PrefixSpec.matches(text(prefixField), state.basePath, state.pathOverrides);
    }

    private static boolean rulesEqual(List<AnnotationRule> left, List<AnnotationRule> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            if (!left.get(i).describe().equals(right.get(i).describe())
                    || !nullToEmpty(left.get(i).annotation).equals(nullToEmpty(right.get(i).annotation))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void apply() {
        ApifoxSettings settings = ApifoxSettings.getInstance();
        ApifoxSettings.State state = settings.getState();
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        if (state == null || credentials == null) {
            return;
        }
        credentials.setHost(blankToDefault(text(hostField), "https://api.apifox.com"));
        credentials.setToken(new String(tokenField.getPassword()).trim());
        state.teamId = optionId(teamBox);
        state.teamName = optionName(teamBox);
        state.projectId = optionId(projectBox);
        state.projectName = optionName(projectBox);
        state.moduleId = optionId(moduleBox);
        state.moduleName = optionName(moduleBox);
        state.endpointOverwriteBehavior = selected(endpointBehaviorBox);
        state.schemaOverwriteBehavior = selected(schemaBehaviorBox);
        state.prependBasePath = prependBasePathBox.isSelected();
        state.updateFolderOfChangedEndpoint = updateFolderBox.isSelected();
        state.apiTitle = text(titleField);
        state.apiVersion = blankToDefault(text(versionField), "1.0.0");
        List<String> prefixEntries = PrefixSpec.split(text(prefixField));
        state.basePath = PrefixSpec.basePath(prefixEntries);
        state.pathOverrides = PrefixSpec.overrides(prefixEntries);
        state.controllerAnnotations = splitList(text(controllerAnnotationsField));
        state.requireControllerAnnotation = requireControllerBox.isSelected();
        state.ignoredFieldAnnotations = splitList(text(ignoredFieldsField));
        settings.setUserRules(ruleModel == null ? List.of() : ruleModel.snapshot());
    }

    @Override
    public void reset() {
        ApifoxSettings.State state = ApifoxSettings.getInstance().getState();
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        if (state == null) {
            return;
        }
        hostField.setText(credentials == null ? "https://api.apifox.com" : credentials.host());
        tokenField.setText(credentials == null ? "" : credentials.token());
        seedPicker(teamBox, state.teamId, state.teamName);
        seedPicker(projectBox, state.projectId, state.projectName);
        seedPicker(moduleBox, state.moduleId, state.moduleName);
        statusLabel.setText(" ");
        statusLabel.setForeground(JBColor.GRAY);
        endpointBehaviorBox.setSelectedItem(nullToEmpty(state.endpointOverwriteBehavior));
        schemaBehaviorBox.setSelectedItem(nullToEmpty(state.schemaOverwriteBehavior));
        prependBasePathBox.setSelected(state.prependBasePath);
        updateFolderBox.setSelected(state.updateFolderOfChangedEndpoint);
        titleField.setText(nullToEmpty(state.apiTitle));
        versionField.setText(nullToEmpty(state.apiVersion));
        prefixField.setText(PrefixSpec.compose(state.basePath, state.pathOverrides));
        controllerAnnotationsField.setText(String.join(",", state.controllerAnnotations));
        requireControllerBox.setSelected(state.requireControllerAnnotation);
        ignoredFieldsField.setText(String.join(",", state.ignoredFieldAnnotations));
        if (ruleModel != null) {
            ruleModel.replaceAll(ApifoxSettings.getInstance().userRules());
        }
    }

    @Override
    public void disposeUIResources() {
        // nothing to release; Swing components are owned by the settings dialog
    }

    private static String text(JBTextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    private static String selected(ComboBox<String> box) {
        Object value = box.getSelectedItem();
        return value == null ? "" : value.toString();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static List<String> splitList(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String part : raw.split("[,，\\s]+")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }
}
