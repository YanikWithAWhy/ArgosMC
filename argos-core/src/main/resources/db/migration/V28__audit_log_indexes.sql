-- The audit log grows for a year. Filtering by action or by time, and listing which actions and actors there are,
-- read an index instead of the whole table.
CREATE INDEX audit_log_action_idx ON audit_log (action, id);
CREATE INDEX audit_log_time_idx ON audit_log (occurred_at);
