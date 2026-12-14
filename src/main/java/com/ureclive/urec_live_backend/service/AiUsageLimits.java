package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.entity.AiUsageWindow;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AiUsageLimits {
    private final EntityManager entities;
    private final TransactionTemplate tx;

    @Value("${app.ai.daily-chat:20000}")
    private int dailyChat;

    @Value("${app.ai.daily-voice-starts:1000}")
    private int dailyVoice;

    @Value("${app.ai.guest.daily-chat:1000}")
    private int dailyGuestChat;

    @Value("${app.ai.guest.daily-voice-starts:50}")
    private int dailyGuestVoice;

    public AiUsageLimits(EntityManager entities, PlatformTransactionManager transactions) {
        this.entities = entities;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void newGuest(String sourceHash) {
        charge("guest-create:" + sourceHash, ChronoUnit.MINUTES, 12);
    }

    public void chat(String account) {
        if (account == null) charge("guest-chat", ChronoUnit.DAYS, dailyGuestChat);
        else charge("member-chat:" + account, ChronoUnit.MINUTES, 10);
        charge("all-chat", ChronoUnit.DAYS, dailyChat);
    }

    public void voice(String account) {
        if (account == null) charge("guest-voice", ChronoUnit.DAYS, dailyGuestVoice);
        else charge("member-voice:" + account, ChronoUnit.MINUTES, 3);
        charge("all-voice", ChronoUnit.DAYS, dailyVoice);
    }

    private void charge(String key, ChronoUnit unit, int limit) {
        Instant window = Instant.now().truncatedTo(unit);
        String id = key + ":" + window.getEpochSecond();
        try {
            chargeWindow(id, window.plus(1, unit), limit);
        } catch (DataIntegrityViolationException | org.hibernate.exception.ConstraintViolationException concurrentInsert) {
            chargeWindow(id, window.plus(1, unit), limit);
        }
    }

    private void chargeWindow(String id, Instant expiresAt, int limit) {
        tx.executeWithoutResult(ignored -> {
            var usage = entities.find(AiUsageWindow.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (usage == null) {
                usage = new AiUsageWindow(id, expiresAt);
                entities.persist(usage);
            }
            if (!usage.charge(limit))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI_RATE_LIMIT");
            entities.flush();
        });
    }

    @Scheduled(fixedDelay = 3_600_000)
    void deleteExpiredWindows() {
        tx.executeWithoutResult(ignored -> entities.createQuery(
                        "DELETE FROM AiUsageWindow w WHERE w.expiresAt <= :now")
                .setParameter("now", Instant.now()).executeUpdate());
    }
}
