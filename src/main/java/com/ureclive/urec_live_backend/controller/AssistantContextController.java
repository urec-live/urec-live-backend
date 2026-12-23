package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.AssistantContext;
import com.ureclive.urec_live_backend.service.AssistantContextService;
import jakarta.validation.constraints.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import java.time.Instant;

@RestController
@RequestMapping("/api/assistant")
@Validated
public class AssistantContextController {
    private final AssistantContextService service;
    public AssistantContextController(AssistantContextService service) { this.service = service; }

    @GetMapping("/context")
    public ResponseEntity<AssistantContext> context(@RequestParam(defaultValue = "") @Size(max = 2000) String query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.context(query));
    }

    @GetMapping("/history")
    public ResponseEntity<AssistantContext.History> history(@RequestParam Instant from, @RequestParam Instant to,
            @RequestParam(required = false) Long exerciseId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.history(from, to, exerciseId, page, size));
    }
    @ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
    public ResponseEntity<java.util.Map<String, String>> invalidQuery() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(java.util.Map.of("error", "Invalid assistant query"));
    }

}
