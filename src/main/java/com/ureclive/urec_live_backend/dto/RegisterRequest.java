package com.ureclive.urec_live_backend.dto;

public class RegisterRequest {
    private String username;
    private String email;
    private String password;

    public RegisterRequest() {}

    public RegisterRequest(String username, String email, String password) {
        this.username = username;
        this.email = email;
        this.password = password;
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

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    /** The community rules version ticked on the sign-up form; must be the current one. */
    private Integer acceptedCommunityRulesVersion;

    public Integer getAcceptedCommunityRulesVersion() {
        return acceptedCommunityRulesVersion;
    }

    public void setAcceptedCommunityRulesVersion(Integer acceptedCommunityRulesVersion) {
        this.acceptedCommunityRulesVersion = acceptedCommunityRulesVersion;
    }
}
