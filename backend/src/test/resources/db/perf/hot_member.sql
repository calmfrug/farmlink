INSERT INTO member (email, password, name, member_type, status, grade_code, created_at, updated_at)
VALUES ('perf-hot-poster@perf.local', 'not-a-login-hash', '평가많은구인자', 'USER', 'ACTIVE', 'SPROUT',
        NOW() - INTERVAL 400 DAY, NOW()),
       ('perf-hot-worker@perf.local', 'not-a-login-hash', '평가많은작업자', 'USER', 'ACTIVE', 'SPROUT',
        NOW() - INTERVAL 400 DAY, NOW());
SET @hot_poster = (SELECT id FROM member WHERE email = 'perf-hot-poster@perf.local');
SET @hot_worker = (SELECT id FROM member WHERE email = 'perf-hot-worker@perf.local');

CREATE TEMPORARY TABLE tmp_hot_post (id BIGINT PRIMARY KEY);
INSERT INTO tmp_hot_post
SELECT id FROM job_post WHERE title LIKE '지난 공고 %' ORDER BY id LIMIT 300;

UPDATE job_post j JOIN tmp_hot_post t ON t.id = j.id SET j.poster_id = @hot_poster;
UPDATE settlement s
JOIN job_application a ON a.id = s.application_id
JOIN tmp_hot_post t ON t.id = a.job_post_id
SET s.poster_id = @hot_poster;
UPDATE attendance_dispute d
JOIN job_application a ON a.id = d.application_id
JOIN tmp_hot_post t ON t.id = a.job_post_id
SET d.poster_id = @hot_poster;
UPDATE review r
JOIN job_application a ON a.id = r.application_id
JOIN tmp_hot_post t ON t.id = a.job_post_id
SET r.reviewee_id = IF(r.reviewer_id = a.applicant_id, @hot_poster, r.reviewee_id),
    r.reviewer_id = IF(r.reviewer_id = a.applicant_id, r.reviewer_id, @hot_poster);

CREATE TEMPORARY TABLE tmp_hot_application (id BIGINT PRIMARY KEY, worker_id BIGINT NOT NULL);
INSERT INTO tmp_hot_application
SELECT a.id, a.applicant_id
FROM job_application a
JOIN (
    SELECT MIN(x.id) AS id
    FROM job_application x
    JOIN job_post j ON j.id = x.job_post_id
    LEFT JOIN tmp_hot_post t ON t.id = j.id
    WHERE x.status = 'COMPLETED' AND t.id IS NULL AND j.title LIKE '지난 공고 %'
      AND EXISTS (SELECT 1 FROM review r WHERE r.application_id = x.id)
    GROUP BY j.first_work_date
    ORDER BY j.first_work_date DESC
    LIMIT 200
) picked ON picked.id = a.id;

UPDATE review r
JOIN tmp_hot_application t ON t.id = r.application_id
SET r.reviewee_id = IF(r.reviewee_id = t.worker_id, @hot_worker, r.reviewee_id),
    r.reviewer_id = IF(r.reviewer_id = t.worker_id, @hot_worker, r.reviewer_id);
UPDATE settlement s JOIN tmp_hot_application t ON t.id = s.application_id SET s.worker_id = @hot_worker;
UPDATE work_schedule w JOIN tmp_hot_application t ON t.id = w.application_id SET w.worker_id = @hot_worker;
UPDATE attendance_dispute d JOIN tmp_hot_application t ON t.id = d.application_id SET d.worker_id = @hot_worker;
UPDATE job_application a JOIN tmp_hot_application t ON t.id = a.id SET a.applicant_id = @hot_worker;

ANALYZE TABLE member, job_post, job_application, work_schedule, settlement, review, attendance_dispute;
