SET @cutoff = DATE_SUB(CURDATE(), INTERVAL 89 DAY);
SET @window_start = TIMESTAMP(@cutoff);
SET @disputes = COALESCE(@disputes, 3000);

CREATE TEMPORARY TABLE tmp_late_cancel (
    rn              INT      PRIMARY KEY,
    application_id  BIGINT   NOT NULL,
    job_post_id     BIGINT   NOT NULL,
    first_work_date DATE     NOT NULL,
    canceled_at     DATETIME NOT NULL
);

INSERT INTO tmp_late_cancel
    (rn, application_id, job_post_id, first_work_date, canceled_at)
SELECT rn, application_id, job_post_id, first_work_date,
       TIMESTAMP(first_work_date) - INTERVAL 1 DAY + INTERVAL 10 HOUR
FROM (
    SELECT ROW_NUMBER() OVER (ORDER BY a.id) AS rn,
           a.id AS application_id, a.job_post_id, j.first_work_date
    FROM job_application a
    JOIN job_post j ON j.id = a.job_post_id
    WHERE a.status = 'ACCEPTED'
      AND a.accepted_at IS NOT NULL
      AND j.status = 'CLOSED'
      AND j.first_work_date BETWEEN @cutoff AND CURDATE()
) ranked
WHERE rn <= 80;

INSERT INTO tmp_late_cancel
    (rn, application_id, job_post_id, first_work_date, canceled_at)
SELECT rn + 80, application_id, job_post_id, first_work_date,
       GREATEST(accepted_at + INTERVAL 10 MINUTE,
                TIMESTAMP(first_work_date) - INTERVAL 2 DAY + INTERVAL 10 HOUR)
FROM (
    SELECT ROW_NUMBER() OVER (ORDER BY a.id) AS rn,
           a.id AS application_id, a.job_post_id, j.first_work_date, a.accepted_at
    FROM job_application a
    JOIN job_post j ON j.id = a.job_post_id
    WHERE a.status = 'ACCEPTED'
      AND a.accepted_at IS NOT NULL
      AND j.status = 'CLOSED'
      AND j.first_work_date BETWEEN @cutoff AND CURDATE()
      AND a.accepted_at <= TIMESTAMP(j.first_work_date) - INTERVAL 1 DAY
          - INTERVAL 20 MINUTE
) ranked
WHERE rn <= 80;

UPDATE job_application a
JOIN tmp_late_cancel t ON t.application_id = a.id
SET a.status = 'CANCELED',
    a.canceled_by = 'POSTER',
    a.canceled_at = t.canceled_at,
    a.cancel_reason = '농장 사정으로 취소합니다.';

DELETE ws
FROM work_schedule ws
JOIN tmp_late_cancel t ON t.application_id = ws.application_id
WHERE ws.attendance = 'PENDING'
  AND ws.work_date >= DATE(t.canceled_at);

UPDATE work_schedule ws
JOIN tmp_late_cancel t ON t.application_id = ws.application_id
SET ws.attendance = 'ATTENDED', ws.checked_by = 'SYSTEM', ws.checked_at = t.canceled_at
WHERE ws.attendance = 'PENDING'
  AND ws.work_date < DATE(t.canceled_at);

UPDATE job_post_date d
JOIN (
    SELECT a.job_post_id, ad.work_date, COUNT(*) AS canceled_count
    FROM job_application a
    JOIN tmp_late_cancel t ON t.application_id = a.id
    JOIN job_application_date ad ON ad.application_id = a.id
    GROUP BY a.job_post_id, ad.work_date
) c ON c.job_post_id = d.job_post_id AND c.work_date = d.work_date
SET d.accepted_count = d.accepted_count - c.canceled_count;

INSERT INTO member (email, password, name, member_type, status, created_at, updated_at)
SELECT 'perf-admin@perf.local', 'not-a-login-hash', '성능관리자', 'ADMIN', 'ACTIVE', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM member WHERE email = 'perf-admin@perf.local');
SET @admin_id = (SELECT id FROM member WHERE email = 'perf-admin@perf.local');

CREATE TEMPORARY TABLE tmp_dispute (
    rn             INT      PRIMARY KEY,
    schedule_id    BIGINT   NOT NULL,
    application_id BIGINT   NOT NULL,
    worker_id      BIGINT   NOT NULL,
    poster_id      BIGINT   NOT NULL,
    no_show_at     DATETIME NOT NULL,
    status         VARCHAR(10) NOT NULL,
    processed_at   DATETIME NOT NULL,
    created_at     DATETIME NOT NULL
);

INSERT INTO tmp_dispute
    (rn, schedule_id, application_id, worker_id, poster_id, no_show_at, status, processed_at,
     created_at)
SELECT rn, schedule_id, application_id, worker_id, poster_id,
       no_show_at,
       IF(rn % 2 = 0, 'ACCEPTED', 'DISMISSED'),
       CASE
           WHEN rn % 20 IN (19, 0)
                AND no_show_at < TIMESTAMP(DATE_SUB(@cutoff, INTERVAL 5 DAY))
               THEN no_show_at + INTERVAL (1 + rn % 3) DAY
           ELSE GREATEST(no_show_at + INTERVAL 2 HOUR,
                         NOW() - INTERVAL ((rn * 37) % (89 * 24)) HOUR)
       END,
       no_show_at + INTERVAL 1 HOUR
FROM (
    SELECT ROW_NUMBER() OVER (ORDER BY ws.id) AS rn,
           ws.id AS schedule_id, ws.application_id, ws.worker_id, j.poster_id,
           ws.checked_at AS no_show_at
    FROM work_schedule ws
    JOIN job_application a ON a.id = ws.application_id
    JOIN job_post j ON j.id = a.job_post_id
    WHERE ws.attendance = 'NO_SHOW'
      AND ws.checked_by = 'POSTER'
) selected
WHERE rn <= @disputes;

UPDATE work_schedule ws
JOIN tmp_dispute t ON t.schedule_id = ws.id
SET ws.checkin_at = TIMESTAMP(ws.work_date, '08:30:00'),
    ws.checkin_type = 'SELF';

INSERT INTO attendance_dispute
    (schedule_id, application_id, worker_id, poster_id, reason, no_show_at, status, admin_id,
     admin_comment, created_at, processed_at)
SELECT t.schedule_id, t.application_id, t.worker_id, t.poster_id,
       '출근 신고를 했는데 노쇼로 처리되었습니다.',
       t.no_show_at, t.status, @admin_id,
       IF(t.status = 'ACCEPTED', '출근 신고가 확인되었습니다.', '출근 신고가 확인되지 않았습니다.'),
       t.created_at, t.processed_at
FROM tmp_dispute t;

UPDATE work_schedule ws
JOIN tmp_dispute t ON t.schedule_id = ws.id
SET ws.attendance = IF(t.status = 'ACCEPTED', 'ATTENDED', 'NO_SHOW'),
    ws.checked_by = 'ADMIN',
    ws.checked_at = t.processed_at;

UPDATE job_application a
JOIN tmp_dispute t ON t.application_id = a.id
SET a.status = IF(t.status = 'ACCEPTED', 'COMPLETED', 'NO_SHOW'),
    a.finished_at = t.processed_at;

INSERT INTO settlement
    (application_id, poster_id, worker_id, daily_wage, work_days, amount, status, paid_at,
     created_at)
SELECT a.id, j.poster_id, a.applicant_id, j.daily_wage, 1, j.daily_wage, 'UNPAID', NULL,
       t.processed_at
FROM tmp_dispute t
JOIN job_application a ON a.id = t.application_id
JOIN job_post j ON j.id = a.job_post_id
WHERE t.status = 'ACCEPTED'
  AND NOT EXISTS (SELECT 1 FROM settlement s WHERE s.application_id = a.id);

ANALYZE TABLE job_application, job_application_date, work_schedule, attendance_dispute, settlement;
