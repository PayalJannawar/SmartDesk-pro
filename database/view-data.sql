-- Open in pgAdmin / psql (database: smartdesk) to see every live / audited record.
\dt
SELECT id, code, title, severity, status, team, assigned_engineer_name, priority_score, sla_breached, created_at FROM incidents ORDER BY id DESC;
SELECT * FROM incident_history ORDER BY id DESC LIMIT 100;   -- audit trail of every ticket step
SELECT * FROM algorithm_logs  ORDER BY id DESC LIMIT 100;    -- heap / greedy / queue / escalation log
SELECT * FROM notifications   ORDER BY id DESC LIMIT 50;
SELECT * FROM chat_messages   ORDER BY id DESC LIMIT 50;
SELECT * FROM monitoring_alerts ORDER BY id DESC LIMIT 50;
