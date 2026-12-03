package com.jerry.code2apifox.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.junit.jupiter.api.Assertions;

import java.util.List;

/**
 * Checks that the plugin descriptor actually wires the services and the
 * extension point: a broken plugin.xml would only show up at user time otherwise.
 */
public class PluginRegistrationTest extends BasePlatformTestCase {

    public void testServicesAreRegistered() {
        Assertions.assertNotNull(ApplicationManager.getApplication().getService(ApifoxSettings.class),
                "ApifoxSettings application service is not registered");
        Assertions.assertNotNull(ApplicationManager.getApplication().getService(ApifoxCredentials.class),
                "ApifoxCredentials application service is not registered");
    }

    public void testCredentialDefaults() {
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        Assertions.assertNotNull(credentials);
        Assertions.assertEquals("https://api.apifox.com", credentials.host());

        credentials.setHost("  ");
        Assertions.assertEquals("https://api.apifox.com", credentials.host(),
                "blank host must fall back to the public API host");
    }

    public void testSnapshotCarriesCredentials() {
        ApifoxCredentials.getInstance().setHost("https://example.test");
        ApifoxCredentials.getInstance().setToken("secret");

        ApifoxSettings.State snapshot = ApifoxSettings.getInstance().snapshot();

        Assertions.assertEquals("https://example.test", snapshot.apifoxHost);
        Assertions.assertEquals("secret", snapshot.accessToken);
        // The persisted project state must not hold the token.
        Assertions.assertEquals("", ApifoxSettings.getInstance().getState().accessToken);
    }

    public void testAnnotationRuleExtensionPointExists() {
        ExtensionPointName<AnnotationRuleProvider> name =
                ExtensionPointName.create("com.jerry.code2apifox.annotationRules");
        Assertions.assertNotNull(name.getPoint(),
                "com.jerry.code2apifox.annotationRules extension point is not declared");
    }

    public void testExtensionPointRulesFlowIntoRuleMapper() {
        AnnotationRuleProvider provider = new AnnotationRuleProvider() {
            @Override
            public List<AnnotationRule> getRules() {
                AnnotationRule rule = new AnnotationRule("route", "ContributedRoute");
                rule.httpMethod = "PATCH";
                return List.of(rule);
            }
        };

        ExtensionPointName<AnnotationRuleProvider> name =
                ExtensionPointName.create("com.jerry.code2apifox.annotationRules");
        name.getPoint().registerExtension(provider, getTestRootDisposable());

        RuleMapper mapper = new RuleMapper(new ApifoxSettings.State());
        Assertions.assertTrue(
                mapper.getRouteRules().stream().anyMatch(r -> "ContributedRoute".equals(r.annotation)),
                "rules from the extension point are not merged");
        Assertions.assertTrue(
                mapper.getRouteRules().stream().anyMatch(r -> "GetMapping".equals(r.annotation)),
                "built-in rules must still be present");
    }

    public void testBrokenProviderDoesNotBreakMerging() {
        AnnotationRuleProvider broken = new AnnotationRuleProvider() {
            @Override
            public List<AnnotationRule> getRules() {
                throw new IllegalStateException("boom");
            }
        };

        ExtensionPointName<AnnotationRuleProvider> name =
                ExtensionPointName.create("com.jerry.code2apifox.annotationRules");
        name.getPoint().registerExtension(broken, getTestRootDisposable());

        RuleMapper mapper = new RuleMapper(new ApifoxSettings.State());
        Assertions.assertFalse(mapper.getRouteRules().isEmpty(),
                "a failing provider must not abort rule merging");
    }
}
