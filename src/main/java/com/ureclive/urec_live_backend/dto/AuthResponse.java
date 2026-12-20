package com.ureclive.urec_live_backend.dto;

import java.util.List;

public class AuthResponse {
    private String accessToken;
    private String refreshToken;
    private String username;
    private String email;
    private List<String> roles;
    private boolean accountCreated;
    /** The community rules version the member agreed to, or null: the app shows the rules sheet in chat until it's current. */
    private Integer communityRulesVersion;

    public Integer getCommunityRulesVersion() {
        return communityRulesVersion;
    }

    public AuthResponse withCommunityRulesVersion(Integer version) {
        communityRulesVersion = version;
        return this;
    }

    public boolean isAccountCreated() {
        return accountCreated;
    }

    public AuthResponse markAccountCreated() {
        accountCreated = true;
        return this;
    }

    public AuthResponse(String accessToken, String refreshToken, String username, String email, List<String> roles) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.username = username;
        this.email = email;
        this.roles = roles;
    }

    public String getAccessToken() {
        return accessToken;
    }

    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public List<String> getRoles() {
        return roles;
    }

    public void setRoles(List<String> roles) {
        this.roles = roles;
    }
}
