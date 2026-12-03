package com.jerry.code2apifox.action;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Works out which directory an action should scan.
 *
 * <p>The project view popup always carries the selected file, but the Tools menu
 * passes no selection at all, so falling back to the project root keeps both
 * entry points usable.</p>
 */
public final class TargetFolders {

    private TargetFolders() {
    }

    public static @Nullable VirtualFile resolve(@NotNull AnActionEvent event) {
        VirtualFile[] files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files != null && files.length > 0) {
            VirtualFile folder = folderOf(files[0]);
            if (folder != null) {
                return folder;
            }
        }
        // Not every place fills the array (the editor popup only sets VIRTUAL_FILE).
        VirtualFile selected = event.getData(CommonDataKeys.VIRTUAL_FILE);
        if (selected != null) {
            VirtualFile folder = folderOf(selected);
            if (folder != null) {
                return folder;
            }
        }
        Project project = event.getProject();
        if (project == null) {
            return null;
        }
        VirtualFile base = ProjectUtil.guessProjectDir(project);
        return base != null && base.isDirectory() ? base : null;
    }

    private static @Nullable VirtualFile folderOf(@Nullable VirtualFile file) {
        if (file == null) {
            return null;
        }
        VirtualFile folder = file.isDirectory() ? file : file.getParent();
        return folder != null && folder.isDirectory() ? folder : null;
    }
}
