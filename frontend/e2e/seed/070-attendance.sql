SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES
    ('e2e-seed-attendance-poster@example.com', @pw, '출근구인자', '010-7000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-attendance-worker@example.com', @pw, '출근작업자', '010-7000-0002', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @poster = (SELECT id FROM member WHERE email = 'e2e-seed-attendance-poster@example.com');
SET @worker = (SELECT id FROM member WHERE email = 'e2e-seed-attendance-worker@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
                      headcount, daily_wage, work_detail, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@poster, '오늘 출근 공고', '47', 'FRUIT', 'HARVEST', '경북 영주시 출근로 1', 36.805700, 128.624000, '00:00:00',
        1, 100000, '사과 수확', NULL, CURDATE(), CURDATE(),
        'CLOSED', NOW() - INTERVAL 5 DAY, NOW());
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date, accepted_count) VALUES (@job, CURDATE(), 1);

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at)
VALUES (@job, @worker, 'ACCEPTED', NOW() - INTERVAL 4 DAY, NOW() - INTERVAL 3 DAY, NOW() - INTERVAL 3 DAY);
SET @app = LAST_INSERT_ID();

INSERT INTO job_application_date (application_id, work_date) VALUES (@app, CURDATE());

INSERT INTO work_schedule (application_id, worker_id, work_date, checkin_code)
VALUES (@app, @worker, CURDATE(), LPAD(FLOOR(RAND() * 1000000), 6, '0'));
