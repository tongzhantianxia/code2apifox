package com.jerry.code2apifox.apifox;

import com.jerry.code2apifox.util.Json;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads the Apifox team / project / module tree so the settings page can offer
 * pickers instead of asking the user to copy numeric ids out of the web UI.
 *
 * <p>Only read-only calls live here; uploading stays in {@link ApifoxClient}.</p>
 */
public class ApifoxMetadataClient {

    private static final String DEFAULT_HOST = "https://api.apifox.com";
    private static final String API_VERSION = "2024-03-28";
    private static final String TEAMS_PATH = "/v1/teams?locale=zh-CN";
    private static final String PROJECTS_PATH = "/v1/teams/%d/projects?locale=zh-CN";
    private static final String MODULES_PATH = "/api/v1/projects/%d/modules?locale=zh-CN";

    /** One selectable entry; {@link #toString()} is what the combo box renders. */
    public static final class Option {
        public final long id;
        public final String name;

        public Option(long id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public String toString() {
            return name == null || name.isBlank() ? String.valueOf(id) : name;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Option option && option.id == id;
        }

        @Override
        public int hashCode() {
            return Long.hashCode(id);
        }
    }

    /** Raised for anything the settings page should show to the user verbatim. */
    public static class ApiException extends Exception {
        public ApiException(String message) {
            super(message);
        }
    }

    private final String host;
    private final String token;

    public ApifoxMetadataClient(String host, String token) {
        this.host = host == null || host.isBlank() ? DEFAULT_HOST : host.replaceAll("/+$", "");
        this.token = token == null ? "" : token.trim();
    }

    public List<Option> teams() throws ApiException {
        return readOptions(TEAMS_PATH, "团队");
    }

    public List<Option> projects(long teamId) throws ApiException {
        return readOptions(String.format(PROJECTS_PATH, teamId), "项目");
    }

    public List<Option> modules(long projectId) throws ApiException {
        return readOptions(String.format(MODULES_PATH, projectId), "模块");
    }

    private List<Option> readOptions(String path, String label) throws ApiException {
        if (token.isBlank()) {
            throw new ApiException("请先填写 Apifox 访问令牌");
        }
        return parseOptions(get(path, label), label);
    }

    /**
     * Turns an Apifox list response ({@code {"success":true,"data":[{id,name}]}})
     * into selectable options. Package visible so it can be tested without a
     * network round trip.
     */
    static List<Option> parseOptions(String body, String label) throws ApiException {
        Object root = parse(body, label);
        List<Object> items = dataList(root, label);
        List<Option> result = new ArrayList<>(items.size());
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            long id = asLong(map.get("id"));
            if (id <= 0) {
                continue;
            }
            String name = asString(map.get("name"));
            if (name.isBlank()) {
                name = "ID " + id;
            }
            result.add(new Option(id, name));
        }
        if (result.isEmpty()) {
            throw new ApiException("没有读到任何" + label + "，请检查访问令牌的权限");
        }
        return result;
    }

    private String get(String path, String label) throws ApiException {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(URI.create(host + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + token)
                    .header("X-Apifox-Api-Version", API_VERSION)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
        } catch (IllegalArgumentException e) {
            throw new ApiException("Apifox 地址无效: " + host);
        }
        try {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            String body = response.body();
            if (status == 401 || status == 403) {
                throw new ApiException("访问令牌无效或没有权限读取" + label + " (" + status + ")");
            }
            if (status < 200 || status >= 300) {
                throw new ApiException("读取" + label + "失败，HTTP " + status);
            }
            if (body == null || body.isBlank()) {
                throw new ApiException("读取" + label + "失败，Apifox 返回了空内容");
            }
            return body;
        } catch (IOException e) {
            throw new ApiException("网络请求失败: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException("请求被中断");
        }
    }

    private static Object parse(String body, String label) throws ApiException {
        try {
            return Json.parse(body);
        } catch (IllegalArgumentException e) {
            throw new ApiException("解析" + label + "响应失败: " + e.getMessage());
        }
    }

    private static List<Object> dataList(Object root, String label) throws ApiException {
        if (!(root instanceof Map<?, ?> map)) {
            throw new ApiException("读取" + label + "失败，响应格式不符");
        }
        Object data = map.get("data");
        if (data instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        throw new ApiException("读取" + label + "失败: " + asString(map.get("errorMessage")));
    }

    private static long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static String asString(Object value) {
        return value == null ? "" : value.toString();
    }
}
