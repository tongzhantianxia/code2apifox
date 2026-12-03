package com.jerry.code2apifox.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable-ish description of one HTTP endpoint discovered in the source code.
 */
public class ApiEndpoint {

    private String className;
    private String methodName;
    private String description;
    private String httpMethod = "GET";
    private final List<String> paths = new ArrayList<>();
    private final List<Param> params = new ArrayList<>();
    private Body body;
    private String responseType;
    private String responseDescription;
    private final Map<String, Object> responseSchema = new LinkedHashMap<>();
    private final List<String> tags = new ArrayList<>();
    private boolean deprecated;

    public static class Param {
        public String name;
        public String in = "query";
        public boolean required;
        public String description;
        /** OpenAPI schema fragment: type, format, items, enum ... */
        public Map<String, Object> schema = new LinkedHashMap<>();
        public String example;

        public Param(String name) {
            this.name = name;
        }
    }

    public static class Body {
        public String description;
        public boolean required;
        /** "application/json" or "multipart/form-data" */
        public String contentType = "application/json";
        public Map<String, Object> schema = new LinkedHashMap<>();
    }

    public String getClassName() {
        return className;
    }

    public void setClassName(String className) {
        this.className = className;
    }

    public String getMethodName() {
        return methodName;
    }

    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public void setHttpMethod(String httpMethod) {
        this.httpMethod = httpMethod;
    }

    public List<String> getPaths() {
        return paths;
    }

    public List<Param> getParams() {
        return params;
    }

    public Body getBody() {
        return body;
    }

    public void setBody(Body body) {
        this.body = body;
    }

    public String getResponseType() {
        return responseType;
    }

    public void setResponseType(String responseType) {
        this.responseType = responseType;
    }

    public String getResponseDescription() {
        return responseDescription;
    }

    public void setResponseDescription(String responseDescription) {
        this.responseDescription = responseDescription;
    }

    public Map<String, Object> getResponseSchema() {
        return responseSchema;
    }

    public List<String> getTags() {
        return tags;
    }

    public boolean isDeprecated() {
        return deprecated;
    }

    public void setDeprecated(boolean deprecated) {
        this.deprecated = deprecated;
    }

    /** Unique operation id used as the OpenAPI operationId and as the Apifox endpoint name. */
    public String operationId() {
        String base = (className == null ? "" : className) + "_" + (methodName == null ? "" : methodName);
        return base.replaceAll("[^A-Za-z0-9_]", "_");
    }

    public String displayName() {
        return (className == null ? "" : className) + "." + (methodName == null ? "" : methodName);
    }
}
