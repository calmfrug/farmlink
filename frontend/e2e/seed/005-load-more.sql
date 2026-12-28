SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES ('e2e-seed-load-more@example.com', @pw, '여러공고구인자', '010-5000-0001', '50', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @poster = (SELECT id FROM member WHERE email = 'e2e-seed-load-more@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time,
                      headcount, daily_wage, work_detail, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 45)
SELECT @poster, CONCAT('더보기 공고 ', LPAD(n, 2, '0')), '50', 'FRUIT', 'HARVEST', '제주 서귀포시 감귤로 1', '08:00:00',
       1, 100000, '감귤 수확', NULL, CURDATE() + INTERVAL 60 DAY, CURDATE() + INTERVAL 60 DAY,
       'OPEN', NOW() - INTERVAL 1 DAY - INTERVAL n DIV 10 HOUR, NOW()
FROM seq;

INSERT INTO job_post_date (job_post_id, work_date)
SELECT id, first_work_date FROM job_post WHERE poster_id = @poster;
