package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.AcceptCommunityRulesRequest;
import com.ureclive.urec_live_backend.dto.CommunityRulesStatus;
import com.ureclive.urec_live_backend.service.CommunityRulesService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in member's agreement to the community rules, which chat requires. */
@RestController
@RequestMapping("/api/users/me/community-rules")
public class CommunityRulesController {

    private final CommunityRulesService rules;

    public CommunityRulesController(CommunityRulesService rules) {
        this.rules = rules;
    }

    /** GET: {acceptedVersion, currentVersion, accepted}. */
    @GetMapping
    public CommunityRulesStatus status(Authentication auth) {
        return rules.status(auth.getName());
    }

    /** POST {version}: agree to the rules. 400 unless version is the current one. */
    @PostMapping
    public CommunityRulesStatus accept(Authentication auth, @RequestBody AcceptCommunityRulesRequest request) {
        return rules.accept(auth.getName(), request == null ? null : request.version());
    }
}
