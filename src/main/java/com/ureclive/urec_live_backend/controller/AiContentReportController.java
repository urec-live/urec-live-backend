package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.AiContentReportRequest;
import com.ureclive.urec_live_backend.dto.AiContentReportResponse;
import com.ureclive.urec_live_backend.service.AiContentReportService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * POST /api/ai/reports: report an AI answer from the AI tab or Matt. Members send their JWT; guests
 * trying the AI preview send their X-Guest-Token (the path is open in SecurityConfig for them).
 */
@RestController
@RequestMapping("/api/ai/reports")
public class AiContentReportController {

    private final AiContentReportService reports;

    public AiContentReportController(AiContentReportService reports) {
        this.reports = reports;
    }

    @PostMapping
    public ResponseEntity<AiContentReportResponse> report(
            Authentication auth,
            @RequestHeader(value = "X-Guest-Token", required = false) String guestToken,
            @Valid @RequestBody AiContentReportRequest request) {
        String username = auth == null || auth instanceof AnonymousAuthenticationToken || !auth.isAuthenticated()
                ? null : auth.getName();
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(reports.submit(username, guestToken, request));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> error(ResponseStatusException error) {
        String reason = error.getReason();
        String code = reason != null && reason.matches("[A-Z_]+") ? reason : "REPORT_FAILED";
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", code));
    }
}
