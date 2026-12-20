package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.CommunityRulesStatus;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The community rules members accept before they can post in chat (Google Play's user-generated
 * content policy). Registration records the version the member agreed to; accounts made before the
 * rules, or by Google sign-in, accept it from the rules sheet in the app.
 */
@Service
public class CommunityRulesService {

    /**
     * The current rules. It must match RULES_VERSION in the app's privacy-site/build.py. Bumping it
     * makes every member agree again before their next post.
     */
    public static final int CURRENT_VERSION = 1;

    /** The chat error code (STOMP error queue and upload refusals) that brings back the rules sheet. */
    public static final String REQUIRED_CODE = "COMMUNITY_RULES_REQUIRED";

    private final UserRepository users;

    public CommunityRulesService(UserRepository users) {
        this.users = users;
    }

    public static boolean isCurrent(Integer version) {
        return version != null && version == CURRENT_VERSION;
    }

    public boolean hasAccepted(String username) {
        return users.findByUsername(username)
                .map(User::getCommunityRulesVersion)
                .map(version -> version >= CURRENT_VERSION)
                .orElse(false);
    }

    /** Refuses a chat post or photo upload from a member who hasn't agreed to the current rules. */
    public void requireAccepted(String username) {
        if (!hasAccepted(username)) {
            throw new ChatSendException(REQUIRED_CODE, HttpStatus.FORBIDDEN,
                    "Agree to the community rules before you post in chat.");
        }
    }

    public CommunityRulesStatus status(String username) {
        return CommunityRulesStatus.of(account(username).getCommunityRulesVersion());
    }

    /** Records that the member agreed to {@code version}, which must be the current one. */
    @Transactional
    public CommunityRulesStatus accept(String username, Integer version) {
        if (!isCurrent(version)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Those aren't the current community rules. Update the app and try again.");
        }
        User user = account(username);
        user.setCommunityRulesVersion(version);
        users.save(user);
        return CommunityRulesStatus.of(version);
    }

    private User account(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
