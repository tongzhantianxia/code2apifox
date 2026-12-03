package com.jerry.code2apifox.action;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.jerry.code2apifox.settings.ApifoxSettings;

public class ScanRunnerTest extends BasePlatformTestCase {

    public void testScanAndGenerateFromDirectory() {
        myFixture.addFileToProject("com/demo/HelloController.java", """
                package com.demo;

                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                @RestController
                @RequestMapping("/hello")
                public class HelloController {

                    /** 打招呼 */
                    @GetMapping("/world")
                    public String world() {
                        return "hi";
                    }
                }
                """);
        VirtualFile root = myFixture.getTempDirFixture().getFile(".");
        assertNotNull(root);

        ApifoxSettings.State state = new ApifoxSettings.State();
        ScanRunner.Outcome outcome = ScanRunner.scanAndGenerate(getProject(), root, state, null);

        assertNull("扫描不应报错: " + outcome.error, outcome.error);
        assertEquals(1, outcome.endpointCount);
        assertTrue(outcome.openApi.contains("\"/hello/world\""));
        assertTrue(outcome.openApi.contains("\"get\""));
    }

    public void testEmptyDirectoryReportsFriendlyError() {
        VirtualFile root = myFixture.getTempDirFixture().getFile(".");
        assertNotNull(root);
        ScanRunner.Outcome outcome =
                ScanRunner.scanAndGenerate(getProject(), root, new ApifoxSettings.State(), null);
        assertFalse(outcome.ok());
        assertNotNull(outcome.error);
    }
}
