INSERT INTO job_question (job_post_id, asker_id, content, answer, answered_at, created_at)
VALUES (@job_open, @w3, '작업 장소 근처에 주차할 곳이 있나요?', '네, 과수원 입구 공터에 주차하시면 됩니다.',
        @now - INTERVAL 1 DAY, @now - INTERVAL 2 DAY);

INSERT INTO job_question (job_post_id, asker_id, content, created_at)
VALUES (@job_open, @w4, '처음 해 보는데 지원해도 괜찮을까요?', @now - INTERVAL 6 HOUR);

INSERT INTO job_question (job_post_id, asker_id, content, created_at)
VALUES (@job_open2, @w1, '작업복은 따로 챙겨 가야 하나요?', @now - INTERVAL 12 HOUR);
