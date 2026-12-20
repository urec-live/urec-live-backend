package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.entity.AiContentReport;
import com.ureclive.urec_live_backend.entity.AiReportSource;
import com.ureclive.urec_live_backend.entity.ReportReason;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** POST /api/ai/reports: the reported answer travels with the report, since AI answers aren't stored. */
public record AiContentReportRequest(
        @NotNull(message = "Source is required") AiReportSource source,
        @NotNull(message = "Reason is required") ReportReason reason,
        @Size(max = AiContentReport.MAX_NOTE_LENGTH, message = "Note must be at most 500 characters") String note,
        @Size(max = AiContentReport.MAX_PROMPT_LENGTH, message = "Prompt must be at most 2000 characters") String prompt,
        @NotBlank(message = "Content is required")
        @Size(max = AiContentReport.MAX_CONTENT_LENGTH, message = "Content must be at most 4000 characters") String content) {}
