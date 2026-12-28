SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES
    ('e2e-seed-flow-poster@example.com', @pw, '시드구인자', '010-1000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-flow-worker@example.com', @pw, '시드작업자', '010-1000-0002', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @poster = (SELECT id FROM member WHERE email = 'e2e-seed-flow-poster@example.com');
SET @worker = (SELECT id FROM member WHERE email = 'e2e-seed-flow-worker@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time,
                      headcount, daily_wage, description, first_work_date, last_work_date,
                      status, completed_at, created_at, updated_at)
VALUES (@poster, '시드 완료 공고', '47', 'FRUIT', 'HARVEST', '경북 영주시 시드로 1', '08:00:00',
        1, 100000, NULL, CURDATE() - INTERVAL 3 DAY, CURDATE() - INTERVAL 3 DAY,
        'COMPLETED', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 2 DAY);
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date, accepted_count) VALUES (@job, CURDATE() - INTERVAL 3 DAY, 1);

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at, finished_at)
VALUES (@job, @worker, 'COMPLETED', NOW() - INTERVAL 9 DAY, NOW() - INTERVAL 8 DAY, NOW() - INTERVAL 8 DAY,
        NOW() - INTERVAL 2 DAY);
SET @app = LAST_INSERT_ID();

INSERT INTO job_application_date (application_id, work_date) VALUES (@app, CURDATE() - INTERVAL 3 DAY);

INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at, checked_by, checkin_code)
VALUES (@app, @worker, CURDATE() - INTERVAL 3 DAY, 'ATTENDED', NOW() - INTERVAL 2 DAY, 'POSTER',
        LPAD(FLOOR(RAND() * 1000000), 6, '0'));

INSERT INTO settlement (application_id, poster_id, worker_id, daily_wage, work_days, amount, status, created_at)
VALUES (@app, @poster, @worker, 100000, 1, 100000, 'UNPAID', NOW() - INTERVAL 2 DAY);

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time,
                      headcount, daily_wage, work_detail, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@poster, '다시 부르기 모집 공고', '47', 'FRUIT', 'HARVEST', '경북 영주시 다시로 1', '08:00:00',
        1, 100000, '사과 수확', NULL, CURDATE() + INTERVAL 15 DAY, CURDATE() + INTERVAL 16 DAY,
        'OPEN', NOW(), NOW());
SET @favorite_job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date) VALUES
    (@favorite_job, CURDATE() + INTERVAL 15 DAY),
    (@favorite_job, CURDATE() + INTERVAL 16 DAY);
