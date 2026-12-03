package com.jerry.code2apifox.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.jerry.code2apifox.model.ApiEndpoint;
import com.jerry.code2apifox.scanner.ApiScanner;
import com.jerry.code2apifox.settings.ApifoxSettings;
import com.jerry.code2apifox.settings.RuleMapper;
import com.jerry.code2apifox.ui.GenerateResultDialog;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Explains what the scanner sees for the current selection.
 *
 * <p>When an action appears to "do nothing", the interesting question is which
 * part of the pipeline came up empty: the directory, the controller detection,
 * the route annotations, or the settings. This action answers it.</p>
 */
public class DiagnoseAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project == null) {
            return;
        }
        VirtualFile folder = TargetFolders.resolve(event);
        ApifoxSettings.State snapshot = ApifoxSettings.getInstance().snapshot();

        ProgressManager.getInstance().run(new Task.Backgroundable(project, "检查扫描环境", false) {
            private String report;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                report = ReadAction.computeBlocking(() -> buildReport(project, folder, snapshot));
            }

            @Override
            public void onSuccess() {
                GenerateResultDialog.showError(project, "扫描环境检查结果",
                        report == null ? "未知错误" : report);
            }
        });
    }

    private static String buildReport(Project project, VirtualFile folder, ApifoxSettings.State snapshot) {
        StringBuilder out = new StringBuilder();
        out.append("插件版本: ").append(pluginVersion()).append('\n');
        out.append("扫描目录: ").append(folder == null ? "(未解析到)" : folder.getPath()).append('\n');
        if (folder == null) {
            return out.toString();
        }

        PsiDirectory directory = PsiManager.getInstance(project).findDirectory(folder);
        out.append("PSI 目录: ").append(directory == null ? "无法解析（不在源码范围内？）" : "正常").append('\n');
        if (directory == null) {
            return out.toString();
        }

        int[] counts = new int[2];
        countClasses(directory, counts);
        out.append("Java 文件数: ").append(counts[0]).append('\n');
        out.append("类总数: ").append(counts[1]).append('\n');

        RuleMapper rules = new RuleMapper(snapshot);
        out.append("控制器注解: ").append(String.join(", ", rules.getControllerAnnotations())).append('\n');
        out.append("要求控制器注解: ").append(rules.isRequireControllerAnnotation() ? "是" : "否").append('\n');
        out.append("路由规则数: ").append(rules.getRouteRules().size()
                + rules.getClassRouteRules().size()).append('\n');

        ApiScanner scanner = new ApiScanner(project, snapshot);
        scanner.scanDirectory(directory);
        List<ApiEndpoint> endpoints = scanner.getEndpoints();
        out.append("识别到的接口数: ").append(endpoints.size()).append('\n');
        for (int i = 0; i < Math.min(endpoints.size(), 20); i++) {
            ApiEndpoint e = endpoints.get(i);
            out.append("  ").append(e.getHttpMethod()).append(' ')
                    .append(String.join(",", e.getPaths()))
                    .append("  <- ").append(e.getClassName()).append('.').append(e.getMethodName())
                    .append('\n');
        }
        if (endpoints.size() > 20) {
            out.append("  ...省略 ").append(endpoints.size() - 20).append(" 条\n");
        }
        return out.toString();
    }

    /**
     * Reads the version from our own packaged plugin.xml.
     *
     * <p>PluginManagerCore.getPlugin is marked as internal API and the jar
     * manifest does not carry the implementation version, so the descriptor
     * resource is the only dependency-free source.</p>
     */
    private static String pluginVersion() {
        try (java.io.InputStream in = DiagnoseAction.class.getResourceAsStream("/META-INF/plugin.xml")) {
            if (in == null) {
                return "dev";
            }
            String xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Matcher matcher =
                    java.util.regex.Pattern.compile("<version>([^<]+)</version>").matcher(xml);
            return matcher.find() ? matcher.group(1).trim() : "dev";
        } catch (Exception e) {
            return "dev";
        }
    }

    private static void countClasses(PsiElement element, int[] counts) {
        for (PsiElement child : element.getChildren()) {
            if (child instanceof PsiDirectory sub) {
                countClasses(sub, counts);
            } else if (child instanceof PsiJavaFile file) {
                counts[0]++;
                counts[1] += file.getClasses().length;
            }
        }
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
