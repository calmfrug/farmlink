SET @w1 = (SELECT id FROM member WHERE email = 'worker1@demo.local');
SET @w2 = (SELECT id FROM member WHERE email = 'worker2@demo.local');
SET @w3 = (SELECT id FROM member WHERE email = 'worker3@demo.local');
SET @w4 = (SELECT id FROM member WHERE email = 'worker4@demo.local');
SET @w5 = (SELECT id FROM member WHERE email = 'worker5@demo.local');
SET @finished = @today - INTERVAL 4 DAY + INTERVAL 18 HOUR;

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)
VALUES (@job_open, @w1, 'APPLIED', @now - INTERVAL 1 DAY);

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at)
VALUES (@job_open, @w2, 'ACCEPTED', @now - INTERVAL 2 DAY, @now - INTERVAL 1 DAY, @now - INTERVAL 1 DAY);
SET @app_accepted = LAST_INSERT_ID();

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, reject_reason)
VALUES (@job_open, @w3, 'REJECTED', @now - INTERVAL 2 DAY, @now - INTERVAL 1 DAY,
        '이번에는 경험자 위주로 모십니다.');

INSERT INTO job_application
    (job_post_id, applicant_id, status, canceled_by, applied_at, canceled_at, cancel_reason)
VALUES (@job_open, @w4, 'CANCELED', 'APPLICANT', @now - INTERVAL 2 DAY, @now - INTERVAL 1 DAY,
        '일정이 바뀌었습니다.');

INSERT INTO job_application
    (job_post_id, applicant_id, status, canceled_by, applied_at, canceled_at, cancel_reason)
VALUES (@job_canceled, @w4, 'CANCELED', 'POSTER', @now - INTERVAL 3 DAY, @now - INTERVAL 1 DAY,
        '날씨 때문에 작업을 미룹니다.');

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at)
VALUES (@job_closed, @w3, 'ACCEPTED', @now - INTERVAL 3 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY);
SET @app_closed = LAST_INSERT_ID();

INSERT INTO job_application
    (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at, finished_at)
VALUES (@job_completed, @w1, 'COMPLETED', @now - INTERVAL 15 DAY, @now - INTERVAL 14 DAY,
        @now - INTERVAL 14 DAY, @finished);
SET @app_paid = LAST_INSERT_ID();

INSERT INTO job_application
    (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at, finished_at)
VALUES (@job_completed, @w2, 'COMPLETED', @now - INTERVAL 15 DAY, @now - INTERVAL 14 DAY,
        @now - INTERVAL 14 DAY, @finished);
SET @app_unpaid = LAST_INSERT_ID();

INSERT INTO job_application
    (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at, finished_at)
VALUES (@job_completed, @w5, 'NO_SHOW', @now - INTERVAL 15 DAY, @now - INTERVAL 14 DAY,
        @now - INTERVAL 14 DAY, @finished);
SET @app_no_show = LAST_INSERT_ID();

INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checkin_code)
SELECT @app_accepted, @w2, work_date, 'PENDING', LPAD(FLOOR(RAND() * 1000000), 6, '0') FROM job_post_date WHERE job_post_id = @job_open;

INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checkin_code)
SELECT @app_closed, @w3, work_date, 'PENDING', LPAD(FLOOR(RAND() * 1000000), 6, '0') FROM job_post_date WHERE job_post_id = @job_closed;

INSERT INTO work_schedule
    (application_id, worker_id, work_date, attendance, checked_at, checked_by, checkin_code)
SELECT a.id, a.applicant_id, d.work_date,
       CASE WHEN a.id = @app_no_show THEN 'NO_SHOW' ELSE 'ATTENDED' END,
       d.work_date + INTERVAL 18 HOUR, 'POSTER', LPAD(FLOOR(RAND() * 1000000), 6, '0')
FROM job_application a
JOIN job_post_date d ON d.job_post_id = a.job_post_id
WHERE a.id IN (@app_paid, @app_unpaid, @app_no_show);

INSERT INTO settlement
    (application_id, poster_id, worker_id, daily_wage, work_days, amount, status, paid_at, created_at)
VALUES
    (@app_paid, @p1, @w1, 120000, 3, 360000, 'PAID', @now - INTERVAL 1 DAY, @finished),
    (@app_unpaid, @p1, @w2, 120000, 3, 360000, 'UNPAID', NULL, @finished);

INSERT INTO review (application_id, reviewer_id, reviewee_id, rating, comment, created_at)
VALUES
    (@app_paid, @p1, @w1, 5, '성실하게 일해 주셨습니다.', @finished + INTERVAL 1 DAY),
    (@app_paid, @w1, @p1, 4, '작업 안내가 친절했습니다.', @finished + INTERVAL 1 DAY);

INSERT INTO job_application_date (application_id, work_date)
SELECT a.id, d.work_date
FROM job_application a
JOIN job_post_date d ON d.job_post_id = a.job_post_id;

UPDATE job_post_date d
SET d.accepted_count = (
    SELECT COUNT(*) FROM job_application a
    WHERE a.job_post_id = d.job_post_id AND a.status IN ('ACCEPTED', 'COMPLETED', 'NO_SHOW'));

SET @part_first = (SELECT first_work_date FROM job_post WHERE id = @job_open3);

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at)
VALUES (@job_open3, @w2, 'ACCEPTED', @now - INTERVAL 100 MINUTE, @now - INTERVAL 80 MINUTE,
        @now - INTERVAL 80 MINUTE);
SET @app_part_w2 = LAST_INSERT_ID();

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at)
VALUES (@job_open3, @w3, 'ACCEPTED', @now - INTERVAL 90 MINUTE, @now - INTERVAL 70 MINUTE,
        @now - INTERVAL 70 MINUTE);
SET @app_part_w3 = LAST_INSERT_ID();

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)
VALUES (@job_open3, @w1, 'APPLIED', @now - INTERVAL 60 MINUTE);
SET @app_waiting = LAST_INSERT_ID();

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)
VALUES (@job_open3, @w4, 'APPLIED', @now - INTERVAL 30 MINUTE);
SET @app_partial = LAST_INSERT_ID();

INSERT INTO job_application_date (application_id, work_date)
VALUES
    (@app_part_w2, @part_first),
    (@app_part_w3, @part_first),
    (@app_waiting, @part_first),
    (@app_partial, @part_first + INTERVAL 1 DAY);

INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checkin_code)
VALUES
    (@app_part_w2, @w2, @part_first, 'PENDING', LPAD(FLOOR(RAND() * 1000000), 6, '0')),
    (@app_part_w3, @w3, @part_first, 'PENDING', LPAD(FLOOR(RAND() * 1000000), 6, '0'));

UPDATE job_post_date
SET accepted_count = 2
WHERE job_post_id = @job_open3 AND work_date = @part_first;
