package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.service.ChatModeration;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/messaging/moderation")
public class ChatModerationController {
    private final ChatModeration moderation;

    public ChatModerationController(ChatModeration moderation) {
        this.moderation = moderation;
    }

    @GetMapping
    public ChatModeration.Settings settings(Principal principal) {
        return moderation.settings(principal.getName());
    }

    @PutMapping("/blocks/{username}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(Principal principal, @PathVariable String username) {
        moderation.block(principal.getName(), username);
    }

    @DeleteMapping("/blocks/{username}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(Principal principal, @PathVariable String username) {
        moderation.unblock(principal.getName(), username);
    }
}
