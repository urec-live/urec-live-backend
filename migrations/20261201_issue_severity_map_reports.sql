-- Apply before deploying the "Moved" / "Missing" equipment issue reports (Neon and prod).
-- Hibernate created this check constraint for the original two severities, and ddl-auto=update never
-- widens it, so MOVED/MISSING inserts fail until it's gone. New databases get the full list.
ALTER TABLE equipment_issue_reports DROP CONSTRAINT IF EXISTS equipment_issue_reports_severity_check;
-- Rollback: roll the clients back first; re-adding the constraint fails while MOVED/MISSING rows exist.
