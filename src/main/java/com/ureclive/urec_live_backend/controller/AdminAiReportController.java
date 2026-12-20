package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.AiContentReportResponse;
import com.ureclive.urec_live_backend.dto.ResolveAiReportRequest;
import com.ureclive.urec_live_backend.service.AiContentReportService;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** The admin dashboard's "AI answers" queue: reported AI tab and Matt answers. */
@RestController
@RequestMapping("/api/admin/ai-reports")
@CrossOrigin(origins = "*")
// Role names are stored as-is (the admin UI assigns "ADMIN"), so accept both forms like AdminChatReportController
@PreAuthorize("hasAuthority('ADMIN') or hasAuthority('ROLE_ADMIN')")
public class AdminAiReportController {

    private static final Logger logger = LoggerFactory.getLogger(AdminAiReportController.class);

    private final AiContentReportService reports;

    public AdminAiReportController(AiContentReportService reports) {
        this.reports = reports;
    }

    /** GET /api/admin/ai-reports?status=OPEN|RESOLVED|ALL (default OPEN, oldest first). */
    @GetMapping
    public List<AiContentReportResponse> list(@RequestParam(required = false) String status) {
        logger.info("[GET /api/admin/ai-reports] status={}", status);
        return reports.list(status);
    }

    /** GET /api/admin/ai-reports/summary: the open count, for the sidebar badge (polled; not logged). */
    @GetMapping("/summary")
    public Map<String, Long> summary() {
        return Map.of("open", reports.openCount());
    }

    /** POST /api/admin/ai-reports/{id}/resolve, optional body {outcome: ACTIONED|DISMISSED}. */
    @PostMapping("/{id}/resolve")
    public AiContentReportResponse resolve(@PathVariable Long id,
                                           @RequestBody(required = false) ResolveAiReportRequest request,
                                           Authentication auth) {
        logger.info("[POST /api/admin/ai-reports/{}/resolve]", id);
        return reports.resolve(id, request == null ? null : request.outcome(), auth.getName());
    }
}
