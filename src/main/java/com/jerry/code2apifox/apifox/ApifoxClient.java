package com.jerry.code2apifox.apifox;

import com.jerry.code2apifox.settings.ApifoxSettings;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Talks to the Apifox open API. Only the single call needed for this plugin is
 * implemented: importing an OpenAPI document into a project.
 *
 * <p>The client works on a settings snapshot rather than on the service itself so
 * it can be exercised by unit tests without a running application.</p>
 */
public class ApifoxClient {

    private static final String IMPORT_PATH = "/v1/projects/%s/import-openapi?locale=zh-CN";
    private static final String DEFAULT_HOST = "https://api.apifox.com";
    private static final String API_VERSION = "2024-03-28";

    private final ApifoxSettings.State state;

    public ApifoxClient(ApifoxSettings settings) {
        this(settings == null ? null : settings.snapshot());
    }

    public ApifoxClient(ApifoxSettings.State state) {
        this.state = state == null ? new ApifoxSettings.State() : state;
    }

    /** Builds the JSON body Apifox expects, wrapping the raw OpenAPI document. */
    public String buildRequestBody(String openApiJson) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("input", openApiJson);

        Map<String, Object> options = new LinkedHashMap<>();
        Integer module = parseInt(state.moduleId);
        if (module != null) {
            // Importing into a module puts the endpoints under that module's
            // "接口" tree and the schemas under its "数据模型" tree.
            options.put("moduleId", module);
        }
        options.put("endpointOverwriteBehavior",
                blankTo(state.endpointOverwriteBehavior, "OVERWRITE_EXISTING"));
        options.put("schemaOverwriteBehavior",
                blankTo(state.schemaOverwriteBehavior, "AUTO_MERGE"));
        options.put("updateFolderOfChangedEndpoint", state.updateFolderOfChangedEndpoint);
        options.put("prependBasePath", state.prependBasePath);
        body.put("options", options);

        return com.jerry.code2apifox.util.Json.write(body);
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static Integer parseInt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public String endpointUrl() {
        String host = state.apifoxHost;
        if (host == null || host.isBlank()) {
            host = DEFAULT_HOST;
        }
        host = host.replaceAll("/+$", "");
        return host + String.format(IMPORT_PATH, nullToEmpty(state.projectId).trim());
    }

    public boolean isConfigured() {
        return !nullToEmpty(state.accessToken).isBlank() && !nullToEmpty(state.projectId).isBlank();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    public Result upload(String openApiJson) {
        if (!isConfigured()) {
            return Result.error("请先在设置中填写 Apifox 访问令牌并选择项目");
        }
        String url = endpointUrl();
        String payload = buildRequestBody(openApiJson);

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(90))
                    .header("Authorization", "Bearer " + nullToEmpty(state.accessToken).trim())
                    .header("X-Apifox-Api-Version", API_VERSION)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException e) {
            return Result.error("Apifox 地址无效: " + url);
        }

        try {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            String body = response.body();
            if (status >= 200 && status < 300) {
                return Result.ok(status, body);
            }
            return Result.error(status, friendlyError(status, body));
        } catch (IOException e) {
            return Result.error("网络请求失败: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.error("请求被中断");
        }
    }

    private static String friendlyError(int status, String body) {
        return switch (status) {
            case 401 -> "访问令牌无效或已过期 (401): " + body;
            case 403 -> "没有权限操作该项目 (403): " + body;
            case 404 -> "项目不存在或路径错误 (404): " + body;
            case 422 -> "请求参数不合法 (422): " + body;
            case 429 -> "请求过于频繁 (429)，请稍后重试";
            default -> "HTTP " + status + ": " + body;
        };
    }

    /** Simple outcome carrier so callers do not need to parse exceptions. */
    public static class Result {
        public final boolean success;
        public final int status;
        public final String message;

        private Result(boolean success, int status, String message) {
            this.success = success;
            this.status = status;
            this.message = message;
        }

        static Result ok(int status, String message) {
            return new Result(true, status, message);
        }

        static Result error(String message) {
            return new Result(false, -1, message);
        }

        static Result error(int status, String message) {
            return new Result(false, status, message);
        }
    }
}
