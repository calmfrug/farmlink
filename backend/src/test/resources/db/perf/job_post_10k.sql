SET SESSION cte_max_recursion_depth = 10000;

INSERT INTO member (email, password, name, member_type, status, grade_code, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 1000)
SELECT CONCAT('perf-poster', n, '@perf.local'), 'not-a-login-hash', CONCAT('성능구인자', n),
       'USER', 'ACTIVE', 'SPROUT', NOW(), NOW()
FROM seq;

INSERT INTO member (email, password, name, member_type, status, grade_code, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 4000)
SELECT CONCAT('perf-worker', n, '@perf.local'), 'not-a-login-hash', CONCAT('성능작업자', n),
       'USER', 'ACTIVE', 'SPROUT', NOW(), NOW()
FROM seq;

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude,
     start_time, headcount, daily_wage, description, work_detail, first_work_date, last_work_date, status,
     completed_at, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 10000),
     post AS (
         SELECT n,
                CASE
                    WHEN n % 10 < 6 THEN 'OPEN'
                    WHEN n % 10 = 6 THEN 'CLOSED'
                    WHEN n % 10 = 7 THEN 'COMPLETED'
                    WHEN n % 10 = 8 THEN 'HIDDEN'
                    WHEN n % 20 = 9 THEN 'CANCELED'
                    ELSE 'HIDDEN'
                END AS status
         FROM seq)
SELECT (SELECT MIN(id) FROM member WHERE email LIKE 'perf-poster%') + n % 1000,
       CONCAT(CASE WHEN n % 500 = 0 THEN '급구 ' ELSE '' END, '성능 확인 공고 ', n),
       ELT(n % 17 + 1, '11', '26', '27', '28', '29', '30', '31', '36', '41', '51', '43', '44',
           '52', '46', '47', '48', '50'),
       ELT(n % 6 + 1, 'FRUIT', 'VEGETABLE', 'GRAIN', 'SPECIAL', 'LIVESTOCK', 'ETC'),
       ELT(n % 10 + 1, 'HARVEST', 'SOW_PLANT', 'THINNING', 'WEEDING', 'PACKING', 'PEST_CONTROL',
           'MACHINE', 'LIVESTOCK_CARE', 'FACILITY', 'ETC'),
       '성능 확인용 주소',
       CASE WHEN n % 10 = 0 THEN NULL ELSE ROUND(33.0 + RAND() * 5.7, 6) END,
       CASE WHEN n % 10 = 0 THEN NULL ELSE ROUND(124.5 + RAND() * 7.5, 6) END,
       '08:00:00',
       n % 10 + 1, 100000 + (n % 50) * 1000,
       CONCAT(ELT(n % 5 + 1, '사과 수확', '배추 정식', '고추 방제', '포도 봉지 씌우기', '딸기 하우스 정리'),
              ' 일손을 구합니다',
              CASE WHEN n % 250 = 0 THEN ' 드론방제 경험자 우대' ELSE '' END),
       CASE WHEN n % 3 = 0 THEN CONCAT('세부 작업 ', n) END,
       CASE WHEN status IN ('CLOSED', 'COMPLETED') THEN CURDATE() - INTERVAL (n % 60 + 3) DAY
            ELSE CURDATE() + INTERVAL (n % 60 + 1) DAY END,
       CASE WHEN status IN ('CLOSED', 'COMPLETED') THEN CURDATE() - INTERVAL (n % 60 + 3 - n % 3) DAY
            ELSE CURDATE() + INTERVAL (n % 60 + 1 + n % 3) DAY END,
       status,
       CASE WHEN status = 'COMPLETED' THEN NOW() - INTERVAL (n % 60) DAY END,
       NOW() - INTERVAL (10000 - n) MINUTE,
       NOW() - INTERVAL (10000 - n) MINUTE
FROM post;

INSERT INTO job_post_date (job_post_id, work_date)
SELECT id, first_work_date FROM job_post;

ANALYZE TABLE member, job_post, job_post_date;
