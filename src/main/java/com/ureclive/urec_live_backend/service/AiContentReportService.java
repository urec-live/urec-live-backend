package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.AiContentReportRequest;
import com.ureclive.urec_live_backend.dto.AiContentReportResponse;
import com.ureclive.urec_live_backend.entity.AiContentReport;
import com.ureclive.urec_live_backend.entity.ReportStatus;
import com.ureclive.urec_live_backend.repository.AiContentReportRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Reports of AI answers (the AI tab and Matt), from members and from guests trying the AI preview,
 * and the staff queue that reviews them. Google Play's AI-generated content policy needs both.
 */
@Service
public class AiContentReportService {

    /** Reports one member, or one guest credential, can file per hour. */
    public static final int HOURLY_LIMIT = 20;

    private final AiContentReportRepository reports;
    private final GuestAiService guests;

    public AiContentReportService(AiContentReportRepository reports, GuestAiService guests) {
        this.reports = reports;
        this.guests = guests;
    }

    /**
     * Saves a report from a signed-in member ({@code username}) or, when there is none, from the guest
     * whose preview credential is {@code guestToken}. Neither: 401.
     */
    public AiContentReportResponse submit(String username, String guestToken, AiContentReportRequest request) {
        String guestHash = null;
        if (username == null) {
            if (guestToken == null || guestToken.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SIGN_IN_REQUIRED");
            }
            guestHash = guests.requireGuest(guestToken);
        }
        Instant since = Instant.now().minus(Duration.ofHours(1));
        long recent = username != null
                ? reports.countByReporterUsernameAndReportedAtAfter(username, since)
                : reports.countByGuestHashAndReportedAtAfter(guestHash, since);
        if (recent >= HOURLY_LIMIT) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REPORTS");
        }
        AiContentReport saved = reports.save(new AiContentReport(
                request.source(), username, guestHash, request.reason(),
                blankToNull(request.note()), blankToNull(request.prompt()), request.content().strip()));
        return AiContentReportResponse.from(saved);
    }

    /**
     * The staff queue. {@code OPEN} (the default): open reports, oldest first. {@code RESOLVED}: the
     * rest, most recently resolved first. {@code ALL}: open ones, then resolved ones.
     */
    public List<AiContentReportResponse> list(String status) {
        String filter = status == null || status.isBlank() ? "OPEN" : status.trim().toUpperCase(Locale.ROOT);
        List<AiContentReport> found = switch (filter) {
            case "OPEN" -> reports.findByStatusOrderByReportedAtAsc(ReportStatus.OPEN);
            case "RESOLVED" -> reports.findByStatusNotOrderByResolvedAtDesc(ReportStatus.OPEN);
            case "ALL" -> {
                List<AiContentReport> all = new ArrayList<>(reports.findByStatusOrderByReportedAtAsc(ReportStatus.OPEN));
                all.addAll(reports.findByStatusNotOrderByResolvedAtDesc(ReportStatus.OPEN));
                yield all;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be OPEN, RESOLVED or ALL");
        };
        return found.stream().map(AiContentReportResponse::from).toList();
    }

    public long openCount() {
        return reports.countByStatus(ReportStatus.OPEN);
    }

    /**
     * Closes an open report as ACTIONED (the default) or DISMISSED. 404 if there's no such report; 409
     * if it's already resolved, or another admin resolved it at the same moment.
     */
    public AiContentReportResponse resolve(Long id, ReportStatus outcome, String staff) {
        ReportStatus result = outcome == null ? ReportStatus.ACTIONED : outcome;
        if (result == ReportStatus.OPEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "outcome must be ACTIONED or DISMISSED");
        }
        AiContentReport report = reports.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Report not found"));
        if (report.getStatus() != ReportStatus.OPEN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Report already resolved");
        }
        report.resolve(result, staff);
        try {
            return AiContentReportResponse.from(reports.saveAndFlush(report));
        } catch (OptimisticLockingFailureException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Report already resolved");
        }
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
