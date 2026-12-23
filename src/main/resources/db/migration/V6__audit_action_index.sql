-- Serves the admin audit view filtered by action, newest first.
CREATE INDEX idx_audit_action ON audit_log (action, id DESC);
