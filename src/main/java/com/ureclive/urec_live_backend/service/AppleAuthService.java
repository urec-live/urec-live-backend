package com.ureclive.urec_live_backend.service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ureclive.urec_live_backend.dto.AuthResponse;
import com.ureclive.urec_live_backend.entity.Role;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.repository.RoleRepository;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.security.AppleIdTokenVerifier;
import com.ureclive.urec_live_backend.security.AppleIdTokenVerifier.AppleProfile;
import com.ureclive.urec_live_backend.security.AppleSignInException;
import com.ureclive.urec_live_backend.security.JwtUtil;
import com.ureclive.urec_live_backend.security.AppleSignInChallenges;
import com.ureclive.urec_live_backend.dto.AppleAuthRequest;
import org.springframework.http.HttpStatus;

@Service
public class AppleAuthService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final ActivityLogService activityLogService;
    private final AppleIdTokenVerifier tokenVerifier;
    private final AppleSignInChallenges challenges;
    private final AppleTokenService appleTokens;

    public AppleAuthService(UserRepository userRepository,
                             RoleRepository roleRepository,
                             PasswordEncoder passwordEncoder,
                             JwtUtil jwtUtil,
                             ActivityLogService activityLogService,
                             AppleIdTokenVerifier tokenVerifier, AppleSignInChallenges challenges, AppleTokenService appleTokens) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.activityLogService = activityLogService;
        this.tokenVerifier = tokenVerifier;
        this.challenges = challenges;
        this.appleTokens = appleTokens;
    }

    @Transactional
    public AuthResponse login(AppleAuthRequest request) {
        appleTokens.requireConfigured();
        challenges.consume(request.nonce());
        AppleProfile profile = tokenVerifier.verify(request.idToken(), request.nonce());
        var existing = userRepository.findByAppleSubject(profile.subject());
        if (existing.isPresent() && !Boolean.TRUE.equals(existing.get().getEnabled())) {
            throw new AppleSignInException(HttpStatus.UNAUTHORIZED, "This account is disabled.");
        }
        if (existing.isEmpty() && (profile.email() == null || profile.email().indexOf('@') < 1)) {
            throw new AppleSignInException(HttpStatus.UNAUTHORIZED, "Apple did not provide a verified email address.");
        }
        if (existing.isEmpty() && userRepository.findByEmailIgnoreCase(profile.email()).isPresent()) {
            throw new AppleSignInException(HttpStatus.CONFLICT,
                    "An account with this email already exists. Sign in with your username and password instead.");
        }
        var tokens = appleTokens.exchange(request.authorizationCode());
        AppleProfile exchanged = tokenVerifier.verify(tokens.id_token(), request.nonce());
        if (!profile.subject().equals(exchanged.subject())) {
            throw new AppleSignInException(HttpStatus.UNAUTHORIZED, "Apple sign-in was rejected.");
        }
        String protectedToken = appleTokens.protect(tokens.refresh_token());
        boolean created = existing.isEmpty();
        User user = existing.orElseGet(() -> createUser(profile));
        user.setAppleRefreshToken(protectedToken);
        userRepository.save(user);

        List<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toList());
        UserDetails userDetails = org.springframework.security.core.userdetails.User.builder()
                .username(user.getUsername())
                .password(user.getPassword())
                .authorities(roles.toArray(String[]::new))
                .build();

        AuthResponse response = new AuthResponse(
                jwtUtil.generateToken(userDetails, user.getId()),
                jwtUtil.generateRefreshToken(userDetails, user.getId()),
                user.getUsername(),
                user.getEmail(),
                roles);
        return created ? response.markAccountCreated() : response;
    }

    private User createUser(AppleProfile profile) {
        Role userRole = roleRepository.findByName("USER")
                .orElseGet(() -> roleRepository.save(new Role("USER")));
        User user = new User(
                uniqueUsername(profile.email()),
                profile.email(),
                passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setAppleSubject(profile.subject());
        user.addRole(userRole);
        User saved = userRepository.save(user);
        activityLogService.log("APPLE_REGISTRATION", saved.getUsername(), "New user registered with Apple", null);
        return saved;
    }

    private String uniqueUsername(String email) {
        String localPart = email.substring(0, email.indexOf('@'));
        String base = localPart.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "");
        if (base.isBlank()) base = "member";
        String candidate = base;
        int suffix = 2;
        while (userRepository.existsByUsername(candidate)) {
            candidate = base + suffix++;
        }
        return candidate;
    }
}
