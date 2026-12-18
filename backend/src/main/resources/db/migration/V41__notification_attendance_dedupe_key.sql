UPDATE notification n
JOIN (
    SELECT application_id, MIN(id) AS min_id
    FROM notification
    WHERE type = 'AUTO_ATTENDANCE_SOON' AND application_id IS NOT NULL
    GROUP BY application_id
) first_row ON first_row.min_id = n.id
LEFT JOIN notification keyed
    ON keyed.dedupe_key = CONVERT(CONCAT('AUTO_ATTENDANCE_SOON:', n.application_id) USING utf8mb4)
SET n.dedupe_key = CONVERT(CONCAT('AUTO_ATTENDANCE_SOON:', n.application_id) USING utf8mb4)
WHERE n.dedupe_key IS NULL
  AND keyed.id IS NULL;

ALTER TABLE notification
    DROP INDEX idx_notification_application_type;
