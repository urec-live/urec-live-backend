package com.ureclive.urec_live_backend.config;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

@Component
public class AccountWebSocketSessions {
    private static final Logger log = LoggerFactory.getLogger(AccountWebSocketSessions.class);
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public record AccountDeleted(long accountId) {}

    void opened(WebSocketSession session) {
        sessions.put(session.getId(), session);
    }

    void closed(WebSocketSession session) {
        sessions.remove(session.getId());
    }

    String username(String sessionId) {
        var session = sessionId == null ? null : sessions.get(sessionId);
        return session == null ? null : (String) session.getAttributes().get(USERNAME);
    }

    static final String USERNAME = AccountWebSocketSessions.class.getName() + ".username";
    static final String ACCOUNT_ID = AccountWebSocketSessions.class.getName() + ".accountId";

    @TransactionalEventListener
    public void disconnect(AccountDeleted event) {
        for (WebSocketSession session : sessions.values()) {
            if (!Long.valueOf(event.accountId()).equals(session.getAttributes().get(ACCOUNT_ID))) continue;
            try {
                session.close(CloseStatus.POLICY_VIOLATION);
            } catch (IOException exception) {
                log.warn("Could not close a deleted account's WebSocket session", exception);
            }
        }
    }
}
