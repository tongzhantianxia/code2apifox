package com.jerry.code2apifox.apifox;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the mapping from Apifox list responses to combo box options.
 * The payloads below are trimmed copies of real responses.
 */
class ApifoxMetadataClientTest {

    private static final String TEAMS = """
            {"success":true,"data":[{"id":100001,"name":"个人团队"}]}
            """;

    private static final String PROJECTS = """
            {"success":true,"data":[
              {"id":200002,"teamId":100001,"name":"示例项目"},
              {"id":200001,"teamId":100001,"name":"test"}]}
            """;

    private static final String MODULES = """
            {"success":true,"data":[
              {"id":9002252,"key":"module.9002252","name":"默认模块","type":"DEFAULT",
               "httpResponseTemplate":{"name":"成功","code":200}}]}
            """;

    @Test
    void readsTeamsProjectsAndModules() throws Exception {
        List<ApifoxMetadataClient.Option> teams = ApifoxMetadataClient.parseOptions(TEAMS, "团队");
        assertEquals(1, teams.size());
        assertEquals(100001L, teams.get(0).id);
        assertEquals("个人团队", teams.get(0).name);
        assertEquals("个人团队", teams.get(0).toString());

        List<ApifoxMetadataClient.Option> projects = ApifoxMetadataClient.parseOptions(PROJECTS, "项目");
        assertEquals(2, projects.size());
        assertEquals("示例项目", projects.get(0).toString());
        assertEquals(200001L, projects.get(1).id);

        List<ApifoxMetadataClient.Option> modules = ApifoxMetadataClient.parseOptions(MODULES, "模块");
        assertEquals(1, modules.size());
        assertEquals(9002252L, modules.get(0).id);
        assertEquals("默认模块", modules.get(0).name);
    }

    @Test
    void keepsOrderAndSkipsEntriesWithoutId() throws Exception {
        String body = "{\"success\":true,\"data\":["
                + "{\"name\":\"no id\"},{\"id\":5,\"name\":\"second\"},{\"id\":6}]}";

        List<ApifoxMetadataClient.Option> options = ApifoxMetadataClient.parseOptions(body, "项目");

        assertEquals(2, options.size());
        assertEquals(5L, options.get(0).id);
        // A missing name still renders something selectable.
        assertEquals("ID 6", options.get(1).toString());
    }

    @Test
    void reportsApiErrorFromEnvelope() {
        ApifoxMetadataClient.ApiException error = assertThrows(
                ApifoxMetadataClient.ApiException.class,
                () -> ApifoxMetadataClient.parseOptions(
                        "{\"success\":false,\"errorCode\":\"422003\",\"errorMessage\":\"Parameter is missing\"}",
                        "团队"));
        assertTrue(error.getMessage().contains("Parameter is missing"), error.getMessage());
    }

    @Test
    void reportsEmptyListAsActionableError() {
        ApifoxMetadataClient.ApiException error = assertThrows(
                ApifoxMetadataClient.ApiException.class,
                () -> ApifoxMetadataClient.parseOptions("{\"success\":true,\"data\":[]}", "模块"));
        assertTrue(error.getMessage().contains("模块"), error.getMessage());
    }

    @Test
    void optionsCompareById() {
        assertEquals(new ApifoxMetadataClient.Option(7, "a"), new ApifoxMetadataClient.Option(7, "b"));
        assertEquals(new ApifoxMetadataClient.Option(7, "a").hashCode(),
                new ApifoxMetadataClient.Option(7, "b").hashCode());
    }
}
