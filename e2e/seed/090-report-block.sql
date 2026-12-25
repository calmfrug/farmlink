SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES
    ('e2e-seed-block-poster@example.com', @pw, '차단구인자', '010-9000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-block-worker@example.com', @pw, '차단작업자', '010-9000-0002', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @poster = (SELECT id FROM member WHERE email = 'e2e-seed-block-poster@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
                      headcount, daily_wage, work_detail, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@poster, '차단할 구인자 공고', '47', 'FRUIT', 'HARVEST', '경북 영주시 차단로 1', 36.805700, 128.624000, '08:00:00',
        1, 100000, '사과 수확', NULL, CURDATE() + INTERVAL 10 DAY, CURDATE() + INTERVAL 10 DAY,
        'OPEN', NOW(), NOW());
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date) VALUES (@job, CURDATE() + INTERVAL 10 DAY);
