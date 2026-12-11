package com.ureclive.urec_live_backend.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.service.ChatMessageService;
import com.ureclive.urec_live_backend.service.ChatModeration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

/** Check visibility for the recipient of each broker delivery, including existing subscriptions. */
@Component
public class ChatDeliveryFilter implements ChannelInterceptor {
    private final AccountWebSocketSessions sessions;
    private final ChatModeration moderation;
    private final ObjectMapper json;

    public ChatDeliveryFilter(AccountWebSocketSessions sessions, ChatModeration moderation, ObjectMapper json) {
        this.sessions = sessions;
        this.moderation = moderation;
        this.json = json;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var headers = message.getHeaders();
        String destination = SimpMessageHeaderAccessor.getDestination(headers);
        if (destination == null || !(destination.equals(ChatMessageService.COMMUNITY_TOPIC)
                || destination.startsWith(ChatMessageService.USER_QUEUE + "-user"))) return message;
        String viewer = sessions.username(SimpMessageHeaderAccessor.getSessionId(headers));
        if (viewer == null || !(message.getPayload() instanceof byte[] payload)) return null;
        try {
            var body = json.readTree(payload);
            String sender = body.path("senderUsername").asText();
            String recipient = body.path("recipientUsername").asText();
            if (sender.isBlank() || moderation.separated(viewer, sender)
                    || (!recipient.isBlank() && moderation.separated(viewer, recipient))
                    || (!moderation.mediaEnabled() && !"TEXT".equals(body.path("kind").asText()))) return null;
            return message;
        } catch (java.io.IOException exception) {
            return null;
        }
    }
}
