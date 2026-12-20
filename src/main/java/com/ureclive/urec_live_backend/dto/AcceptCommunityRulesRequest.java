package com.ureclive.urec_live_backend.dto;

/** POST /api/users/me/community-rules body: the rules version the member just agreed to. */
public record AcceptCommunityRulesRequest(Integer version) {}
