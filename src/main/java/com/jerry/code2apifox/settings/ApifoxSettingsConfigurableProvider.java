package com.jerry.code2apifox.settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableProvider;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Creates the settings page lazily, bound to the project it was opened for.
 */
public class ApifoxSettingsConfigurableProvider extends ConfigurableProvider {

    private final Project project;

    public ApifoxSettingsConfigurableProvider(@NotNull Project project) {
        this.project = Objects.requireNonNull(project);
    }

    @Override
    public Configurable createConfigurable() {
        return new ApifoxSettingsConfigurable(project);
    }
}
