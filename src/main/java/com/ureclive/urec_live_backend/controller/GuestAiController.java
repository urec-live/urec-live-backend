package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.rag.UrecChatService;
import com.ureclive.urec_live_backend.service.GuestAiService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/api/guest/ai")
public class GuestAiController {
    private final GuestAiService guests;
    private final UrecChatService chat;
    private final MattVoiceController matt;

    public GuestAiController(GuestAiService guests, UrecChatService chat, MattVoiceController matt) {
        this.guests = guests;
        this.chat = chat;
        this.matt = matt;
    }

    @PostMapping("/session")
    public ResponseEntity<GuestAiService.Credential> create(HttpServletRequest request) {
        return privateResponse(guests.create(request.getRemoteAddr()));
    }

    @GetMapping("/usage")
    public ResponseEntity<GuestAiService.Usage> usage(@RequestHeader("X-Guest-Token") String token) {
        return privateResponse(guests.usage(token));
    }

    @PostMapping("/chat")
    public ResponseEntity<GuestAiService.Chat> chat(
            @RequestHeader("X-Guest-Token") String token, @RequestHeader("Idempotency-Key") UUID requestId,
            @Valid @RequestBody UrecChatController.Request request) {
        return privateResponse(guests.chat(token, requestId, () -> UrecChatController.answer(chat, request, true)));
    }

    @PostMapping("/matt")
    public ResponseEntity<GuestAiService.Voice> voice(@RequestHeader("X-Guest-Token") String token) {
        return privateResponse(guests.voice(token, matt::guestToken));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> error(ResponseStatusException error) {
        String reason = error.getReason();
        String code = reason != null && reason.matches("[A-Z_]+") ? reason : "AI_UNAVAILABLE";
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", code));
    }

    private static <T> ResponseEntity<T> privateResponse(T response) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
