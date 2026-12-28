SET @pw = '$2y$10$PbvCZrzSNs7wJOgU4vro0.bAxyDHaVAwo3XLQQWPnms9bopuPv5ci';

INSERT INTO member (email, password, name, phone, region_code, member_type, status, grade_code, created_at, updated_at, terms_agreed_at, privacy_agreed_at)
VALUES
    ('e2e-seed-session-writer@example.com', @pw, '시드작성자', '010-6000-0001', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW()),
    ('e2e-seed-session-other@example.com', @pw, '시드다른회원', '010-6000-0002', '47', 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW(), NOW(), NOW());

SET @writer = (SELECT id FROM member WHERE email = 'e2e-seed-session-writer@example.com');
SET @other = (SELECT id FROM member WHERE email = 'e2e-seed-session-other@example.com');

INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time,
                      headcount, daily_wage, description, first_work_date, last_work_date,
                      status, created_at, updated_at)
VALUES (@writer, '오프라인 수락 공고', '47', 'FRUIT', 'HARVEST', '경북 영주시 시드로 6', '08:00:00',
        1, 100000, NULL, CURDATE() + INTERVAL 25 DAY, CURDATE() + INTERVAL 25 DAY,
        'OPEN', NOW(), NOW());
SET @job = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date, accepted_count) VALUES (@job, CURDATE() + INTERVAL 25 DAY, 0);

INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)
VALUES (@job, @other, 'APPLIED', NOW());

INSERT INTO job_application_date (application_id, work_date)
VALUES (LAST_INSERT_ID(), CURDATE() + INTERVAL 25 DAY);
