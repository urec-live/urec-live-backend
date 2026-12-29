package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.rag.UrecChatService;
import com.ureclive.urec_live_backend.service.AiUsageLimits;
import java.security.Principal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController
@RequestMapping("/api/chat")
public class UrecChatController {
    public record Message(@NotNull @Pattern(regexp = "user|assistant") String role,
                          @NotBlank @Size(max = 8000) String content) {}
    public record Request(@NotEmpty @Size(max = 20) List<@NotNull @Valid Message> messages,
            com.fasterxml.jackson.databind.JsonNode currentWorkout) {}
    private final UrecChatService service;

    private final AiUsageLimits limits;

    public UrecChatController(UrecChatService service, AiUsageLimits limits) {
        this.service = service;
        this.limits = limits;
    }

    @PostMapping
    public UrecChatService.Answer chat(@Valid @RequestBody Request request, Principal account) {
        limits.chat(account.getName());
        return answer(service, request, false);
    }

    static UrecChatService.Answer answer(UrecChatService service, Request request, boolean guest) {
        if (!request.messages().get(request.messages().size() - 1).role().equals("user")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Last message must be from the user");
        }
        if (request.currentWorkout() != null && request.currentWorkout().toString().length() > 16000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current workout is too large");
        var messages = request.messages().stream().map(m -> new UrecChatService.Message(m.role(), m.content())).toList();
        return guest ? service.answer(messages, true) : service.answer(messages, false, request.currentWorkout());
    }
}
