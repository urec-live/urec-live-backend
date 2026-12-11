package com.ureclive.urec_live_backend.config;

import com.ureclive.urec_live_backend.security.JwtUtil;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    @Autowired private JwtUtil jwtUtil;

    @Autowired private com.ureclive.urec_live_backend.repository.UserRepository users;

    @org.springframework.beans.factory.annotation.Value("${app.gym-scope.enabled:true}")
    private boolean gymScopeEnabled;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        // Must use getAccessor() — wrap() creates a read-only copy and setUser() is silently lost
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
            String authHeader = accessor.getFirstNativeHeader("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7);
                try {
                    var account = jwtUtil.authenticatedAccount(token);
                    if (accessor.getSessionAttributes() != null) {
                        accessor.getSessionAttributes().put(AccountWebSocketSessions.ACCOUNT_ID, account.getId());
                    }
                    if (accessor.getSessionAttributes() != null) {
                        accessor.getSessionAttributes().put(AccountWebSocketSessions.USERNAME, account.getUsername());
                    }
                    accessor.setUser(account::getUsername);
                } catch (Exception ignored) {
                    // invalid token — connection continues without a Principal
                }
            }
        }
        if (accessor != null && (StompCommand.SEND.equals(accessor.getCommand())
                || StompCommand.SUBSCRIBE.equals(accessor.getCommand())) && accessor.getUser() != null) {
            var attributes = accessor.getSessionAttributes();
            var account = users.findByUsername(accessor.getUser().getName());
            if (attributes == null || account.isEmpty()
                    || !account.get().getId().equals(attributes.get(AccountWebSocketSessions.ACCOUNT_ID))) {
                throw new org.springframework.security.access.AccessDeniedException("Sign in again");
            }
        }
        if (accessor != null && accessor.getDestination() != null) {
            String destination = accessor.getDestination();
            boolean chatTopic = destination.equals("/topic/chat.community");
            boolean rawQueue = destination.startsWith("/queue/");
            boolean userDestination = destination.startsWith("/user/");
            if ((StompCommand.SEND.equals(accessor.getCommand()) && (chatTopic || rawQueue || userDestination))
                    || (StompCommand.SUBSCRIBE.equals(accessor.getCommand()) && (rawQueue
                        || ((chatTopic || userDestination) && accessor.getUser() == null)
                        || (userDestination && !destination.startsWith("/user/queue/"))))) {
                throw new org.springframework.security.access.AccessDeniedException("Chat destination unavailable");
            }
        }
        if (accessor != null && StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            String destination = accessor.getDestination();
            if (gymScopeEnabled
                    && destination != null
                    && (destination.equals("/topic/machines")
                            || destination.startsWith("/topic/gyms/"))) {
                var principal = accessor.getUser();
                if (principal == null)
                    throw new org.springframework.security.access.AccessDeniedException(
                            "Sign in first");
                var user =
                        users.findByUsername(principal.getName())
                                .orElseThrow(
                                        () ->
                                                new org.springframework.security.access
                                                        .AccessDeniedException("Unknown user"));
                boolean admin =
                        user.getRoles().stream()
                                .anyMatch(
                                        role ->
                                                (role.getName().equals("ROLE_ADMIN")
                                                        || role.getName().equals("ADMIN")));
                if (!admin
                        && (user.getConnectedGymId() == null
                                || !destination.equals(
                                        "/topic/gyms/" + user.getConnectedGymId() + "/machines")))
                    throw new org.springframework.security.access.AccessDeniedException(
                            "Gym connection required");
            }
        }
        return message;
    }
}
