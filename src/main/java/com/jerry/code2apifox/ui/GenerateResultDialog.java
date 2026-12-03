package com.jerry.code2apifox.ui;

import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;

/**
 * Shows the generated OpenAPI document, or the outcome of an upload.
 */
public class GenerateResultDialog extends DialogWrapper {

    private final String headerText;
    private final String content;
    private final boolean monospace;
    private final boolean error;
    private final String fileName;

    private GenerateResultDialog(@Nullable Project project, String title, String headerText,
                                 String content, boolean monospace, boolean error, String fileName) {
        super(project, true);
        this.headerText = headerText;
        this.content = content;
        this.monospace = monospace;
        this.error = error;
        this.fileName = fileName;
        setTitle(title);
        setOKButtonText("关闭");
        init();
    }

    public static void show(@Nullable Project project, String openApiJson, int endpointCount) {
        new GenerateResultDialog(project, "OpenAPI 生成结果",
                "已生成 " + endpointCount + " 个接口（OpenAPI 3.0），可复制或保存后导入 Apifox。",
                openApiJson, true, false, "openapi.json").show();
    }

    public static void showUploadResult(@Nullable Project project, boolean success, int count, String message) {
        String header = success
                ? "已上传 " + count + " 个接口到 Apifox"
                : "上传失败（共 " + count + " 个接口）";
        new GenerateResultDialog(project, success ? "上传成功" : "上传失败",
                header, message, false, !success, null).show();
    }

    public static void showError(@Nullable Project project, String title, String message) {
        // The message goes into the text area: a JBLabel would clip multi-line
        // diagnostics down to a single unreadable line.
        new GenerateResultDialog(project, title, "", message, false, true, null).show();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.setPreferredSize(new Dimension(JBUI.scale(760), JBUI.scale(520)));

        if (headerText != null && !headerText.isBlank()) {
            JBLabel header = new JBLabel(headerText);
            header.setBorder(JBUI.Borders.emptyBottom(4));
            panel.add(header, BorderLayout.NORTH);
        }

        JBTextArea area = new JBTextArea(content);
        area.setEditable(false);
        area.setLineWrap(!monospace);
        area.setWrapStyleWord(!monospace);
        if (monospace) {
            area.setFont(JBFont.create(new Font(Font.MONOSPACED, Font.PLAIN, area.getFont().getSize())));
        }
        JBScrollPane scrollPane = new JBScrollPane(area);
        scrollPane.setBorder(BorderFactory.createLineBorder(JBColor.border()));
        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    @Override
    protected Action @NotNull [] createActions() {
        if (error) {
            return new Action[]{getOKAction()};
        }
        Action copy = new DialogWrapperAction("复制全部") {
            @Override
            protected void doAction(java.awt.event.ActionEvent e) {
                CopyPasteManager.getInstance().setContents(new StringSelection(content));
            }
        };
        if (fileName == null) {
            return new Action[]{getOKAction(), copy};
        }
        Action save = new DialogWrapperAction("保存到文件...") {
            @Override
            protected void doAction(java.awt.event.ActionEvent e) {
                saveToFile();
            }
        };
        return new Action[]{getOKAction(), copy, save};
    }

    private void saveToFile() {
        var descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("json");
        descriptor.setTitle("保存 OpenAPI 文档");
        var file = FileChooser.chooseFile(descriptor, null, null);
        if (file == null) {
            return;
        }
        try {
            Files.writeString(java.nio.file.Path.of(file.getPath()), content);
            com.intellij.openapi.vfs.VfsUtil.markDirtyAndRefresh(false, false, false, file);
        } catch (Exception e) {
            Messages.showErrorDialog("写入文件失败: " + e.getMessage(), "保存失败");
        }
    }
}
