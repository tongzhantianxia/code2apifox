package com.jerry.code2apifox.action;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Map;

public class ActionRegistrationTest extends BasePlatformTestCase {

    public void testActionGroupsExist() {
        ActionManager manager = ActionManager.getInstance();
        assertNotNull("ProjectViewPopupMenu 组不存在", manager.getAction("ProjectViewPopupMenu"));
        assertNotNull("ToolsMenu 组不存在", manager.getAction("ToolsMenu"));
        DefaultActionGroup tools = (DefaultActionGroup) manager.getAction("ToolsMenu");
        DefaultActionGroup popup = (DefaultActionGroup) manager.getAction("ProjectViewPopupMenu");
        assertTrue("Tools 菜单内没有生成动作", containsAction(tools, "Code2Apifox.GenerateOpenApi"));
        assertTrue("Tools 菜单内没有上传动作", containsAction(tools, "Code2Apifox.UploadToApifox"));
        assertTrue("右键菜单内没有生成动作", containsAction(popup, "Code2Apifox.GenerateOpenApi"));
        assertTrue("右键菜单内没有上传动作", containsAction(popup, "Code2Apifox.UploadToApifox"));
        assertTrue("右键菜单内没有检查动作", containsAction(popup, "Code2Apifox.Diagnose"));
        assertTrue("Tools 菜单内没有检查动作", containsAction(tools, "Code2Apifox.Diagnose"));
    }

    private static boolean containsAction(DefaultActionGroup group, String id) {
        for (AnAction child : group.getChildActionsOrStubs()) {
            if (id.equals(ActionManager.getInstance().getId(child))) {
                return true;
            }
            if (child instanceof DefaultActionGroup nested && containsAction(nested, id)) {
                return true;
            }
        }
        return false;
    }

    public void testActionsAreRegisteredInBothGroups() {
        ActionManager manager = ActionManager.getInstance();
        AnAction generate = manager.getAction("Code2Apifox.GenerateOpenApi");
        AnAction upload = manager.getAction("Code2Apifox.UploadToApifox");
        assertNotNull("生成动作未注册", generate);
        assertNotNull("上传动作未注册", upload);
        assertEquals("生成 OpenAPI 文档", generate.getTemplatePresentation().getText());
        assertEquals("上传到 Apifox", upload.getTemplatePresentation().getText());
        assertNotNull("检查动作未注册", manager.getAction("Code2Apifox.Diagnose"));
    }

    public void testGenerateActionEnabledForDirectorySelection() {
        VirtualFile root = myFixture.getTempDirFixture().getFile(".");
        assertNotNull(root);
        DataContext context = SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .add(CommonDataKeys.VIRTUAL_FILE, root)
                .add(CommonDataKeys.VIRTUAL_FILE_ARRAY, new VirtualFile[]{root})
                .build();
        AnAction action = ActionManager.getInstance().getAction("Code2Apifox.GenerateOpenApi");
        AnActionEvent event = AnActionEvent.createFromAnAction(action, null, ActionPlaces.PROJECT_VIEW_POPUP, context);
        action.update(event);
        Presentation p = event.getPresentation();
        assertTrue("目录选中时应可见", p.isVisible());
        assertTrue("目录选中时应可用", p.isEnabled());
    }

    public void testGenerateActionEnabledForFileSelection() {
        VirtualFile file = myFixture.addFileToProject("src/Demo.java", "class Demo {}").getVirtualFile();
        DataContext context = SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .add(CommonDataKeys.VIRTUAL_FILE, file)
                .add(CommonDataKeys.VIRTUAL_FILE_ARRAY, new VirtualFile[]{file})
                .build();
        AnAction action = ActionManager.getInstance().getAction("Code2Apifox.GenerateOpenApi");
        AnActionEvent event = AnActionEvent.createFromAnAction(action, null, ActionPlaces.PROJECT_VIEW_POPUP, context);
        action.update(event);
        assertTrue("文件选中时应可用（取父目录）", event.getPresentation().isEnabled());
    }

    public void testActionEnabledWhenOnlySingleVirtualFileIsProvided() {
        VirtualFile file = myFixture.addFileToProject("src/Only.java", "class Only {}").getVirtualFile();
        DataContext context = SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .add(CommonDataKeys.VIRTUAL_FILE, file)
                .build();
        AnAction action = ActionManager.getInstance().getAction("Code2Apifox.GenerateOpenApi");
        AnActionEvent event = AnActionEvent.createFromAnAction(action, null, ActionPlaces.EDITOR_POPUP, context);
        action.update(event);
        assertTrue("仅提供 VIRTUAL_FILE 时也应可用", event.getPresentation().isEnabled());
    }

    public void testActionWorksWithoutSelection() {
        DataContext context = SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .build();
        AnAction action = ActionManager.getInstance().getAction("Code2Apifox.GenerateOpenApi");
        AnActionEvent event = AnActionEvent.createFromAnAction(action, null, ActionPlaces.MAIN_MENU, context);
        action.update(event);
        assertTrue("无选中文件时（Tools 菜单）也应可用，回退到项目根目录",
                event.getPresentation().isEnabled());
    }
}
