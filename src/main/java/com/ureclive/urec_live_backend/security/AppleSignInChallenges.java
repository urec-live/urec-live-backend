package com.ureclive.urec_live_backend.security;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Short-lived, single-use nonces. A restart invalidates in-flight sign-ins safely. */
@Component
public class AppleSignInChallenges {
    private final Map<String, Instant> pending = new ConcurrentHashMap<>();

    public synchronized String issue() {
        Instant now = Instant.now();
        pending.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        if (pending.size() >= 5000) {
            throw new AppleSignInException(HttpStatus.TOO_MANY_REQUESTS, "Please try Apple sign-in again shortly.");
        }
        String nonce = UUID.randomUUID().toString();
        pending.put(nonce, now.plusSeconds(300));
        return nonce;
    }

    public void consume(String nonce) {
        Instant expires = pending.remove(nonce);
        if (expires == null || !expires.isAfter(Instant.now())) {
            throw new AppleSignInException(HttpStatus.UNAUTHORIZED, "Apple sign-in expired. Please try again.");
        }
    }
}
