package com.jerry.code2apifox.settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in knowledge about Spring MVC / JAX-RS annotations.
 *
 * <p>These rules are always active. User rules loaded from settings are merged on
 * top and win when they target the same annotation, so the basics keep working
 * while anything project-specific stays fully overridable.</p>
 */
public final class BuiltinRules {

    private BuiltinRules() {
    }

    public static List<AnnotationRule> defaults() {
        List<AnnotationRule> rules = new ArrayList<>();

        // --- Spring: class level prefix ---------------------------------------
        AnnotationRule classMapping = route("RequestMapping");
        classMapping.classLevel = true;
        rules.add(classMapping);

        // --- Spring: verb specific method mappings ----------------------------
        rules.add(fixedRoute("GetMapping", "GET"));
        rules.add(fixedRoute("PostMapping", "POST"));
        rules.add(fixedRoute("PutMapping", "PUT"));
        rules.add(fixedRoute("DeleteMapping", "DELETE"));
        rules.add(fixedRoute("PatchMapping", "PATCH"));

        AnnotationRule requestMapping = route("RequestMapping");
        requestMapping.httpMethodAttribute = "method";
        requestMapping.httpMethodEnumPrefix = "RequestMethod.";
        rules.add(requestMapping);

        // --- JAX-RS -----------------------------------------------------------
        AnnotationRule path = route("Path");
        path.classLevel = true;
        rules.add(path);

        rules.add(fixedRoute("GET", "GET"));
        rules.add(fixedRoute("POST", "POST"));
        rules.add(fixedRoute("PUT", "PUT"));
        rules.add(fixedRoute("DELETE", "DELETE"));
        rules.add(fixedRoute("PATCH", "PATCH"));

        // --- Spring parameter annotations -------------------------------------
        AnnotationRule requestParam = new AnnotationRule("param", "RequestParam");
        requestParam.paramIn = "query";
        requestParam.nameAttribute = "name";
        requestParam.requiredAttribute = "required";
        rules.add(requestParam);

        AnnotationRule pathVariable = new AnnotationRule("param", "PathVariable");
        pathVariable.paramIn = "path";
        pathVariable.nameAttribute = "name";
        rules.add(pathVariable);

        AnnotationRule requestHeader = new AnnotationRule("param", "RequestHeader");
        requestHeader.paramIn = "header";
        requestHeader.nameAttribute = "name";
        requestHeader.requiredAttribute = "required";
        rules.add(requestHeader);

        AnnotationRule cookieValue = new AnnotationRule("param", "CookieValue");
        cookieValue.paramIn = "cookie";
        cookieValue.nameAttribute = "name";
        cookieValue.requiredAttribute = "required";
        rules.add(cookieValue);

        AnnotationRule modelAttribute = new AnnotationRule("body", "ModelAttribute");
        rules.add(modelAttribute);

        AnnotationRule requestBody = new AnnotationRule("body", "RequestBody");
        rules.add(requestBody);

        // --- JAX-RS parameter annotations -------------------------------------
        AnnotationRule queryParam = new AnnotationRule("param", "QueryParam");
        queryParam.paramIn = "query";
        rules.add(queryParam);

        AnnotationRule headerParam = new AnnotationRule("param", "HeaderParam");
        headerParam.paramIn = "header";
        rules.add(headerParam);

        AnnotationRule beanParam = new AnnotationRule("body", "BeanParam");
        rules.add(beanParam);

        // --- Documentation -----------------------------------------------------
        AnnotationRule apiOperation = new AnnotationRule("description", "Operation");
        apiOperation.descriptionAttribute = "summary";
        rules.add(apiOperation);

        AnnotationRule apiOperation2 = new AnnotationRule("description", "ApiOperation");
        apiOperation2.descriptionAttribute = "value";
        rules.add(apiOperation2);

        // --- Swagger tags ------------------------------------------------------
        AnnotationRule tag = new AnnotationRule("tag", "Tag");
        tag.descriptionAttribute = "name";
        rules.add(tag);

        return rules;
    }

    private static AnnotationRule route(String annotation) {
        AnnotationRule rule = new AnnotationRule("route", annotation);
        rule.pathAttribute = "value";
        return rule;
    }

    private static AnnotationRule fixedRoute(String annotation, String method) {
        AnnotationRule rule = route(annotation);
        rule.httpMethod = method;
        return rule;
    }

    public static List<String> defaultControllers() {
        return new ArrayList<>(List.of("RestController", "Controller"));
    }

    public static List<String> defaultIgnoredFields() {
        return new ArrayList<>(List.of("JsonIgnore", "Transient"));
    }
}
