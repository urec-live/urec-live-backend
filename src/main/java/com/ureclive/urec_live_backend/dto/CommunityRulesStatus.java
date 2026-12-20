package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.service.CommunityRulesService;

/** GET/POST /api/users/me/community-rules: which rules version the member agreed to, if any. */
public record CommunityRulesStatus(Integer acceptedVersion, int currentVersion, boolean accepted) {

    public static CommunityRulesStatus of(Integer acceptedVersion) {
        int current = CommunityRulesService.CURRENT_VERSION;
        return new CommunityRulesStatus(acceptedVersion, current, acceptedVersion != null && acceptedVersion >= current);
    }
}
