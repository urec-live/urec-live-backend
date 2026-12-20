-- Reports of AI answers (AI tab and Matt), plan 1 of the Google Play work.
-- ddl-auto=update creates this table too; run this on production before the deploy so the
-- indexes exist from the start.
CREATE TABLE IF NOT EXISTS ai_content_reports (
    id BIGSERIAL PRIMARY KEY,
    source VARCHAR(20) NOT NULL,
    reporter_username VARCHAR(50),
    guest_hash VARCHAR(64),
    reason VARCHAR(20) NOT NULL,
    note VARCHAR(500),
    prompt VARCHAR(2000),
    content VARCHAR(4000) NOT NULL,
    status VARCHAR(20) NOT NULL,
    reported_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    resolved_at TIMESTAMP(6) WITH TIME ZONE,
    resolved_by VARCHAR(50),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_ai_report_status ON ai_content_reports (status, reported_at);
CREATE INDEX IF NOT EXISTS idx_ai_report_reporter ON ai_content_reports (reporter_username);
CREATE INDEX IF NOT EXISTS idx_ai_report_guest ON ai_content_reports (guest_hash, reported_at);
