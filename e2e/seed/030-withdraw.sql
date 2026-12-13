SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES ('e2e-seed-owner@example.com', @pw, '공고보유회원', '010-3000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @owner = (SELECT id FROM member WHERE email = 'e2e-seed-owner@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time, end_time,
                      headcount, accepted_count, daily_wage, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@owner, '시드 모집 중 공고', '47', 'ONION', 'WEEDING', '경북 의성군 시드로 3', '08:00:00', '17:00:00',
        2, 0, 80000, NULL, CURDATE() + INTERVAL 12 DAY, CURDATE() + INTERVAL 12 DAY,
        'OPEN', NOW(), NOW());
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date) VALUES (@job, CURDATE() + INTERVAL 12 DAY);
