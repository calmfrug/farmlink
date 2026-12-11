INSERT INTO report (reporter_id, target_id, job_post_id, reason_type, content, status, created_at)
VALUES (@w4, @p3, @job_canceled, 'ETC', '공고 취소 안내가 늦었습니다.', 'RECEIVED', @now - INTERVAL 1 DAY);

INSERT INTO report
    (reporter_id, target_id, job_post_id, reason_type, content, status, admin_id, admin_comment,
     created_at, processed_at)
VALUES (@w3, @p1, @job_open, 'ETC', '거절 사유가 불친절했습니다.', 'DISMISSED', @demo_admin_id,
        '정상적인 거절로 판단합니다.', @now - INTERVAL 1 DAY, @now - INTERVAL 12 HOUR);

INSERT INTO report
    (reporter_id, target_id, job_post_id, application_id, reason_type, content, status, admin_id,
     admin_comment, created_at, processed_at)
VALUES (@p1, @w5, @job_completed, @app_no_show, 'NO_SHOW', '연락 없이 작업일에 오지 않았습니다.',
        'ACCEPTED', @demo_admin_id, '노쇼 이력을 확인했습니다.', @finished, @finished + INTERVAL 1 DAY);
SET @report_accepted = LAST_INSERT_ID();

INSERT INTO member_block (member_low_id, member_high_id, report_id, reason, blocked_by, created_at)
VALUES (LEAST(@p1, @w5), GREATEST(@p1, @w5), @report_accepted, '노쇼 이력을 확인했습니다.',
        @demo_admin_id, @finished + INTERVAL 1 DAY);

UPDATE report SET block_id = LAST_INSERT_ID() WHERE id = @report_accepted;

SET @locked_until = @today + INTERVAL 30 DAY;

INSERT INTO grade_history
    (member_id, before_grade, after_grade, change_type, reason, locked_until, changed_by, created_at)
VALUES (@w1, 'SPROUT', 'SPROUT', 'MANUAL', '시연용 등급 고정', @locked_until, @demo_admin_id,
        @now - INTERVAL 1 DAY);

UPDATE member
SET grade_code = 'SPROUT', grade_locked_until = @locked_until, updated_at = @now - INTERVAL 1 DAY
WHERE id = @w1;

INSERT INTO member_history (member_id, admin_id, action, changes, reason, created_at)
VALUES (@w1, @demo_admin_id, 'GRADE',
        JSON_OBJECT('gradeCode', JSON_OBJECT('before', 'SPROUT', 'after', 'SPROUT'),
                    'lockedUntil', JSON_OBJECT('before', NULL,
                                               'after', DATE_FORMAT(@locked_until, '%Y-%m-%d'))),
        '시연용 등급 고정', @now - INTERVAL 1 DAY);
