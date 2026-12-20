package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.entity.ReportStatus;

/** POST /api/admin/ai-reports/{id}/resolve: DISMISSED (nothing wrong) or ACTIONED (the default: staff followed up). */
public record ResolveAiReportRequest(ReportStatus outcome) {}
