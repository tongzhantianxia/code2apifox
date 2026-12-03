package com.jerry.code2apifox.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.jerry.code2apifox.settings.ApifoxSettings;
import com.jerry.code2apifox.ui.GenerateResultDialog;
import org.jetbrains.annotations.NotNull;

/**
 * Scans the selected directory and shows the generated OpenAPI document.
 */
public class GenerateOpenApiAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        VirtualFile folder = TargetFolders.resolve(event);
        if (project == null) {
            return;
        }
        if (folder == null) {
            // Never fail silently: a no-op click used to look like a broken action.
            GenerateResultDialog.showError(project, "无法确定扫描目录",
                    "请在项目视图中选中一个目录（或一个 Java 文件），或在已打开的项目中使用本功能。");
            return;
        }

        ApifoxSettings.State snapshot = ApifoxSettings.getInstance().snapshot();
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "扫描接口并生成 OpenAPI", true) {
            private ScanRunner.Outcome outcome;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                outcome = ScanRunner.scanAndGenerate(project, folder, snapshot, indicator);
            }

            @Override
            public void onSuccess() {
                if (outcome == null) {
                    GenerateResultDialog.showError(project, "生成失败", "未知错误");
                } else if (!outcome.ok()) {
                    GenerateResultDialog.showError(project, "生成失败", outcome.error);
                } else {
                    GenerateResultDialog.show(project, outcome.openApi, outcome.endpointCount);
                }
            }
        });
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        // Always leave the entry visible: hiding it made the action look "missing"
        // in the Tools menu, which carries no file selection at all.
        event.getPresentation().setVisible(true);
        event.getPresentation().setEnabled(event.getProject() != null);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
