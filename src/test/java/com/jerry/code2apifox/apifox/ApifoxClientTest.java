package com.jerry.code2apifox.apifox;

import com.jerry.code2apifox.settings.ApifoxSettings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the request payload shape required by Apifox's import endpoint.
 */
class ApifoxClientTest {

    private static ApifoxSettings.State configuredState() {
        ApifoxSettings.State state = new ApifoxSettings.State();
        state.accessToken = "token-123";
        state.projectId = "42";
        state.moduleId = "9";
        state.endpointOverwriteBehavior = "AUTO_MERGE";
        state.schemaOverwriteBehavior = "KEEP_EXISTING";
        state.prependBasePath = false;
        state.updateFolderOfChangedEndpoint = true;
        return state;
    }

    @Test
    void buildsImportUrlWithProjectId() {
        ApifoxClient client = new ApifoxClient(configuredState());
        assertEquals("https://api.apifox.com/v1/projects/42/import-openapi?locale=zh-CN", client.endpointUrl());
    }

    @Test
    void trimsTrailingSlashFromHost() {
        ApifoxSettings.State state = configuredState();
        state.apifoxHost = "https://api.apifox.com/";
        ApifoxClient client = new ApifoxClient(state);
        assertEquals("https://api.apifox.com/v1/projects/42/import-openapi?locale=zh-CN", client.endpointUrl());
    }

    @Test
    void requestBodyWrapsDocumentAndOptions() {
        ApifoxClient client = new ApifoxClient(configuredState());
        String payload = client.buildRequestBody("{\"openapi\":\"3.0.1\"}");

        assertTrue(payload.contains("\"input\""), payload);
        // The document is embedded as a JSON string, so its quotes are escaped.
        assertTrue(payload.contains("\\\"openapi\\\":\\\"3.0.1\\\""), payload);
        assertTrue(payload.contains("\"moduleId\": 9"), payload);
        assertTrue(payload.contains("\"endpointOverwriteBehavior\": \"AUTO_MERGE\""), payload);
        assertTrue(payload.contains("\"schemaOverwriteBehavior\": \"KEEP_EXISTING\""), payload);
        assertTrue(payload.contains("\"prependBasePath\": false"), payload);
        assertTrue(payload.contains("\"updateFolderOfChangedEndpoint\": true"), payload);
    }

    @Test
    void blankModuleIsOmitted() {
        ApifoxSettings.State state = configuredState();
        state.moduleId = "";
        assertFalse(new ApifoxClient(state).buildRequestBody("{}").contains("moduleId"));
    }

    @Test
    void nonNumericModuleIsIgnored() {
        ApifoxSettings.State state = configuredState();
        state.moduleId = "not-a-number";
        ApifoxClient client = new ApifoxClient(state);
        assertFalse(client.buildRequestBody("{}").contains("moduleId"));
    }

    @Test
    void configurationRequiresTokenAndProject() {
        ApifoxSettings.State state = new ApifoxSettings.State();
        assertFalse(new ApifoxClient(state).isConfigured());

        state.accessToken = "t";
        assertFalse(new ApifoxClient(state).isConfigured());

        state.projectId = "1";
        assertTrue(new ApifoxClient(state).isConfigured());
    }
}
