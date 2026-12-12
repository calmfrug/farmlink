SET @app_w1 = (SELECT id FROM job_application WHERE job_post_id = @job_open AND applicant_id = @w1);
SET @app_w2 = (SELECT id FROM job_application WHERE job_post_id = @job_open AND applicant_id = @w2);
SET @app_w3 = (SELECT id FROM job_application WHERE job_post_id = @job_open AND applicant_id = @w3);

INSERT INTO notification
    (member_id, type, message, job_post_id, application_id, read_at, created_at)
VALUES
    (@p1, 'APPLICATION_RECEIVED', '"사과 수확 일손 구합니다" 공고에 새 지원이 들어왔습니다.',
     @job_open, @app_w1, NULL, @now - INTERVAL 1 DAY),
    (@p1, 'QUESTION_RECEIVED', '"사과 수확 일손 구합니다" 공고에 새 문의가 들어왔습니다.',
     @job_open, NULL, NULL, @now - INTERVAL 6 HOUR),
    (@p1, 'APPLICATION_RECEIVED', '"사과 수확 일손 구합니다" 공고에 새 지원이 들어왔습니다.',
     @job_open, @app_w2, @now - INTERVAL 1 DAY, @now - INTERVAL 2 DAY),
    (@w2, 'APPLICATION_ACCEPTED',
     '"사과 수확 일손 구합니다" 공고 지원이 수락되었습니다. 내 지원에서 구인자 연락처를 확인하세요.',
     @job_open, @app_w2, @now - INTERVAL 20 HOUR, @now - INTERVAL 1 DAY),
    (@w3, 'APPLICATION_REJECTED', '"사과 수확 일손 구합니다" 공고 지원이 거절되었습니다.',
     @job_open, @app_w3, NULL, @now - INTERVAL 1 DAY);
