package com.jerry.code2apifox.action;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiManager;
import com.jerry.code2apifox.model.ApiEndpoint;
import com.jerry.code2apifox.openapi.OpenApiGenerator;
import com.jerry.code2apifox.scanner.ApiScanner;
import com.jerry.code2apifox.settings.ApifoxSettings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Runs the PSI heavy part of both actions.
 *
 * <p>{@link com.intellij.openapi.progress.Task.Backgroundable#run} executes on a
 * pooled thread, so every PSI access must happen inside a read action. The
 * generated document is a plain string, which is safe to hand back out.</p>
 */
public final class ScanRunner {

    private ScanRunner() {
    }

    /** Result of a scan: the rendered document plus how many endpoints went in. */
    public static final class Outcome {
        public final String openApi;
        public final int endpointCount;
        public final String error;

        private Outcome(String openApi, int endpointCount, String error) {
            this.openApi = openApi;
            this.endpointCount = endpointCount;
            this.error = error;
        }

        static Outcome failure(String error) {
            return new Outcome(null, 0, error);
        }

        public boolean ok() {
            return error == null && openApi != null;
        }
    }

    /**
     * Scans {@code target} and renders the OpenAPI document.
     *
     * @param snapshot immutable settings so the background thread never touches services
     */
    public static @NotNull Outcome scanAndGenerate(@NotNull Project project,
                                                   @NotNull VirtualFile target,
                                                   @NotNull ApifoxSettings.State snapshot,
                                                   @Nullable ProgressIndicator indicator) {
        try {
            // computeBlocking is the non-deprecated entry point: the caller is a pooled
            // background thread, so waiting for the read lock is intended.
            return ReadAction.computeBlocking(() -> {
                if (indicator != null) {
                    indicator.setText("扫描接口...");
                    indicator.setIndeterminate(true);
                }
                PsiDirectory directory = PsiManager.getInstance(project).findDirectory(target);
                if (directory == null) {
                    return Outcome.failure("无法解析目录：该目录不在当前项目的源码范围内，"
                            + "请在项目视图的源码目录上右键重试。");
                }
                ApiScanner scanner = new ApiScanner(project, snapshot);
                scanner.scanDirectory(directory);
                List<ApiEndpoint> endpoints = scanner.getEndpoints();
                if (endpoints.isEmpty()) {
                    // Plain text: the dialog renders the message in a text area, where
                    // HTML markup would show up literally.
                    return Outcome.failure("""
                            没有扫描到任何接口。

                            请依次检查：
                            1. 选中的目录下确实有 Controller 类（默认要求 @RestController / @Controller）；
                            2. 类上有 @RequestMapping 之类的路由注解，方法上有 @GetMapping / @PostMapping 等；
                            3. 项目已完成索引（File > Reload All from Disk 可强制重建索引）；
                            4. 如果用的是自定义注解，在 Settings > Tools > Code2Apifox > 自定义注解 中补充规则。""");
                }
                if (indicator != null) {
                    indicator.setText("生成 OpenAPI...");
                }
                String openApi = new OpenApiGenerator().generate(endpoints, scanner.getSchemas(), snapshot);
                return new Outcome(openApi, endpoints.size(), null);
            });
        } catch (Exception e) {
            return Outcome.failure(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }
}
