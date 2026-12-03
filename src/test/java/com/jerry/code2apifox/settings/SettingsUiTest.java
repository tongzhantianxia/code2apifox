package com.jerry.code2apifox.settings;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.jerry.code2apifox.ui.AnnotationRuleEditor;
import org.junit.jupiter.api.Assertions;

import java.util.List;

/**
 * Smoke tests for the settings UI: a broken {@code createComponent()} would only
 * surface when the user opens the page, so it is exercised here instead.
 */
public class SettingsUiTest extends BasePlatformTestCase {

    public void testConfigurableBuildsAndRoundTrips() {
        ApifoxSettingsConfigurable configurable = new ApifoxSettingsConfigurable(getProject());

        Assertions.assertNotNull(configurable.getId());
        Assertions.assertNotNull(configurable.getDisplayName());

        // Building the component must not throw and must start unmodified.
        Assertions.assertNotNull(configurable.createComponent(), "settings page could not be created");
        Assertions.assertFalse(configurable.isModified(), "a freshly opened page must not be dirty");

        // Applying an untouched page must be a no-op for the scanner defaults.
        configurable.apply();
        Assertions.assertFalse(configurable.isModified());

        configurable.reset();
        Assertions.assertFalse(configurable.isModified());
    }

    public void testConfigurableApplyPersistsRules() {
        ApifoxSettings settings = ApifoxSettings.getInstance();
        settings.setUserRules(List.of());

        ApifoxSettingsConfigurable configurable = new ApifoxSettingsConfigurable(getProject());
        configurable.createComponent();
        configurable.reset();
        configurable.apply();

        Assertions.assertNotNull(settings.getState(), "state must stay readable after apply");
        Assertions.assertTrue(settings.getState().controllerAnnotations.contains("RestController"));
    }

    public void testRuleEditorRoundTripsValues() {
        AnnotationRule rule = new AnnotationRule("route", "MyRoute");
        rule.pathAttribute = "path";
        rule.httpMethod = "POST";

        AnnotationRuleEditor editor = new AnnotationRuleEditor(null, rule, true);

        AnnotationRule result = editor.result();
        Assertions.assertEquals("MyRoute", result.annotation);
        Assertions.assertEquals("route", result.target);
        Assertions.assertEquals("path", result.pathAttribute);
        Assertions.assertEquals("POST", result.httpMethod);
    }

    public void testRuleEditorCopiesInsteadOfAliasing() {
        AnnotationRule rule = new AnnotationRule("param", "MyParam");
        AnnotationRuleEditor editor = new AnnotationRuleEditor(null, rule, true);

        AnnotationRule result = editor.result();
        result.annotation = "Changed";

        Assertions.assertEquals("MyParam", rule.annotation,
                "the editor must not mutate the caller's rule instance");
    }

    public void testNewRuleEditorProducesUsableRule() {
        AnnotationRuleEditor editor = new AnnotationRuleEditor(null, null, false);

        AnnotationRule result = editor.result();
        Assertions.assertNotNull(result);
        Assertions.assertEquals("route", result.target, "a new rule defaults to the route target");
        Assertions.assertEquals("value", result.pathAttribute);
    }
}
