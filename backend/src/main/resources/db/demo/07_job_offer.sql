INSERT INTO job_offer
    (job_post_id, seeker_post_id, poster_id, worker_id, status, message, offered_at, responded_at)
VALUES
    (@job_open2, @seeker_w4, @p3, @w4, 'OFFERED', '선별 작업이 잘 맞을 것 같아요. 함께 일해 주세요.',
     @now - INTERVAL 3 HOUR, NULL),
    (@job_open2, @seeker_w5, @p3, @w5, 'DECLINED', '선별 작업을 부탁드려요.',
     @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR);

INSERT INTO job_offer_date (offer_id, work_date)
SELECT o.id, d.work_date
FROM job_offer o
JOIN job_post_date d ON d.job_post_id = o.job_post_id;
