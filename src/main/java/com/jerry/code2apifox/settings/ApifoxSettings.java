package com.jerry.code2apifox.settings;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import com.intellij.util.xmlb.annotations.Transient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Project level settings: which Apifox project to upload to, how the document is
 * titled, and the annotation extensions that drive the scanner.
 *
 * <p>The account token is deliberately <em>not</em> stored here; it lives in the
 * application level {@link ApifoxCredentials} so it is typed once and never ends
 * up in a committed {@code .idea} directory.</p>
 */
@State(
        name = "Code2ApifoxSettings",
        storages = @Storage("code2apifox.xml")
)
public class ApifoxSettings implements PersistentStateComponent<ApifoxSettings.State> {

    public static class State {
        // --- Apifox connection -------------------------------------------------
        /** Filled from {@link ApifoxCredentials} when a snapshot is taken. */
        @Transient
        public String apifoxHost = "https://api.apifox.com";
        /** Filled from {@link ApifoxCredentials} when a snapshot is taken. */
        @Transient
        public String accessToken = "";

        /** Chosen team; only used to list projects, Apifox does not need it on import. */
        public String teamId = "";
        public String teamName = "";
        public String projectId = "";
        public String projectName = "";
        /** Chosen module: endpoints and data models are both imported into it. */
        public String moduleId = "";
        public String moduleName = "";

        public String endpointOverwriteBehavior = "OVERWRITE_EXISTING";
        public String schemaOverwriteBehavior = "AUTO_MERGE";
        public boolean prependBasePath = true;
        public boolean updateFolderOfChangedEndpoint = false;

        // --- Generated document ------------------------------------------------
        public String apiTitle = "";
        public String apiVersion = "1.0.0";
        public String basePath = "";

        // --- Scan scope --------------------------------------------------------
        /** Class level annotations that mark a type as a controller. */
        public List<String> controllerAnnotations = new ArrayList<>(List.of(
                "RestController", "Controller"));
        /** Whether a class must carry a controller annotation to be scanned. */
        public boolean requireControllerAnnotation = true;

        // --- Extensibility -----------------------------------------------------
        public List<AnnotationRule> rules = new ArrayList<>();

        /**
         * Explicit URL prefixes for classes whose prefix cannot be discovered from
         * the sources, written as {@code ClassName=/prefix}. Interfaces shipped in a
         * separate SDK are the common case: the implementation that carries the
         * {@code @RequestMapping} simply is not in the project.
         */
        public List<String> pathOverrides = new ArrayList<>();

        /** Fields of a POJO that should never appear in the schema. */
        public List<String> ignoredFieldAnnotations = new ArrayList<>(List.of(
                "JsonIgnore", "Transient"));
    }

    private State myState = new State();

    public static ApifoxSettings getInstance() {
        return com.intellij.openapi.application.ApplicationManager.getApplication()
                .getService(ApifoxSettings.class);
    }

    @Override
    public @Nullable State getState() {
        return myState;
    }

    @Override
    public void loadState(@NotNull State state) {
        XmlSerializerUtil.copyBean(state, myState);
        if (myState.rules == null) {
            myState.rules = new ArrayList<>();
        }
        if (myState.controllerAnnotations == null) {
            myState.controllerAnnotations = new ArrayList<>();
        }
        if (myState.ignoredFieldAnnotations == null) {
            myState.ignoredFieldAnnotations = new ArrayList<>();
        }
        if (myState.pathOverrides == null) {
            myState.pathOverrides = new ArrayList<>();
        }
        if (myState.projectId == null) {
            myState.projectId = "";
        }
        if (myState.teamId == null) {
            myState.teamId = "";
        }
        if (myState.teamName == null) {
            myState.teamName = "";
        }
        if (myState.projectName == null) {
            myState.projectName = "";
        }
        if (myState.moduleId == null) {
            myState.moduleId = "";
        }
        if (myState.moduleName == null) {
            myState.moduleName = "";
        }
        if (myState.endpointOverwriteBehavior == null || myState.endpointOverwriteBehavior.isBlank()) {
            myState.endpointOverwriteBehavior = "OVERWRITE_EXISTING";
        }
        if (myState.schemaOverwriteBehavior == null || myState.schemaOverwriteBehavior.isBlank()) {
            myState.schemaOverwriteBehavior = "AUTO_MERGE";
        }
        if (myState.apiVersion == null || myState.apiVersion.isBlank()) {
            myState.apiVersion = "1.0.0";
        }
        if (myState.apiTitle == null) {
            myState.apiTitle = "";
        }
        if (myState.basePath == null) {
            myState.basePath = "";
        }
    }

    /**
     * A detached copy carrying the account credentials, safe to hand to a
     * background task or to {@link com.jerry.code2apifox.apifox.ApifoxClient}.
     */
    public State snapshot() {
        State copy = new State();
        XmlSerializerUtil.copyBean(myState, copy);
        if (copy.rules == null) {
            copy.rules = new ArrayList<>();
        }
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        if (credentials != null) {
            copy.apifoxHost = credentials.host();
            copy.accessToken = credentials.token();
        }
        return copy;
    }

    public boolean isConfigured() {
        ApifoxCredentials credentials = ApifoxCredentials.getInstance();
        boolean hasToken = credentials != null && credentials.hasToken();
        return hasToken && myState.projectId != null && !myState.projectId.isBlank();
    }

    /** Rules that apply to methods and declare a route. */
    public List<AnnotationRule> routeRules() {
        List<AnnotationRule> result = new ArrayList<>();
        for (AnnotationRule rule : myState.rules) {
            if ("route".equals(rule.target) && !rule.classLevel) {
                result.add(rule);
            }
        }
        return result;
    }

    /** Class level rules that contribute a path prefix. */
    public List<AnnotationRule> classRouteRules() {
        List<AnnotationRule> result = new ArrayList<>();
        for (AnnotationRule rule : myState.rules) {
            if ("route".equals(rule.target) && rule.classLevel) {
                result.add(rule);
            }
        }
        return result;
    }

    /** Extra rules declared by the user; built-ins live in {@link BuiltinRules}. */
    public List<AnnotationRule> userRules() {
        return new ArrayList<>(myState.rules);
    }

    public void setUserRules(@Nullable List<AnnotationRule> rules) {
        myState.rules = rules == null ? new ArrayList<>() : new ArrayList<>(rules);
    }

    public void setControllerAnnotations(@Nullable List<String> annotations) {
        myState.controllerAnnotations = annotations == null
                ? new ArrayList<>() : new ArrayList<>(annotations);
    }

    public void setIgnoredFieldAnnotations(@Nullable List<String> annotations) {
        myState.ignoredFieldAnnotations = annotations == null
                ? new ArrayList<>() : new ArrayList<>(annotations);
    }

    public List<AnnotationRule> rulesFor(String target) {
        List<AnnotationRule> result = new ArrayList<>();
        for (AnnotationRule rule : myState.rules) {
            if (target.equals(rule.target)) {
                result.add(rule);
            }
        }
        return result;
    }
}
