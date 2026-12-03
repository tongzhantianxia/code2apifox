package com.jerry.code2apifox.settings;

import com.jerry.code2apifox.model.AnnotationUtil;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiParameter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Merges built-in Spring/JAX-RS knowledge with the user's rules and answers
 * concrete questions about one method or parameter.
 */
public class RuleMapper {

    private final List<AnnotationRule> routeRules = new ArrayList<>();
    private final List<AnnotationRule> classRouteRules = new ArrayList<>();
    private final Map<String, AnnotationRule> paramRules = new LinkedHashMap<>();
    private final Map<String, AnnotationRule> bodyRules = new LinkedHashMap<>();
    private final Map<String, AnnotationRule> descriptionRules = new LinkedHashMap<>();
    private final Map<String, AnnotationRule> tagRules = new LinkedHashMap<>();
    private final Map<String, AnnotationRule> requiredRules = new LinkedHashMap<>();
    private final List<String> controllerAnnotations = new ArrayList<>();
    private final List<String> ignoredFieldAnnotations = new ArrayList<>();
    private final Map<String, List<String>> pathOverrides = new LinkedHashMap<>();
    private final boolean requireControllerAnnotation;

    /** Annotations that mark a class or handler as excluded from the document. */
    /** Parameter annotations whose value the server supplies, never the caller. */
    private static final List<String> INJECTED_PARAMETER_ANNOTATIONS = List.of(
            "RequestAttribute", "SessionAttribute", "AuthenticationPrincipal", "CurrentUser");

    /** Parameter annotations carrying a {@code hidden} flag. */
    private static final List<String> HIDDEN_PARAMETER_ANNOTATIONS = List.of(
            "io.swagger.v3.oas.annotations.Parameter", "ApiParam");

    private static final List<String> HIDDEN_ANNOTATIONS = List.of(
            "io.swagger.v3.oas.annotations.Hidden",
            "io.swagger.annotations.ApiIgnore");

    /** Whether a class must carry a controller marker before its routes are read. */
    public boolean isRequireControllerAnnotation() {
        return requireControllerAnnotation;
    }

    public RuleMapper(ApifoxSettings settings) {
        this(settings == null ? null : settings.snapshot());
    }

    public RuleMapper(ApifoxSettings.State state) {
        List<AnnotationRule> merged = new ArrayList<>(BuiltinRules.defaults());
        merged.addAll(contributedRules());
        if (state != null && state.rules != null) {
            merged.addAll(state.rules);
        }
        this.requireControllerAnnotation = state == null || state.requireControllerAnnotation;

        for (AnnotationRule rule : merged) {
            if (rule.annotation == null || rule.annotation.isBlank()) {
                continue;
            }
            switch (rule.target) {
                case "route" -> {
                    if (rule.classLevel) {
                        putOrReplace(classRouteRules, rule);
                    } else {
                        putOrReplace(routeRules, rule);
                    }
                }
                case "param" -> putOrReplaceValue(paramRules, rule);
                case "body" -> putOrReplaceValue(bodyRules, rule);
                case "description" -> putOrReplaceValue(descriptionRules, rule);
                case "tag" -> putOrReplaceValue(tagRules, rule);
                case "required" -> putOrReplaceValue(requiredRules, rule);
                case "controller" -> {
                    // Contributed as a controller marker below.
                }
                case "ignore" -> {
                    // Contributed as an ignored-field marker below.
                }
                default -> {
                }
            }
        }

        controllerAnnotations.addAll(state == null || state.controllerAnnotations == null
                ? BuiltinRules.defaultControllers() : state.controllerAnnotations);
        ignoredFieldAnnotations.addAll(state == null || state.ignoredFieldAnnotations == null
                ? BuiltinRules.defaultIgnoredFields() : state.ignoredFieldAnnotations);

        if (state != null && state.pathOverrides != null) {
            for (String entry : state.pathOverrides) {
                putOverride(entry);
            }
        }

        // Rules declared with the "controller" or "ignore" target extend the scope
        // lists, so the settings UI exposes them without extra bookkeeping.
        for (AnnotationRule rule : merged) {
            if (rule.annotation == null || rule.annotation.isBlank() || rule.target == null) {
                continue;
            }
            if ("controller".equals(rule.target) && !controllerAnnotations.contains(rule.annotation)) {
                controllerAnnotations.add(rule.annotation);
            }
            if ("ignore".equals(rule.target) && !ignoredFieldAnnotations.contains(rule.annotation)) {
                ignoredFieldAnnotations.add(rule.annotation);
            }
        }
    }

    /**
     * Rules contributed by other plugins through the
     * {@code com.jerry.code2apifox.annotationRules} extension point. Failures in a
     * contributed provider must never break generation, so each one is isolated.
     */
    private static List<AnnotationRule> contributedRules() {
        List<AnnotationRule> result = new ArrayList<>();
        try {
            for (AnnotationRuleProvider provider : AnnotationRuleProvider.EP_NAME.getExtensionList()) {
                try {
                    List<AnnotationRule> rules = provider.getRules();
                    if (rules != null) {
                        for (AnnotationRule rule : rules) {
                            if (rule != null && rule.annotation != null && !rule.annotation.isBlank()) {
                                result.add(rule);
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // A broken third-party provider should not abort the scan.
                }
            }
        } catch (Exception ignored) {
            // Extension point is missing (e.g. in a test harness); built-ins still work.
        }
        return result;
    }

    /** Parses one {@code ClassName=/prefix} entry of the path override list. */
    private void putOverride(String entry) {
        if (entry == null) {
            return;
        }
        int split = entry.indexOf('=');
        if (split <= 0) {
            return;
        }
        String className = entry.substring(0, split).trim();
        String prefix = entry.substring(split + 1).trim();
        if (className.isEmpty()) {
            return;
        }
        List<String> prefixes = pathOverrides.computeIfAbsent(className, key -> new ArrayList<>());
        if (!prefixes.contains(prefix)) {
            prefixes.add(prefix);
        }
    }

    /**
     * Prefixes declared by hand for a class whose prefix cannot be discovered.
     *
     * <p>An SDK interface may have no implementation in the project at all: the
     * class carrying the {@code @RequestMapping} lives in another repository. The
     * override list lets the user state the missing fragment instead of editing
     * the sources or the plugin.</p>
     */
    public List<String> overridePathsFor(PsiClass psiClass) {
        List<String> result = new ArrayList<>();
        if (psiClass == null) {
            return result;
        }
        String qualifiedName = psiClass.getQualifiedName();
        String simpleName = psiClass.getName();
        for (Map.Entry<String, List<String>> entry : pathOverrides.entrySet()) {
            String key = entry.getKey();
            if (key.equals(qualifiedName) || key.equals(simpleName)) {
                for (String prefix : entry.getValue()) {
                    if (!result.contains(prefix)) {
                        result.add(prefix);
                    }
                }
            }
        }
        return result;
    }

    private static void putOrReplace(List<AnnotationRule> list, AnnotationRule rule) {
        list.removeIf(existing -> sameAnnotation(existing.annotation, rule.annotation));
        list.add(rule);
    }

    private static void putOrReplaceValue(Map<String, AnnotationRule> map, AnnotationRule rule) {
        map.keySet().removeIf(key -> sameAnnotation(key, rule.annotation));
        map.put(rule.annotation, rule);
    }

    private static boolean sameAnnotation(String a, String b) {
        return a.equals(b) || a.endsWith("." + b) || b.endsWith("." + a);
    }

    public List<AnnotationRule> getRouteRules() {
        return routeRules;
    }

    public List<AnnotationRule> getClassRouteRules() {
        return classRouteRules;
    }

    public List<String> getControllerAnnotations() {
        return controllerAnnotations;
    }

    public List<String> getIgnoredFieldAnnotations() {
        return ignoredFieldAnnotations;
    }

    // -------------------------------------------------------------------
    // Method level queries
    // -------------------------------------------------------------------

    /**
     * All route declarations found on a method.
     *
     * <p>Annotations declared as method rules produce one mapping each. Annotations
     * declared as class level rules but written on the method (JAX-RS {@code @Path}
     * on a sub-resource method, for instance) contribute an extra path segment,
     * because a path is always prefix-first / suffix-last.</p>
     */
    public List<RouteMatch> routeMatches(PsiMethod method) {
        List<RouteMatch> declarations = new ArrayList<>();
        for (AnnotationRule rule : routeRules) {
            RouteMatch match = matchFor(method, rule);
            if (match != null) {
                declarations.add(match);
            }
        }

        List<RouteMatch> prefixes = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (RouteMatch match : declarations) {
            seen.add(simpleName(match.rule.annotation));
        }
        for (AnnotationRule rule : classRouteRules) {
            if (rule.annotation == null || rule.annotation.isBlank() || !seen.add(simpleName(rule.annotation))) {
                continue;
            }
            RouteMatch match = matchFor(method, rule);
            if (match != null) {
                prefixes.add(match);
            }
        }

        if (declarations.isEmpty()) {
            // A method carrying only a path annotation still declares a route.
            return prefixes;
        }
        for (RouteMatch declaration : declarations) {
            for (RouteMatch prefix : prefixes) {
                // The method's own path stays in front: a class level annotation
                // written on a method (JAX-RS sub-resource @Path) appends to it.
                declaration.paths = joinAll(declaration.paths, prefix.paths);
            }
        }
        return declarations;
    }

    private RouteMatch matchFor(PsiMethod method, AnnotationRule rule) {
        PsiAnnotation annotation = AnnotationUtil.find(method, rule.annotation);
        if (annotation == null) {
            return null;
        }
        RouteMatch match = new RouteMatch();
        match.rule = rule;
        match.annotation = annotation;
        List<String> values = pathValues(annotation, rule.pathAttribute);
        match.paths = normalizePaths(values);
        match.httpMethod = resolveVerb(rule, annotation);
        return match;
    }

    public String resolveVerb(AnnotationRule rule, PsiAnnotation annotation) {
        if (rule.httpMethod != null && !rule.httpMethod.isBlank()) {
            return rule.httpMethod.toUpperCase();
        }
        if (rule.httpMethodAttribute != null && !rule.httpMethodAttribute.isBlank()) {
            String raw = AnnotationUtil.singleValue(annotation);
            if (annotation.findDeclaredAttributeValue(rule.httpMethodAttribute) != null) {
                // enum array such as {RequestMethod.GET, RequestMethod.POST}
                com.intellij.psi.PsiAnnotationMemberValue value =
                        annotation.findDeclaredAttributeValue(rule.httpMethodAttribute);
                String text = value == null ? null : value.getText();
                if (text != null) {
                    String verb = extractVerb(text);
                    if (verb != null) {
                        return verb;
                    }
                }
            }
            if (raw != null) {
                String verb = extractVerb(raw);
                if (verb != null) {
                    return verb;
                }
            }
        }
        return null;
    }

    private static String extractVerb(String text) {
        String cleaned = text.replace("{", " ").replace("}", " ").replace(",", " ");
        for (String part : cleaned.split("\\s+")) {
            String token = part.trim();
            int dot = token.lastIndexOf('.');
            if (dot >= 0) {
                token = token.substring(dot + 1);
            }
            switch (token) {
                case "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS", "TRACE" -> {
                    return token;
                }
                default -> {
                }
            }
        }
        return null;
    }

    /**
     * Path prefixes declared on the owner, already concatenated.
     *
     * <p>Every path annotation counts, whether its rule is declared as a class level
     * rule or as a method rule: what the user writes on the class is a prefix and must
     * end up in front of the method path. Prefixes are concatenated in source order,
     * so {@code @RequestMapping("/api") @Prefix("/v1")} yields {@code /api/v1}, while
     * several values of a single annotation stay alternatives
     * (Spring's {@code @RequestMapping({"/a","/b"})}).</p>
     */
    /**
     * Path prefixes of a class, including the ones declared on its super types.
     *
     * <p>A handler is often declared on an interface while the implementation
     * carries its own {@code @RequestMapping}: both fragments belong in the URL.
     * The implementation's own prefix comes first, then the nearest super type,
     * so a diamond hierarchy contributes each fragment exactly once.</p>
     */
    public List<String> classPathsWithSupers(PsiClass psiClass) {
        // A prefix repeated across the hierarchy must be applied once only: a project
        // commonly mirrors its own path annotation on the framework mapping of the
        // implementation, and both describe the same URL fragment.
        Set<java.util.Set<String>> applied = new LinkedHashSet<>();
        for (List<String> group : prefixGroups(psiClass)) {
            applied.add(normalizedGroup(group));
        }
        List<String> result = classPaths(psiClass);
        for (PsiClass superType : hierarchy(psiClass)) {
            List<List<String>> groups = new ArrayList<>();
            boolean added = false;
            for (List<String> group : prefixGroups(superType)) {
                if (applied.add(normalizedGroup(group))) {
                    groups.add(group);
                    added = true;
                }
            }
            if (added) {
                result = joinAll(result, concatenate(groups));
            }
        }
        return result;
    }

    /**
     * Comparable form of one path annotation's values, so the same fragment written
     * with or without a leading slash ("datasetTree" vs "/datasetTree") is recognised
     * as one prefix rather than being applied twice.
     */
    private static java.util.Set<String> normalizedGroup(List<String> group) {
        java.util.Set<String> normalized = new java.util.TreeSet<>();
        for (String value : group) {
            String trimmed = value == null ? "" : value.trim();
            while (trimmed.startsWith("/")) {
                trimmed = trimmed.substring(1);
            }
            normalized.add(trimmed);
        }
        return normalized;
    }

    /** Concatenates alternative path groups into concrete prefixes. */
    private static List<String> concatenate(List<List<String>> groups) {
        List<String> prefixes = new ArrayList<>(List.of(""));
        for (List<String> group : groups) {
            List<String> next = new ArrayList<>();
            for (String prefix : prefixes) {
                for (String value : group) {
                    next.add(concatPath(prefix, value));
                }
            }
            prefixes = next;
        }
        return prefixes;
    }

    /** Super classes and interfaces reachable from {@code psiClass}, nearest first. */
    public static List<PsiClass> hierarchyOf(PsiClass psiClass) {
        return hierarchy(psiClass);
    }

    private static List<PsiClass> hierarchy(PsiClass psiClass) {
        List<PsiClass> result = new ArrayList<>();
        if (psiClass == null) {
            return result;
        }
        Set<String> visited = new LinkedHashSet<>();
        String ownName = psiClass.getQualifiedName();
        if (ownName != null) {
            visited.add(ownName);
        }
        List<PsiClass> pending = new ArrayList<>();
        for (PsiClass superType : psiClass.getSupers()) {
            pending.add(superType);
        }
        while (!pending.isEmpty()) {
            PsiClass next = pending.remove(0);
            String name = next.getQualifiedName();
            if ("java.lang.Object".equals(name)) {
                continue;
            }
            if (name != null && !visited.add(name)) {
                continue;
            }
            result.add(next);
            for (PsiClass superType : next.getSupers()) {
                pending.add(superType);
            }
        }
        return result;
    }

    public List<String> classPaths(PsiModifierListOwner owner) {
        List<String> prefixes = new ArrayList<>();
        prefixes.add("");
        for (List<String> group : prefixGroups(owner)) {
            List<String> next = new ArrayList<>();
            for (String prefix : prefixes) {
                for (String value : group) {
                    next.add(concatPath(prefix, value));
                }
            }
            prefixes = next;
        }
        return prefixes;
    }

    /** One group of alternative path values per path annotation, in source order. */
    private List<List<String>> prefixGroups(PsiModifierListOwner owner) {
        List<List<String>> groups = new ArrayList<>();
        PsiModifierList modifiers = owner == null ? null : owner.getModifierList();
        if (modifiers == null) {
            return groups;
        }
        Set<String> seen = new LinkedHashSet<>();
        Set<java.util.Set<String>> seenValues = new LinkedHashSet<>();
        for (PsiAnnotation annotation : modifiers.getAnnotations()) {
            String name = annotationName(annotation);
            if (name == null || !seen.add(name)) {
                continue;
            }
            AnnotationRule rule = pathRuleFor(name);
            if (rule == null) {
                continue;
            }
            List<String> values = pathValues(annotation, rule.pathAttribute);
            List<String> group = values.isEmpty() ? List.of("") : values;
            // Two annotations may state the same prefix: a project often mirrors its
            // own path annotation on the framework mapping. Repeating an identical
            // fragment would double the segment, so it is kept once.
            if (!seenValues.add(normalizedGroup(group))) {
                continue;
            }
            groups.add(group);
        }
        return groups;
    }

    /** The rule describing how to read a path from the named annotation. */
    private AnnotationRule pathRuleFor(String simpleName) {
        for (AnnotationRule rule : classRouteRules) {
            if (rule.annotation != null && simpleName(rule.annotation).equals(simpleName)) {
                return rule;
            }
        }
        for (AnnotationRule rule : routeRules) {
            if (rule.annotation != null && simpleName(rule.annotation).equals(simpleName)) {
                return rule;
            }
        }
        return null;
    }

    /** Simple name of the annotation as written in source, qualified name as fallback. */
    private static String annotationName(PsiAnnotation annotation) {
        if (annotation.getNameReferenceElement() != null) {
            String written = annotation.getNameReferenceElement().getText();
            if (written != null && !written.isBlank()) {
                return simpleName(written.trim());
            }
        }
        return annotation.getQualifiedName() == null ? null : simpleName(annotation.getQualifiedName());
    }

    // -------------------------------------------------------------------
    // Parameter level queries
    // -------------------------------------------------------------------

    public ParamBinding resolveParameter(PsiParameter parameter) {
        if (isInjected(parameter)) {
            ParamBinding injected = new ParamBinding();
            injected.in = "ignore";
            return injected;
        }
        for (Map.Entry<String, AnnotationRule> entry : paramRules.entrySet()) {
            PsiAnnotation annotation = AnnotationUtil.find(parameter, entry.getKey());
            if (annotation == null) {
                continue;
            }
            AnnotationRule rule = entry.getValue();
            ParamBinding binding = new ParamBinding();
            binding.rule = rule;
            binding.in = rule.paramIn == null || rule.paramIn.isBlank() ? "query" : rule.paramIn;
            binding.name = resolveName(rule, annotation, parameter);
            binding.required = resolveRequired(rule, annotation, binding.in)
                    || matchesRequiredRule(parameter);
            // Only an explicit description attribute feeds the description; the name
            // attribute is the parameter name and must never leak into it.
            binding.description = rule.descriptionAttribute == null || rule.descriptionAttribute.isBlank()
                    ? null
                    : AnnotationUtil.stringValue(annotation, rule.descriptionAttribute);
            return binding;
        }
        // @RequestBody / @ModelAttribute switch the parameter to the body
        for (Map.Entry<String, AnnotationRule> entry : bodyRules.entrySet()) {
            if (AnnotationUtil.find(parameter, entry.getKey()) != null) {
                ParamBinding binding = new ParamBinding();
                binding.in = "body";
                binding.required = true;
                return binding;
            }
        }
        return null;
    }

    /**
     * Server-side injections carry a value the client must not send: a request
     * attribute is filled from the session, and Spring's {@code @ModelAttribute}
     * on a framework type is a model object, not payload. Treating them as data
     * would publish session fields as query parameters.
     */
    private static boolean isInjected(PsiParameter parameter) {
        for (String annotation : INJECTED_PARAMETER_ANNOTATIONS) {
            if (AnnotationUtil.find(parameter, annotation) != null) {
                return true;
            }
        }
        for (String annotation : HIDDEN_PARAMETER_ANNOTATIONS) {
            PsiAnnotation found = AnnotationUtil.find(parameter, annotation);
            if (found != null && AnnotationUtil.booleanValue(found, "hidden")) {
                return true;
            }
        }
        return false;
    }

    private static String resolveName(AnnotationRule rule, PsiAnnotation annotation, PsiParameter parameter) {
        String name = null;
        if (rule.nameAttribute != null && !rule.nameAttribute.isBlank()) {
            name = AnnotationUtil.stringValue(annotation, rule.nameAttribute);
        }
        if (name == null || name.isBlank()) {
            name = AnnotationUtil.singleValue(annotation);
        }
        if (name == null || name.isBlank()) {
            name = parameter.getName();
        }
        return name;
    }

    /** A parameter carrying a user-declared "required" marker annotation. */
    public boolean matchesRequiredRule(PsiParameter parameter) {
        for (String annotation : requiredRules.keySet()) {
            if (AnnotationUtil.find(parameter, annotation) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean resolveRequired(AnnotationRule rule, PsiAnnotation annotation, String in) {
        if ("path".equals(in)) {
            return true;
        }
        if (rule.requiredAttribute != null && !rule.requiredAttribute.isBlank()) {
            com.intellij.psi.PsiAnnotationMemberValue value =
                    annotation.findDeclaredAttributeValue(rule.requiredAttribute);
            if (value instanceof com.intellij.psi.PsiLiteralExpression literal) {
                return Boolean.TRUE.equals(literal.getValue());
            }
            // Not declared: Spring's default is required = true.
            return true;
        }
        return false;
    }

    public String descriptionFor(PsiMethod method) {
        for (Map.Entry<String, AnnotationRule> entry : descriptionRules.entrySet()) {
            PsiAnnotation annotation = AnnotationUtil.find(method, entry.getKey());
            if (annotation == null) {
                continue;
            }
            AnnotationRule rule = entry.getValue();
            String attribute = rule.descriptionAttribute == null || rule.descriptionAttribute.isBlank()
                    ? "value" : rule.descriptionAttribute;
            String value = AnnotationUtil.stringValue(annotation, attribute);
            if (value == null || value.isBlank()) {
                value = AnnotationUtil.singleValue(annotation);
            }
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    public List<String> tagsFor(PsiModifierListOwner owner) {
        List<String> tags = new ArrayList<>();
        for (Map.Entry<String, AnnotationRule> entry : tagRules.entrySet()) {
            PsiAnnotation annotation = AnnotationUtil.find(owner, entry.getKey());
            if (annotation == null) {
                continue;
            }
            AnnotationRule rule = entry.getValue();
            String attribute = rule.descriptionAttribute == null || rule.descriptionAttribute.isBlank()
                    ? "value" : rule.descriptionAttribute;
            tags.addAll(AnnotationUtil.stringValues(annotation, attribute));
        }
        return tags;
    }

    /**
     * Whether the element is marked as hidden from the API documentation.
     *
     * <p>Swagger expresses this two ways: the dedicated {@code @Hidden} annotation,
     * or {@code hidden = true} on {@code @Operation} / {@code @ApiOperation}. Hidden
     * routes must not reach the generated document.</p>
     */
    public boolean isHidden(PsiModifierListOwner owner) {
        if (owner == null) {
            return false;
        }
        for (String annotation : HIDDEN_ANNOTATIONS) {
            if (AnnotationUtil.hasQualifiedAnnotation(owner, annotation)) {
                return true;
            }
        }
        for (Map.Entry<String, AnnotationRule> entry : descriptionRules.entrySet()) {
            PsiAnnotation annotation = AnnotationUtil.find(owner, entry.getKey());
            if (annotation != null && AnnotationUtil.booleanValue(annotation, "hidden")) {
                return true;
            }
        }
        return false;
    }

    public boolean isController(PsiModifierListOwner owner) {
        return AnnotationUtil.hasAny(owner, controllerAnnotations);
    }

    /**
     * Whether a class should be treated as an endpoint container.
     *
     * <p>When the controller annotation is required, a class qualifies if it carries
     * a controller annotation <em>or</em> a class level route annotation (JAX-RS
     * {@code @Path} resources have no {@code @RestController}). When it is not
     * required, every class declaring a route on a method is scanned.</p>
     */
    public boolean acceptsAsController(PsiClass psiClass) {
        if (isController(psiClass)) {
            return true;
        }
        if (!requireControllerAnnotation) {
            return true;
        }
        // Any annotation that contributes a path also marks the class as a resource:
        // the user put a URL fragment there, which only makes sense on a controller.
        // Super types count too: the mapping is often declared on the interface.
        if (!prefixGroups(psiClass).isEmpty()) {
            return true;
        }
        for (PsiClass superType : hierarchy(psiClass)) {
            if (isController(superType) || !prefixGroups(superType).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public boolean isIgnoredField(PsiModifierListOwner owner) {
        for (String annotation : ignoredFieldAnnotations) {
            if (AnnotationUtil.find(owner, annotation) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads a path attribute that the user may have declared as a comma separated
     * list, e.g. {@code value,path} for annotations carrying either spelling.
     */
    private static List<String> pathValues(PsiAnnotation annotation, String attributes) {
        if (attributes == null || attributes.isBlank()) {
            return AnnotationUtil.stringValues(annotation, "value");
        }
        List<String> result = new ArrayList<>();
        for (String attribute : attributes.split("[,，\\s]+")) {
            String name = attribute.trim();
            if (!name.isEmpty()) {
                result.addAll(AnnotationUtil.stringValues(annotation, name));
            }
        }
        return result;
    }

    private static String simpleName(String annotation) {
        int dot = annotation.lastIndexOf('.');
        return dot >= 0 ? annotation.substring(dot + 1) : annotation;
    }

    /** Joins two path fragments, prefix first, without touching the other side's shape. */
    static String concatPath(String prefix, String suffix) {
        String left = prefix == null ? "" : prefix.trim();
        String right = suffix == null ? "" : suffix.trim();
        if (left.isEmpty()) {
            return right;
        }
        if (right.isEmpty()) {
            return left;
        }
        return left.replaceAll("/+$", "") + "/" + right.replaceAll("^/+", "");
    }

    /** Cross product of two path lists, keeping the left fragment in front. */
    private static List<String> joinAll(List<String> prefixes, List<String> suffixes) {
        List<String> result = new ArrayList<>();
        for (String prefix : prefixes) {
            for (String suffix : suffixes) {
                result.add(concatPath(prefix, suffix));
            }
        }
        return result;
    }

    private static List<String> normalizePaths(List<String> values) {
        if (values.isEmpty()) {
            return new ArrayList<>(List.of(""));
        }
        return new ArrayList<>(values);
    }

    public static class RouteMatch {
        public AnnotationRule rule;
        public PsiAnnotation annotation;
        public List<String> paths;
        public String httpMethod;
    }

    public static class ParamBinding {
        public AnnotationRule rule;
        public String in;
        public String name;
        public boolean required;
        public String description;
    }
}
