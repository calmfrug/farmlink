UPDATE job_post
SET first_work_date = first_work_date - INTERVAL 1 DAY,
    last_work_date = last_work_date - INTERVAL 1 DAY
WHERE title LIKE '진행 중 공고 %' AND id % 4 = 0;

UPDATE job_post
SET first_work_date = CURDATE() - INTERVAL 1 DAY,
    last_work_date = GREATEST(last_work_date, CURDATE())
WHERE status = 'OPEN' AND id % 36 = 0;

ANALYZE TABLE job_post;
