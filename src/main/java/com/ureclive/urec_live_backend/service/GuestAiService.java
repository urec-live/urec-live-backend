package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.entity.GuestAiPreview;
import com.ureclive.urec_live_backend.entity.GuestAiReply;
import com.ureclive.urec_live_backend.rag.UrecChatService.Answer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GuestAiService {
    private static final int CHAT_LIMIT = 10;
    public static final int MATT_SECONDS = 600;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final EntityManager entities;
    private final TransactionTemplate tx;
    private final AiUsageLimits limits;
    private final ObjectMapper json;
    private final boolean enabled;

    public record Usage(int chatRemaining, int mattSecondsRemaining) {}
    public record Credential(String token, Usage usage) {}
    public record Chat(Answer answer, Usage usage) {}
    public record Voice(String token, int durationSeconds, Usage usage) {}
    private record Reservation(UUID id, Chat replay) {}

    public GuestAiService(EntityManager entities, PlatformTransactionManager manager, AiUsageLimits limits,
                          ObjectMapper json, @Value("${app.guest-ai.enabled:false}") boolean enabled) {
        this.entities = entities;
        this.tx = new TransactionTemplate(manager);
        this.limits = limits;
        this.json = json;
        this.enabled = enabled;
    }

    public Credential create(String source) {
        checkEnabled();
        limits.newGuest(hash(source));
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tx.executeWithoutResult(ignored -> entities.persist(new GuestAiPreview(hash(token))));
        return new Credential(token, new Usage(CHAT_LIMIT, MATT_SECONDS));
    }

    /**
     * The stored hash of a valid guest credential, for a guest's report of an AI answer
     * (AiContentReportService). 401 if the token is malformed or unknown; 503 while previews are off.
     */
    public String requireGuest(String token) {
        String credential = requireCredential(token);
        Boolean known = tx.execute(ignored -> entities.find(GuestAiPreview.class, credential) != null);
        if (!Boolean.TRUE.equals(known)) throw invalidToken();
        return credential;
    }

    public Usage usage(String token) {
        String credential = requireCredential(token);
        return tx.execute(ignored -> usage(get(credential)));
    }

    public Chat chat(String token, UUID requestId, Supplier<Answer> reply) {
        String credential = requireCredential(token);
        String replyId = credential + ":" + requestId;
        Reservation reservation = tx.execute(ignored -> {
            var guest = get(credential);
            var previous = entities.find(GuestAiReply.class, replyId);
            if (previous != null) {
                String saved = previous.availableReply(Instant.now());
                if (saved == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "AI_REPLY_EXPIRED");
                return new Reservation(null, new Chat(read(saved), usage(guest)));
            }
            if (guest.chatUsed() >= CHAT_LIMIT) throw exhausted();
            return new Reservation(reserve(guest), null);
        });
        if (reservation.replay() != null) return reservation.replay();
        try {
            limits.chat(null);
            Answer answer = reply.get();
            if ("unavailable".equals(answer.mode()))
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE");
            return tx.execute(ignored -> {
                var guest = reservedGuest(credential, reservation.id());
                entities.persist(new GuestAiReply(replyId, serialize(answer), Instant.now().plusSeconds(3600)));
                guest.countChat();
                guest.release();
                return new Chat(answer, usage(guest));
            });
        } catch (RuntimeException error) {
            release(credential, reservation.id());
            throw error;
        }
    }

    public Voice voice(String token, Supplier<String> issueToken) {
        String credential = requireCredential(token);
        UUID reservation = tx.execute(ignored -> {
            var guest = get(credential);
            if (guest.mattUsed()) throw exhausted();
            return reserve(guest);
        });
        try {
            limits.voice(null);
            String voiceToken = issueToken.get();
            return tx.execute(ignored -> {
                var guest = reservedGuest(credential, reservation);
                guest.countMatt();
                guest.release();
                return new Voice(voiceToken, MATT_SECONDS, usage(guest));
            });
        } catch (RuntimeException error) {
            release(credential, reservation);
            throw error;
        }
    }

    private UUID reserve(GuestAiPreview guest) {
        Instant now = Instant.now();
        if (guest.busy(now))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI_REQUEST_IN_PROGRESS");
        return guest.reserve(now);
    }

    private GuestAiPreview reservedGuest(String credential, UUID reservation) {
        var guest = get(credential);
        if (!reservation.equals(guest.reservation()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "AI_REQUEST_EXPIRED");
        return guest;
    }

    private void release(String credential, UUID reservation) {
        tx.executeWithoutResult(ignored -> {
            var guest = get(credential);
            if (reservation.equals(guest.reservation())) guest.release();
        });
    }

    private GuestAiPreview get(String hash) {
        var guest = entities.find(GuestAiPreview.class, hash, LockModeType.PESSIMISTIC_WRITE);
        if (guest == null) throw invalidToken();
        return guest;
    }

    private String requireCredential(String token) {
        checkEnabled();
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw invalidToken();
        return hash(token);
    }

    private void checkEnabled() {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI_PREVIEW_UNAVAILABLE");
    }

    private static ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_GUEST_TOKEN");
    }

    private static ResponseStatusException exhausted() {
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI_PREVIEW_EXHAUSTED");
    }

    private static Usage usage(GuestAiPreview guest) {
        return new Usage(CHAT_LIMIT - guest.chatUsed(), guest.mattUsed() ? 0 : MATT_SECONDS);
    }

    private String serialize(Answer answer) {
        try { return json.writeValueAsString(answer); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Could not store guest AI reply", error); }
    }

    private Answer read(String reply) {
        try { return json.readValue(reply, Answer.class); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Could not read guest AI reply", error); }
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    @Scheduled(fixedDelay = 900_000)
    void expireReplyContent() {
        tx.executeWithoutResult(ignored -> entities.createQuery(
                        "UPDATE GuestAiReply r SET r.reply = null WHERE r.reply IS NOT NULL AND r.expiresAt <= :now")
                .setParameter("now", Instant.now()).executeUpdate());
    }
}
