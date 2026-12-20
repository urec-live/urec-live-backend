-- Plan 2 (feature/community-rules): the community rules version each member agreed to.
-- NULL = not yet agreed; such members can read chat but not post until they accept in the app.
-- Hibernate's ddl-auto=update adds the same column; this keeps a database that doesn't run it in step.
ALTER TABLE users ADD COLUMN IF NOT EXISTS community_rules_version INTEGER;
