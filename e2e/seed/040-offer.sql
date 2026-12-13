SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES
    ('e2e-seed-offer-poster@example.com', @pw, '제안구인자', '010-4000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-offer-seeker@example.com', @pw, '제안구직자', '010-4000-0002', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @poster = (SELECT id FROM member WHERE email = 'e2e-seed-offer-poster@example.com');
SET @seeker = (SELECT id FROM member WHERE email = 'e2e-seed-offer-seeker@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time, end_time,
                      headcount, accepted_count, daily_wage, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@poster, '제안용 모집 공고', '47', 'APPLE', 'HARVEST', '경북 영주시 제안로 1', '08:00:00', '17:00:00',
        1, 0, 100000, NULL, CURDATE() + INTERVAL 20 DAY, CURDATE() + INTERVAL 20 DAY,
        'OPEN', NOW(), NOW());
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date) VALUES (@job, CURDATE() + INTERVAL 20 DAY);

INSERT INTO seeker_post (member_id, title, region_code, work_type_code, desired_wage, intro,
                         first_available_date, last_available_date, status, created_at, updated_at)
VALUES (@seeker, '제안받을 구직 글', '47', 'HARVEST', 100000, NULL,
        CURDATE() + INTERVAL 20 DAY, CURDATE() + INTERVAL 20 DAY, 'OPEN', NOW(), NOW());
SET @post = LAST_INSERT_ID();

INSERT INTO seeker_post_date (seeker_post_id, available_date) VALUES (@post, CURDATE() + INTERVAL 20 DAY);
