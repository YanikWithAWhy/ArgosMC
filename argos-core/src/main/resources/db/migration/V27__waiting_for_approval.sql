-- A verdict that bans for good and waits for a second person puts its case into a status of its own: unassigned, so
-- someone who may approve it can take it and review the verdict.
ALTER TABLE cases DROP CONSTRAINT IF EXISTS cases_status_check;
ALTER TABLE cases ADD CONSTRAINT cases_status_check
    CHECK (status IN ('NEW', 'IN_PROGRESS', 'WAITING', 'APPROVAL', 'CLOSED'));

UPDATE cases SET status = 'APPROVAL', assignee_uuid = NULL, waiting_for = NULL, waiting_until = NULL
WHERE status <> 'CLOSED' AND id IN (SELECT case_id FROM verdict_approvals);
