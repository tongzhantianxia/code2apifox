package com.jerry.code2apifox.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Credentials shared by every project: the Apifox account token and the API host.
 *
 * <p>Keeping these application wide means the token is typed once, while the
 * project specific bits (project id, folders, annotation rules) live in
 * {@link ApifoxSettings}.</p>
 */
@State(
        name = "Code2ApifoxCredentials",
        storages = @Storage("code2apifox-credentials.xml")
)
public class ApifoxCredentials implements PersistentStateComponent<ApifoxCredentials.State> {

    public static class State {
        public String apifoxHost = "https://api.apifox.com";
        public String accessToken = "";
    }

    private State myState = new State();

    public static ApifoxCredentials getInstance() {
        return ApplicationManager.getApplication().getService(ApifoxCredentials.class);
    }

    @Override
    public @Nullable State getState() {
        return myState;
    }

    @Override
    public void loadState(@NotNull State state) {
        XmlSerializerUtil.copyBean(state, myState);
        if (myState.apifoxHost == null || myState.apifoxHost.isBlank()) {
            myState.apifoxHost = "https://api.apifox.com";
        }
    }

    public String host() {
        return myState.apifoxHost == null || myState.apifoxHost.isBlank()
                ? "https://api.apifox.com" : myState.apifoxHost.trim();
    }

    public String token() {
        return myState.accessToken == null ? "" : myState.accessToken.trim();
    }

    public void setHost(String host) {
        myState.apifoxHost = host == null || host.isBlank() ? "https://api.apifox.com" : host.trim();
    }

    public void setToken(String token) {
        myState.accessToken = token == null ? "" : token.trim();
    }

    public boolean hasToken() {
        return !token().isBlank();
    }
}
