package com.ureclive.urec_live_backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ureclive.urec_live_backend.rag.UrecChatService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "app.guest-ai.enabled=true")
class GuestAiIntegrationTest extends ApiIntegrationTestSupport {
    @MockBean UrecChatService chat;
    @SpyBean MattVoiceController matt;

    private String guest() throws Exception {
        var result = mvc.perform(post("/api/guest/ai/session")).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test void countsTenRepliesAndReplaysRetriesWithoutChargingAgain() throws Exception {
        String token = guest();
        var body = fields("messages", List.of(fields("role", "user", "content", "How do I do a row?")));
        when(chat.answer(any(), eq(true))).thenReturn(
                new UrecChatService.Answer("Start with a light weight.", List.of(), "generated", "full"));
        UUID first = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            mvc.perform(json(post("/api/guest/ai/chat"), body)
                            .header("X-Guest-Token", token).header("Idempotency-Key", i == 0 ? first : UUID.randomUUID()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.usage.chatRemaining").value(9 - i));
        }
        mvc.perform(json(post("/api/guest/ai/chat"), body)
                        .header("X-Guest-Token", token).header("Idempotency-Key", first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.usage.chatRemaining").value(0))
                .andExpect(jsonPath("$.answer.reply").value("Start with a light weight."));
        mvc.perform(json(post("/api/guest/ai/chat"), body)
                        .header("X-Guest-Token", token).header("Idempotency-Key", UUID.randomUUID()))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_PREVIEW_EXHAUSTED"));
        verify(chat, times(10)).answer(any(), eq(true));
        mvc.perform(get("/api/guest/ai/usage").header("X-Guest-Token", token))
                .andExpect(jsonPath("$.mattSecondsRemaining").value(600));
        mvc.perform(get("/api/sessions/me").header("X-Guest-Token", token))
                .andExpect(status().isUnauthorized());
    }

    @Test void concurrentSubmissionsUseOneReservationAndFailedRepliesCanBeRetried() throws Exception {
        String token = guest();
        UUID requestId = UUID.randomUUID();
        var body = fields("messages", List.of(fields("role", "user", "content", "How do I do a row?")));
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(chat.answer(any(), eq(true))).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return new UrecChatService.Answer("Try again later.", List.of(), "unavailable", "unknown");
        }).thenReturn(new UrecChatService.Answer("Start with a light weight.", List.of(), "generated", "full"));
        var first = CompletableFuture.runAsync(() -> {
            try {
                mvc.perform(json(post("/api/guest/ai/chat"), body)
                                .header("X-Guest-Token", token).header("Idempotency-Key", requestId))
                        .andExpect(status().isServiceUnavailable());
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            mvc.perform(json(post("/api/guest/ai/chat"), body)
                            .header("X-Guest-Token", token).header("Idempotency-Key", UUID.randomUUID()))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("AI_REQUEST_IN_PROGRESS"));
        } finally {
            release.countDown();
        }
        first.get(5, TimeUnit.SECONDS);
        mvc.perform(json(post("/api/guest/ai/chat"), body)
                        .header("X-Guest-Token", token).header("Idempotency-Key", requestId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.usage.chatRemaining").value(9));
        verify(chat, times(2)).answer(any(), eq(true));
    }

    @Test void failedVoiceIssuanceKeepsTheAllowanceAndSuccessUsesItOnce() throws Exception {
        String token = guest();
        doThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY))
                .doReturn("synthetic-voice-token").when(matt).guestToken();
        mvc.perform(post("/api/guest/ai/matt").header("X-Guest-Token", token))
                .andExpect(status().isBadGateway());
        mvc.perform(get("/api/guest/ai/usage").header("X-Guest-Token", token))
                .andExpect(jsonPath("$.mattSecondsRemaining").value(600));
        mvc.perform(post("/api/guest/ai/matt").header("X-Guest-Token", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.durationSeconds").value(600));
        mvc.perform(post("/api/guest/ai/matt").header("X-Guest-Token", token))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_PREVIEW_EXHAUSTED"));
        verify(matt, times(2)).guestToken();
    }
}
