SET SESSION cte_max_recursion_depth = 600000;

CREATE TEMPORARY TABLE tmp_worker (k INT PRIMARY KEY, id BIGINT NOT NULL);
CREATE TEMPORARY TABLE tmp_poster (k INT PRIMARY KEY, id BIGINT NOT NULL);
CREATE TEMPORARY TABLE tmp_job (
    k INT PRIMARY KEY, id BIGINT NOT NULL, poster_id BIGINT NOT NULL, status VARCHAR(10) NOT NULL,
    first_work_date DATE NOT NULL, last_work_date DATE NOT NULL, daily_wage INT NOT NULL,
    kind TINYINT NOT NULL);
CREATE TEMPORARY TABLE tmp_app (
    rn INT PRIMARY KEY, id BIGINT NOT NULL, job_post_id BIGINT NOT NULL,
    applicant_id BIGINT NOT NULL, poster_id BIGINT NOT NULL);
CREATE TEMPORARY TABLE tmp_seeker (k INT PRIMARY KEY, id BIGINT NOT NULL);
CREATE TEMPORARY TABLE tmp_open (rn INT PRIMARY KEY, id BIGINT NOT NULL, poster_id BIGINT NOT NULL,
    first_work_date DATE NOT NULL);

INSERT INTO member (email, password, name, member_type, status, grade_code, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 4001 UNION ALL SELECT n + 1 FROM seq WHERE n < 49000)
SELECT CONCAT('perf-worker', n, '@perf.local'), 'not-a-login-hash', CONCAT('성능작업자', n),
       'USER', 'ACTIVE', 'SPROUT', NOW() - INTERVAL (n % 400) DAY, NOW()
FROM seq;

INSERT INTO tmp_worker
SELECT CAST(SUBSTRING_INDEX(SUBSTRING(email, 12), '@', 1) AS UNSIGNED), id
FROM member WHERE email LIKE 'perf-worker%';
INSERT INTO tmp_poster
SELECT CAST(SUBSTRING_INDEX(SUBSTRING(email, 12), '@', 1) AS UNSIGNED), id
FROM member WHERE email LIKE 'perf-poster%';

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude,
     start_time, headcount, daily_wage, work_detail, first_work_date, last_work_date, status,
     completed_at, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 14000)
SELECT p.id, CONCAT('지난 공고 ', n),
       ELT(n % 17 + 1, '11', '26', '27', '28', '29', '30', '31', '36', '41', '51', '43', '44',
           '52', '46', '47', '48', '50'),
       ELT(n % 6 + 1, 'FRUIT', 'VEGETABLE', 'GRAIN', 'SPECIAL', 'LIVESTOCK', 'ETC'),
       ELT(n % 10 + 1, 'HARVEST', 'SOW_PLANT', 'THINNING', 'WEEDING', 'PACKING', 'PEST_CONTROL',
           'MACHINE', 'LIVESTOCK_CARE', 'FACILITY', 'ETC'),
       '성능 확인용 주소', NULL, NULL, '08:00:00', 10, 100000 + (n % 50) * 1000, NULL,
       CURDATE() - INTERVAL (70 + (n * 7) % 331) DAY,
       CURDATE() - INTERVAL (70 + (n * 7) % 331) DAY + INTERVAL (n % 3) DAY,
       'COMPLETED',
       CURDATE() - INTERVAL (70 + (n * 7) % 331) DAY + INTERVAL 1 DAY,
       CURDATE() - INTERVAL (80 + (n * 7) % 331) DAY,
       CURDATE() - INTERVAL (70 + (n * 7) % 331) DAY + INTERVAL 1 DAY
FROM seq JOIN tmp_poster p ON p.k = 1 + n % 1000;

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude,
     start_time, headcount, daily_wage, work_detail, first_work_date, last_work_date, status,
     completed_at, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 2000)
SELECT p.id, CONCAT('진행 중 공고 ', n),
       ELT(n % 17 + 1, '11', '26', '27', '28', '29', '30', '31', '36', '41', '51', '43', '44',
           '52', '46', '47', '48', '50'),
       ELT(n % 6 + 1, 'FRUIT', 'VEGETABLE', 'GRAIN', 'SPECIAL', 'LIVESTOCK', 'ETC'),
       ELT(n % 10 + 1, 'HARVEST', 'SOW_PLANT', 'THINNING', 'WEEDING', 'PACKING', 'PEST_CONTROL',
           'MACHINE', 'LIVESTOCK_CARE', 'FACILITY', 'ETC'),
       '성능 확인용 주소', NULL, NULL, '08:00:00', 10, 100000 + (n % 50) * 1000, NULL,
       CURDATE() - INTERVAL 3 DAY - INTERVAL (n % 3) DAY, CURDATE() - INTERVAL 3 DAY,
       'CLOSED', NULL, CURDATE() - INTERVAL 10 DAY, CURDATE() - INTERVAL 4 DAY
FROM seq JOIN tmp_poster p ON p.k = 1 + n % 1000;

INSERT INTO job_post_date (job_post_id, work_date)
SELECT id, first_work_date FROM job_post
WHERE title LIKE '지난 공고 %' OR title LIKE '진행 중 공고 %';

INSERT INTO tmp_job
SELECT ROW_NUMBER() OVER (ORDER BY id), id, poster_id, status, first_work_date, last_work_date,
       daily_wage,
       CASE WHEN title LIKE '지난 공고 %' THEN 2 WHEN title LIKE '진행 중 공고 %' THEN 1 ELSE 0 END
FROM job_post;

INSERT INTO job_application
    (job_post_id, applicant_id, status, canceled_by, applied_at, decided_at, accepted_at,
     canceled_at, finished_at)
WITH RECURSIVE seq (r) AS (SELECT 0 UNION ALL SELECT r + 1 FROM seq WHERE r < 9),
     x AS (
         SELECT j.k, j.id AS job_id, j.poster_id, j.status AS job_status, j.kind, j.first_work_date,
                j.last_work_date, s.r, w.id AS applicant_id,
                CASE
                    WHEN j.kind = 2 THEN ELT(s.r + 1, 'COMPLETED', 'COMPLETED', 'COMPLETED',
                        'COMPLETED', 'COMPLETED', 'COMPLETED', 'COMPLETED', 'REJECTED',
                        'CANCELED', 'NO_SHOW')
                    WHEN j.kind = 1 THEN ELT(s.r + 1, 'ACCEPTED', 'ACCEPTED', 'ACCEPTED',
                        'ACCEPTED', 'REJECTED')
                    WHEN j.status = 'OPEN' THEN ELT(s.r + 1, 'ACCEPTED', 'APPLIED', 'APPLIED',
                        'REJECTED', 'CANCELED')
                    WHEN j.status = 'CLOSED' THEN ELT(s.r + 1, 'COMPLETED', 'COMPLETED',
                        'REJECTED', 'CANCELED', 'REJECTED')
                    WHEN j.status = 'COMPLETED' THEN ELT(s.r + 1, 'COMPLETED', 'COMPLETED',
                        'COMPLETED', 'REJECTED', 'CANCELED')
                    ELSE ELT(s.r + 1, 'CANCELED', 'CANCELED', 'CANCELED', 'REJECTED', 'CANCELED')
                END AS status,
                CASE
                    WHEN j.first_work_date > CURDATE()
                        THEN NOW() - INTERVAL ((j.k * 13 + s.r * 5) % 43200) MINUTE
                    ELSE TIMESTAMP(j.first_work_date) - INTERVAL (1 + (j.k + s.r) % 20) DAY
                         - INTERVAL ((j.k * 7 + s.r) % 1440) MINUTE
                END AS applied_at
         FROM tmp_job j
         JOIN seq s ON s.r < CASE j.kind WHEN 2 THEN 10 ELSE 5 END
         JOIN tmp_worker w ON w.k = (j.k * 37 + s.r * 1009) % 49000 + 1)
SELECT job_id, applicant_id, status,
       CASE WHEN status = 'CANCELED'
            THEN CASE WHEN job_status IN ('HIDDEN', 'CANCELED') THEN 'POSTER' ELSE 'APPLICANT' END
       END,
       applied_at,
       CASE WHEN status <> 'APPLIED' AND status <> 'CANCELED' THEN applied_at + INTERVAL 10 MINUTE END,
       CASE WHEN status IN ('ACCEPTED', 'COMPLETED', 'NO_SHOW')
            THEN applied_at + INTERVAL 10 MINUTE END,
       CASE WHEN status = 'CANCELED' THEN applied_at + INTERVAL 30 MINUTE END,
       CASE WHEN status IN ('COMPLETED', 'NO_SHOW')
            THEN TIMESTAMP(last_work_date) + INTERVAL 1 DAY END
FROM x;

INSERT INTO job_application_date (application_id, work_date)
SELECT a.id, j.first_work_date FROM job_application a JOIN tmp_job j ON j.id = a.job_post_id;

INSERT INTO tmp_app
SELECT ROW_NUMBER() OVER (ORDER BY a.id), a.id, a.job_post_id, a.applicant_id, j.poster_id
FROM job_application a JOIN tmp_job j ON j.id = a.job_post_id;

INSERT INTO work_schedule
    (application_id, worker_id, work_date, attendance, checked_at, checked_by, checkin_at,
     checkin_type, checkin_code, checkin_fail_count)
SELECT a.id, a.applicant_id, j.first_work_date,
       CASE a.status WHEN 'COMPLETED' THEN 'ATTENDED' WHEN 'NO_SHOW' THEN 'NO_SHOW' ELSE 'PENDING' END,
       CASE WHEN a.status IN ('COMPLETED', 'NO_SHOW') THEN TIMESTAMP(j.first_work_date, '18:00:00') END,
       CASE WHEN a.status IN ('COMPLETED', 'NO_SHOW') THEN 'POSTER' END,
       NULL, NULL, LPAD(a.id % 1000000, 6, '0'), 0
FROM job_application a JOIN tmp_job j ON j.id = a.job_post_id
WHERE a.status IN ('ACCEPTED', 'COMPLETED', 'NO_SHOW');

INSERT INTO settlement
    (application_id, poster_id, worker_id, daily_wage, work_days, amount, status, paid_at,
     created_at)
SELECT a.id, j.poster_id, a.applicant_id, j.daily_wage, 1, j.daily_wage,
       IF(a.id % 5 = 0, 'UNPAID', 'PAID'),
       IF(a.id % 5 = 0, NULL, a.finished_at + INTERVAL 1 DAY), a.finished_at
FROM job_application a JOIN tmp_job j ON j.id = a.job_post_id
WHERE a.status = 'COMPLETED';

UPDATE job_post_date d
JOIN (SELECT job_post_id, COUNT(*) AS c FROM job_application
      WHERE status IN ('ACCEPTED', 'COMPLETED', 'NO_SHOW') GROUP BY job_post_id) a
    ON a.job_post_id = d.job_post_id
SET d.accepted_count = a.c;

INSERT INTO review (application_id, reviewer_id, reviewee_id, rating, comment, created_at)
SELECT c.id, IF(s.side = 0, c.applicant_id, c.poster_id), IF(s.side = 0, c.poster_id, c.applicant_id),
       ELT((c.id + s.side) % 10 + 1, 5, 5, 4, 4, 5, 3, 4, 5, 2, 1), NULL,
       c.finished_at + INTERVAL (1 + s.side) DAY
FROM (SELECT a.id, a.applicant_id, j.poster_id, a.finished_at
      FROM job_application a JOIN tmp_job j ON j.id = a.job_post_id
      WHERE a.status = 'COMPLETED' ORDER BY a.id LIMIT 50000) c
JOIN (SELECT 0 AS side UNION ALL SELECT 1) s;

INSERT INTO seeker_post
    (member_id, title, region_code, work_type_code, desired_wage, intro, first_available_date,
     last_available_date, status, created_at, updated_at)
SELECT w.id, CONCAT('성능 구직 글 ', w.k),
       ELT(w.k % 17 + 1, '11', '26', '27', '28', '29', '30', '31', '36', '41', '51', '43', '44',
           '52', '46', '47', '48', '50'),
       ELT(w.k % 10 + 1, 'HARVEST', 'SOW_PLANT', 'THINNING', 'WEEDING', 'PACKING', 'PEST_CONTROL',
           'MACHINE', 'LIVESTOCK_CARE', 'FACILITY', 'ETC'),
       100000 + (w.k % 50) * 1000,
       CASE WHEN w.k % 3 = 0 THEN CONCAT('경력 ', w.k % 10, '년, 수확 작업 가능합니다') END,
       CURDATE() + INTERVAL (w.k % 10) DAY, CURDATE() + INTERVAL (10 + w.k % 20) DAY,
       IF(w.k % 10 = 0, 'CLOSED', 'OPEN'),
       NOW() - INTERVAL (w.k % 40000) MINUTE, NOW() - INTERVAL (w.k % 40000) MINUTE
FROM tmp_worker w WHERE w.k <= 20000;

INSERT INTO seeker_post_date (seeker_post_id, available_date)
WITH RECURSIVE seq (d) AS (SELECT 0 UNION ALL SELECT d + 1 FROM seq WHERE d < 2)
SELECT p.id, p.first_available_date + INTERVAL s.d DAY FROM seeker_post p JOIN seq s;

INSERT INTO tmp_seeker SELECT w.k, p.id FROM seeker_post p JOIN tmp_worker w ON w.id = p.member_id;
INSERT INTO tmp_open
SELECT ROW_NUMBER() OVER (ORDER BY id), id, poster_id, first_work_date
FROM tmp_job WHERE kind = 0 AND status = 'OPEN';

INSERT INTO job_offer
    (job_post_id, seeker_post_id, poster_id, worker_id, status, canceled_by, offered_at, canceled_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 50000)
SELECT o.id, sk.id, o.poster_id, w.id,
       CASE WHEN n % 10 < 7 THEN 'OFFERED' WHEN n % 10 < 9 THEN 'DECLINED' ELSE 'CANCELED' END,
       IF(n % 10 = 9, 'POSTER', NULL),
       NOW() - INTERVAL (n % 5000) MINUTE,
       IF(n % 10 = 9, NOW() - INTERVAL (n % 5000) MINUTE + INTERVAL 5 MINUTE, NULL)
FROM seq
JOIN tmp_open o ON o.rn = 1 + (n * 11) % 6000
JOIN tmp_worker w ON w.k = 1 + n % 20000
JOIN tmp_seeker sk ON sk.k = w.k;

INSERT INTO job_offer_date (offer_id, work_date)
SELECT f.id, o.first_work_date FROM job_offer f JOIN tmp_open o ON o.id = f.job_post_id;

INSERT INTO notification (member_id, type, message, job_post_id, application_id, dedupe_key, read_at, created_at)
SELECT a.poster_id, 'AUTO_ATTENDANCE_SOON', CONCAT('성능 알림 ', a.id), a.job_post_id, a.id,
       CONVERT(CONCAT('AUTO_ATTENDANCE_SOON:', a.id) USING utf8mb4), NULL,
       NOW() - INTERVAL (a.id % 600) MINUTE
FROM tmp_app a JOIN job_application ja ON ja.id = a.id
JOIN tmp_job j ON j.id = a.job_post_id
WHERE j.kind = 1 AND ja.status = 'ACCEPTED' AND a.id % 2 = 0;
SET @soon = ROW_COUNT();

INSERT INTO notification (member_id, type, message, job_post_id, application_id, read_at, created_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 500000)
SELECT CASE WHEN n % 10 > 6 THEN w.id WHEN n % 10 IN (0, 3) THEN a.poster_id ELSE a.applicant_id END,
       ELT(n % 10 + 1, 'APPLICATION_RECEIVED', 'APPLICATION_ACCEPTED', 'APPLICATION_REJECTED',
           'APPLICATION_CANCELED_BY_WORKER', 'SETTLEMENT_PAID', 'ATTENDANCE_NO_SHOW',
           'APPLICATION_EXPIRED', 'GRADE_UP', 'QUESTION_RECEIVED', 'JOB_UNBLINDED'),
       CONCAT('성능 알림 ', n),
       IF(n % 10 > 6, NULL, a.job_post_id), IF(n % 10 > 6, NULL, a.id),
       IF(n % 10 < 7, NOW() - INTERVAL (n * 37 % 259200) MINUTE + INTERVAL 1 MINUTE, NULL),
       NOW() - INTERVAL (n * 37 % 259200) MINUTE
FROM seq
JOIN tmp_app a ON a.rn = 1 + (n * 13) % 200000
JOIN tmp_worker w ON w.k = 1 + n % 49000
WHERE n <= 500000 - @soon;

ANALYZE TABLE member, job_post, job_post_date, job_application, job_application_date,
    work_schedule, settlement, review, notification, seeker_post, seeker_post_date, job_offer,
    job_offer_date;
