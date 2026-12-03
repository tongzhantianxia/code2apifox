package com.jerry.code2apifox.settings;

import com.intellij.openapi.extensions.ExtensionPointName;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Extension point that lets other plugins contribute annotation rules without
 * touching the settings UI.
 *
 * <p>Register an implementation under {@code com.jerry.code2apifox.annotationRules}
 * in {@code plugin.xml}. Contributed rules are merged after the built-in ones and
 * before the user's own rules, so a user can always override a contributed rule
 * from the settings page.</p>
 */
public interface AnnotationRuleProvider {

    ExtensionPointName<AnnotationRuleProvider> EP_NAME =
            ExtensionPointName.create("com.jerry.code2apifox.annotationRules");

    /**
     * Rules to add. Returning an empty list is fine; {@code null} is treated the same.
     */
    @NotNull
    List<AnnotationRule> getRules();
}
