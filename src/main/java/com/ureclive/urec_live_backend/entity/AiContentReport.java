package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * A member's or guest's report of an AI answer (Google Play's AI-generated content policy). AI answers
 * aren't stored on the server, so the report carries the reported text itself. Deleted with the
 * reporter's account.
 */
@Entity
@Table(name = "ai_content_reports", indexes = {
    @Index(name = "idx_ai_report_status", columnList = "status, reported_at"),
    @Index(name = "idx_ai_report_reporter", columnList = "reporter_username"),
    @Index(name = "idx_ai_report_guest", columnList = "guest_hash, reported_at")
})
public class AiContentReport {

    public static final int MAX_NOTE_LENGTH = 500;
    public static final int MAX_PROMPT_LENGTH = 2000;
    public static final int MAX_CONTENT_LENGTH = 4000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Convert(converter = ReportEnumConverters.AiSourceConverter.class)
    @Column(nullable = false, length = 20)
    private AiReportSource source;

    /** Null for a guest. */
    @Column(name = "reporter_username", length = 50)
    private String reporterUsername;

    /** A guest's preview credential, hashed (as GuestAiService stores it), for the hourly limit. Null for members. */
    @Column(name = "guest_hash", length = 64)
    private String guestHash;

    @Convert(converter = ReportEnumConverters.ReasonConverter.class)
    @Column(nullable = false, length = 20)
    private ReportReason reason;

    @Column(length = MAX_NOTE_LENGTH)
    private String note;

    /** What the member asked (the AI tab), if anything. */
    @Column(length = MAX_PROMPT_LENGTH)
    private String prompt;

    /** The reported answer, or Matt's recent turns. */
    @Column(nullable = false, length = MAX_CONTENT_LENGTH)
    private String content;

    @Convert(converter = ReportEnumConverters.StatusConverter.class)
    @Column(nullable = false, length = 20)
    private ReportStatus status = ReportStatus.OPEN;

    @Column(name = "reported_at", nullable = false, updatable = false)
    private Instant reportedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /** The staff member who resolved it. */
    @Column(name = "resolved_by", length = 50)
    private String resolvedBy;

    /** Optimistic lock, so two staff resolving at once can't both succeed. */
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    @PrePersist
    void onCreate() {
        if (reportedAt == null) reportedAt = Instant.now();
    }

    protected AiContentReport() {}

    public AiContentReport(AiReportSource source, String reporterUsername, String guestHash,
                           ReportReason reason, String note, String prompt, String content) {
        this.source = source;
        this.reporterUsername = reporterUsername;
        this.guestHash = guestHash;
        this.reason = reason;
        this.note = note;
        this.prompt = prompt;
        this.content = content;
    }

    public void resolve(ReportStatus outcome, String staff) {
        this.status = outcome;
        this.resolvedAt = Instant.now();
        this.resolvedBy = staff;
    }

    public Long getId() { return id; }
    public AiReportSource getSource() { return source; }
    public String getReporterUsername() { return reporterUsername; }
    public String getGuestHash() { return guestHash; }
    public ReportReason getReason() { return reason; }
    public String getNote() { return note; }
    public String getPrompt() { return prompt; }
    public String getContent() { return content; }
    public ReportStatus getStatus() { return status; }
    public Instant getReportedAt() { return reportedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getResolvedBy() { return resolvedBy; }
}
