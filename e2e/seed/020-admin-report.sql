SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES
    ('e2e-seed-pending-poster@example.com', @pw, '시드구인자', '010-2000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-reporter@example.com', @pw, '제보자시드', '010-2000-0002', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-target@example.com', @pw, '피신고자시드', '010-2000-0003', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @poster = (SELECT id FROM member WHERE email = 'e2e-seed-pending-poster@example.com');
SET @reporter = (SELECT id FROM member WHERE email = 'e2e-seed-reporter@example.com');
SET @target = (SELECT id FROM member WHERE email = 'e2e-seed-target@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time,
                      headcount, daily_wage, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@poster, '시드 검색 공고', '47', 'VEGETABLE', 'PACKING', '경북 안동시 시드로 2', '08:00:00',
        2, 90000, NULL, CURDATE() + INTERVAL 10 DAY, CURDATE() + INTERVAL 11 DAY,
        'OPEN', NOW(), NOW());
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date)
VALUES (@job, CURDATE() + INTERVAL 10 DAY), (@job, CURDATE() + INTERVAL 11 DAY);

INSERT INTO report (reporter_id, target_id, reason_type, content, status, created_at)
VALUES (@reporter, @target, 'ETC', '시드 신고 내용입니다.', 'RECEIVED', NOW());

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time,
                      headcount, daily_wage, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@poster, '내리지 않은 공고', '47', 'VEGETABLE', 'WEEDING', '경북 안동시 시드로 3', '08:00:00',
        2, 80000, NULL, CURDATE() + INTERVAL 12 DAY, CURDATE() + INTERVAL 12 DAY,
        'OPEN', NOW(), NOW());
SET @other_job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date) VALUES (@other_job, CURDATE() + INTERVAL 12 DAY);
