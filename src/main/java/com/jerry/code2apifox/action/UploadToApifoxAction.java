package com.jerry.code2apifox.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.jerry.code2apifox.apifox.ApifoxClient;
import com.jerry.code2apifox.settings.ApifoxSettings;
import com.jerry.code2apifox.ui.GenerateResultDialog;
import org.jetbrains.annotations.NotNull;

/**
 * Scans, generates and uploads in one step, which is the main workhorse action.
 */
public class UploadToApifoxAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        VirtualFile folder = TargetFolders.resolve(event);
        if (project == null) {
            return;
        }
        if (folder == null) {
            GenerateResultDialog.showError(project, "无法确定扫描目录",
                    "请在项目视图中选中一个目录（或一个 Java 文件），或在已打开的项目中使用本功能。");
            return;
        }

        ApifoxSettings settings = ApifoxSettings.getInstance();
        if (!settings.isConfigured()) {
            GenerateResultDialog.showError(project, "尚未配置",
                    "请先在 Settings > Tools > Code2Apifox 中填写访问令牌，并选择项目。");
            return;
        }

        ApifoxSettings.State snapshot = settings.snapshot();
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "上传接口到 Apifox", true) {
            private ScanRunner.Outcome outcome;
            private ApifoxClient.Result result;
            private String error;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                outcome = ScanRunner.scanAndGenerate(project, folder, snapshot, indicator);
                if (!outcome.ok()) {
                    return;
                }
                try {
                    indicator.setText("上传到 Apifox...");
                    indicator.setIndeterminate(true);
                    // The upload is plain HTTP: it must stay outside the read action.
                    result = new ApifoxClient(snapshot).upload(outcome.openApi);
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.toString() : e.getMessage();
                }
            }

            @Override
            public void onSuccess() {
                if (outcome == null) {
                    GenerateResultDialog.showError(project, "上传失败", "未知错误");
                    return;
                }
                if (!outcome.ok()) {
                    GenerateResultDialog.showError(project, "上传失败", outcome.error);
                    return;
                }
                if (result == null) {
                    GenerateResultDialog.showError(project, "上传失败",
                            error == null ? "未知错误" : error);
                    return;
                }
                GenerateResultDialog.showUploadResult(project, result.success, outcome.endpointCount, result.message);
            }
        });
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setVisible(true);
        event.getPresentation().setEnabled(event.getProject() != null);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
