package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.AiContentReport;
import com.ureclive.urec_live_backend.entity.ReportStatus;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiContentReportRepository extends JpaRepository<AiContentReport, Long> {
    List<AiContentReport> findByStatusOrderByReportedAtAsc(ReportStatus status);

    List<AiContentReport> findByStatusNotOrderByResolvedAtDesc(ReportStatus status);

    long countByStatus(ReportStatus status);

    long countByReporterUsernameAndReportedAtAfter(String reporterUsername, Instant since);

    long countByGuestHashAndReportedAtAfter(String guestHash, Instant since);
}
