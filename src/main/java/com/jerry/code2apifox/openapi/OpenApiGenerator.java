package com.jerry.code2apifox.openapi;

import com.jerry.code2apifox.model.ApiEndpoint;
import com.jerry.code2apifox.model.SchemaRegistry;
import com.jerry.code2apifox.settings.ApifoxSettings;
import com.jerry.code2apifox.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Renders scan results as an OpenAPI 3.0.1 document.
 */
public class OpenApiGenerator {

    public String generate(List<ApiEndpoint> endpoints, SchemaRegistry registry, ApifoxSettings settings) {
        return generate(endpoints, registry, settings == null ? new ApifoxSettings.State() : settings.snapshot());
    }

    public String generate(List<ApiEndpoint> endpoints, SchemaRegistry registry, ApifoxSettings.State state) {
        ApifoxSettings.State snapshot = state == null ? new ApifoxSettings.State() : state;
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("openapi", "3.0.1");

        Map<String, Object> info = new LinkedHashMap<>();
        String title = snapshot.apiTitle;
        if (title == null || title.isBlank()) {
            title = "Code2Apifox API";
        }
        info.put("title", title);
        info.put("version", snapshot.apiVersion == null || snapshot.apiVersion.isBlank()
                ? "1.0.0" : snapshot.apiVersion);
        root.put("info", info);

        String basePath = snapshot.basePath;
        if (basePath != null && !basePath.isBlank()) {
            Map<String, Object> server = new LinkedHashMap<>();
            server.put("url", basePath);
            root.put("servers", new ArrayList<>(List.of(server)));
        }

        // Group endpoints by path so several verbs on one path share an entry.
        Map<String, Map<String, Object>> paths = new TreeMap<>();
        Map<String, Integer> operationIds = new LinkedHashMap<>();
        for (ApiEndpoint endpoint : endpoints) {
            for (String rawPath : endpoint.getPaths()) {
                String path = normalizePath(rawPath);
                Map<String, Object> pathItem = paths.computeIfAbsent(path, k -> new LinkedHashMap<>());
                String verb = endpoint.getHttpMethod().toLowerCase();
                if (pathItem.containsKey(verb)) {
                    // OpenAPI allows one operation per method/path pair. The first
                    // controller wins so the output stays deterministic.
                    continue;
                }
                String operationId = endpoint.operationId();
                int seen = operationIds.merge(operationId, 1, Integer::sum);
                if (seen > 1) {
                    operationId = operationId + "_" + seen;
                }
                pathItem.put(verb, buildOperation(endpoint, operationId, path));
            }
        }
        root.put("paths", paths);

        Map<String, Object> components = new LinkedHashMap<>();
        Map<String, Map<String, Object>> schemas = registry.getComponents();
        if (!schemas.isEmpty()) {
            components.put("schemas", schemas);
        }
        if (!components.isEmpty()) {
            root.put("components", components);
        }

        return Json.write(root);
    }

    /** Matches {@code {id}} placeholders inside a route template. */
    private static final java.util.regex.Pattern PATH_VARIABLE =
            java.util.regex.Pattern.compile("\\{([^}/]+)}");

    private static String normalizePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return "/";
        }
        String path = raw.trim();
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        path = path.replaceAll("/{2,}", "/");
        if (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    private Map<String, Object> buildOperation(ApiEndpoint endpoint, String operationId, String path) {
        Map<String, Object> operation = new LinkedHashMap<>();
        operation.put("summary", endpoint.getDescription() == null || endpoint.getDescription().isBlank()
                ? endpoint.displayName() : endpoint.getDescription());
        operation.put("operationId", operationId);
        if (!endpoint.getTags().isEmpty()) {
            operation.put("tags", new ArrayList<>(endpoint.getTags()));
        }
        if (endpoint.getDescription() != null && !endpoint.getDescription().isBlank()) {
            operation.put("description", endpoint.getDescription());
        }
        if (endpoint.isDeprecated()) {
            operation.put("deprecated", true);
        }

        Set<String> templateVariables = new LinkedHashSet<>();
        java.util.regex.Matcher matcher = PATH_VARIABLE.matcher(path);
        while (matcher.find()) {
            templateVariables.add(matcher.group(1));
        }

        List<Object> parameters = new ArrayList<>();
        for (ApiEndpoint.Param param : endpoint.getParams()) {
            if ("path".equals(param.in) && !templateVariables.contains(param.name)) {
                // The same handler can map both "/" and "/{id}"; a path parameter
                // that is not in this template would make the document invalid.
                continue;
            }
            Map<String, Object> parameter = new LinkedHashMap<>();
            parameter.put("name", param.name);
            parameter.put("in", param.in == null ? "query" : param.in);
            parameter.put("required", param.required);
            if (param.description != null && !param.description.isBlank()) {
                parameter.put("description", param.description);
            }
            Map<String, Object> schema = new LinkedHashMap<>(param.schema);
            if (schema.isEmpty()) {
                schema.put("type", "string");
            }
            parameter.put("schema", schema);
            parameters.add(parameter);
        }
        if (!parameters.isEmpty()) {
            operation.put("parameters", parameters);
        }

        if (endpoint.getBody() != null) {
            ApiEndpoint.Body body = endpoint.getBody();
            Map<String, Object> requestBody = new LinkedHashMap<>();
            if (body.description != null && !body.description.isBlank()) {
                requestBody.put("description", body.description);
            }
            requestBody.put("required", body.required);
            Map<String, Object> content = new LinkedHashMap<>();
            Map<String, Object> media = new LinkedHashMap<>();
            Map<String, Object> schema = new LinkedHashMap<>(body.schema);
            if (schema.isEmpty()) {
                schema.put("type", "object");
            }
            media.put("schema", schema);
            content.put(body.contentType == null ? "application/json" : body.contentType, media);
            requestBody.put("content", content);
            operation.put("requestBody", requestBody);
        }

        Map<String, Object> responses = new LinkedHashMap<>();
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("description", endpoint.getResponseDescription() == null
                ? "OK" : endpoint.getResponseDescription());
        if (!endpoint.getResponseSchema().isEmpty()) {
            Map<String, Object> content = new LinkedHashMap<>();
            Map<String, Object> media = new LinkedHashMap<>();
            media.put("schema", endpoint.getResponseSchema());
            content.put("application/json", media);
            ok.put("content", content);
        }
        responses.put("200", ok);
        operation.put("responses", responses);

        return operation;
    }
}
