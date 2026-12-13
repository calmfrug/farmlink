INSERT INTO job_offer
    (job_post_id, seeker_post_id, poster_id, worker_id, status, message, offered_at)
VALUES
    (@job_open2, @seeker_w4, @p3, @w4, 'OFFERED', '선별 작업이 잘 맞을 것 같아요. 함께 일해 주세요.',
     @now - INTERVAL 3 HOUR);
