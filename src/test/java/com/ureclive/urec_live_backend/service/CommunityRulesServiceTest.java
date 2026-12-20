package com.ureclive.urec_live_backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ureclive.urec_live_backend.dto.AuthResponse;
import com.ureclive.urec_live_backend.dto.SendChatMessageRequest;
import com.ureclive.urec_live_backend.entity.Role;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.repository.RoleRepository;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.security.GoogleIdTokenVerifier;
import com.ureclive.urec_live_backend.security.GoogleIdTokenVerifier.GoogleProfile;
import com.ureclive.urec_live_backend.security.JwtUtil;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CommunityRulesServiceTest {

    @Mock private UserRepository users;

    private User member(Integer version) {
        User user = new User("rules-unit", "rules-unit@example.com", "hash");
        user.setId(7L);
        user.setCommunityRulesVersion(version);
        return user;
    }

    @Test
    void onlyTheCurrentVersionCounts() {
        assertTrue(CommunityRulesService.isCurrent(CommunityRulesService.CURRENT_VERSION));
        assertFalse(CommunityRulesService.isCurrent(null));
        assertFalse(CommunityRulesService.isCurrent(CommunityRulesService.CURRENT_VERSION - 1));
        assertFalse(CommunityRulesService.isCurrent(CommunityRulesService.CURRENT_VERSION + 1));
    }

    @Test
    void aMemberWithoutTheCurrentVersionIsRefusedWithTheRulesCode() {
        CommunityRulesService rules = new CommunityRulesService(users);
        for (Integer version : new Integer[] {null, 0}) {
            when(users.findByUsername("rules-unit")).thenReturn(Optional.of(member(version)));
            ChatSendException refused = assertThrows(ChatSendException.class, () -> rules.requireAccepted("rules-unit"));
            assertEquals("COMMUNITY_RULES_REQUIRED", refused.getCode());
            assertEquals(HttpStatus.FORBIDDEN, refused.getStatusCode());
        }
        when(users.findByUsername("nobody")).thenReturn(Optional.empty());
        assertThrows(ChatSendException.class, () -> rules.requireAccepted("nobody"));

        when(users.findByUsername("rules-unit")).thenReturn(Optional.of(member(1)));
        rules.requireAccepted("rules-unit");
    }

    @Test
    void acceptingSavesOnlyTheCurrentVersion() {
        CommunityRulesService rules = new CommunityRulesService(users);
        User user = member(null);
        when(users.findByUsername("rules-unit")).thenReturn(Optional.of(user));

        ResponseStatusException wrong = assertThrows(ResponseStatusException.class, () -> rules.accept("rules-unit", 2));
        assertEquals(HttpStatus.BAD_REQUEST, wrong.getStatusCode());
        assertThrows(ResponseStatusException.class, () -> rules.accept("rules-unit", null));
        assertNull(user.getCommunityRulesVersion());
        verify(users, never()).save(any());

        var status = rules.accept("rules-unit", 1);
        assertEquals(1, user.getCommunityRulesVersion());
        assertTrue(status.accepted());
        verify(users).save(user);
    }

    @Test
    void aGoogleCreatedAccountStartsWithoutTheRulesAndALinkedOneKeepsItsVersion() {
        RoleRepository roles = org.mockito.Mockito.mock(RoleRepository.class);
        PasswordEncoder encoder = org.mockito.Mockito.mock(PasswordEncoder.class);
        JwtUtil jwt = org.mockito.Mockito.mock(JwtUtil.class);
        ActivityLogService log = org.mockito.Mockito.mock(ActivityLogService.class);
        GoogleIdTokenVerifier verifier = org.mockito.Mockito.mock(GoogleIdTokenVerifier.class);
        GoogleAuthService google = new GoogleAuthService(users, roles, encoder, jwt, log, verifier);
        when(encoder.encode(anyString())).thenReturn("hash");
        when(jwt.generateToken(any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn("access");
        when(jwt.generateRefreshToken(any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn("refresh");
        when(roles.findByName("USER")).thenReturn(Optional.of(new Role("USER")));

        // A new Google account: no sign-up form, so no rules yet; chat shows the rules sheet
        when(verifier.verify("new-token")).thenReturn(new GoogleProfile("google-new", "new.google@example.com"));
        when(users.findByGoogleSubject("google-new")).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase("new.google@example.com")).thenReturn(Optional.empty());
        when(users.save(any(User.class))).thenAnswer(call -> {
            User saved = call.getArgument(0);
            saved.setId(11L);
            return saved;
        });
        AuthResponse created = google.login("new-token");
        assertTrue(created.isAccountCreated());
        assertNull(created.getCommunityRulesVersion());

        // An existing account that already agreed keeps its version
        User agreed = member(1);
        agreed.setEmail("agreed@example.com");
        agreed.setGoogleSubject("google-agreed");
        when(verifier.verify("agreed-token")).thenReturn(new GoogleProfile("google-agreed", "agreed@example.com"));
        when(users.findByGoogleSubject("google-agreed")).thenReturn(Optional.of(agreed));
        AuthResponse existing = google.login("agreed-token");
        assertFalse(existing.isAccountCreated());
        assertEquals(1, existing.getCommunityRulesVersion());
    }

    @Test
    void chatServiceChecksTheRulesBeforeAnythingElse() {
        // Every other collaborator is null: the refusal must come before any of them is used
        CommunityRulesService rules = new CommunityRulesService(users);
        when(users.findByUsername("rules-unit")).thenReturn(Optional.of(member(null)));
        ChatMessageService chat = new ChatMessageService(null, null, null, null, null, null, null, null, null, null, null, rules);
        SendChatMessageRequest request = new SendChatMessageRequest();
        request.setContent("hi");
        request.setRecipient("someone");
        assertEquals("COMMUNITY_RULES_REQUIRED",
                assertThrows(ChatSendException.class, () -> chat.sendCommunity("rules-unit", request)).getCode());
        assertEquals("COMMUNITY_RULES_REQUIRED",
                assertThrows(ChatSendException.class, () -> chat.sendDirect("rules-unit", request)).getCode());
    }
}
