package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.entity.AiContentReport;
import com.ureclive.urec_live_backend.entity.AiReportSource;
import com.ureclive.urec_live_backend.entity.ReportReason;
import com.ureclive.urec_live_backend.entity.ReportStatus;
import java.time.Instant;

/** An AI answer report. Members get back only their own; the admin queue sees the reporter ("Guest" when null). */
public record AiContentReportResponse(
        Long id,
        AiReportSource source,
        String reporterUsername,
        boolean guest,
        ReportReason reason,
        String note,
        String prompt,
        String content,
        ReportStatus status,
        Instant reportedAt,
        Instant resolvedAt,
        String resolvedBy) {

    public static AiContentReportResponse from(AiContentReport report) {
        return new AiContentReportResponse(
                report.getId(),
                report.getSource(),
                report.getReporterUsername(),
                report.getReporterUsername() == null,
                report.getReason(),
                report.getNote(),
                report.getPrompt(),
                report.getContent(),
                report.getStatus(),
                report.getReportedAt(),
                report.getResolvedAt(),
                report.getResolvedBy());
    }
}
