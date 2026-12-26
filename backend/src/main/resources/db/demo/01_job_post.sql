SET @p1 = (SELECT id FROM member WHERE email = 'poster1@demo.local');
SET @p2 = (SELECT id FROM member WHERE email = 'poster2@demo.local');
SET @p3 = (SELECT id FROM member WHERE email = 'poster3@demo.local');

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     end_time, rest_minutes, headcount, daily_wage, description, work_detail, first_work_date, last_work_date, status,
     created_at, updated_at)
VALUES
    (@p1, '사과 수확 일손 구합니다', '47', 'FRUIT', 'HARVEST', '경북 데모군 사과길 1', 36.568700, 128.729800, '08:00',
     '17:00', 60, 3, 120000, '점심 제공. 장갑은 준비해 드립니다.', '사과 수확', @today + INTERVAL 5 DAY, @today + INTERVAL 7 DAY,
     'OPEN', @now - INTERVAL 3 DAY, @now - INTERVAL 1 DAY);
SET @job_open = LAST_INSERT_ID();

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     end_time, rest_minutes, headcount, daily_wage, hourly_wage, description, work_detail, first_work_date, last_work_date, status,
     created_at, updated_at)
VALUES
    (@p3, '양파 선별 작업자 모집', '46', 'VEGETABLE', 'PACKING', '전남 데모군 양파로 7', 34.811200, 126.392200, '09:00',
     '14:00', 30, 4, 54000, 12000, '실내 선별장 작업입니다.', NULL, @today + INTERVAL 3 DAY, @today + INTERVAL 4 DAY,
     'OPEN', @now - INTERVAL 1 DAY, @now - INTERVAL 1 DAY);
SET @job_open2 = LAST_INSERT_ID();

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     end_time, rest_minutes, headcount, daily_wage, hourly_wage, description, work_detail, first_work_date, last_work_date, status,
     created_at, updated_at)
VALUES
    (@p1, '소 백신접종 도와주실 분', '11', 'LIVESTOCK', 'LIVESTOCK_CARE', '서울 데모구 배밭길 3', 37.556000, 126.940000, '08:00',
     '12:00', 0, 2, 60000, 15000, NULL, '소 백신접종', @today + INTERVAL 10 DAY, @today + INTERVAL 11 DAY,
     'OPEN', @now - INTERVAL 2 HOUR, @now - INTERVAL 2 HOUR);
SET @job_open3 = LAST_INSERT_ID();

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     headcount, daily_wage, description, work_detail, first_work_date, last_work_date, status,
     hidden_reason, hidden_at, hidden_by, created_at, updated_at)
VALUES
    (@p2, '딸기 포장 작업', '44', 'VEGETABLE', 'PACKING', '충남 데모군', 36.600800, 126.660100, '09:00',
     2, 100000, NULL, '딸기 선별', @today + INTERVAL 8 DAY, @today + INTERVAL 8 DAY,
     'HIDDEN', '작업 장소 주소를 자세히 적어 주세요.', @now - INTERVAL 1 DAY, @demo_admin_id,
     @now - INTERVAL 2 DAY,
     @now - INTERVAL 1 DAY);
SET @job_hidden = LAST_INSERT_ID();

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     end_time, rest_minutes, headcount, daily_wage, description, work_detail, first_work_date, last_work_date, status,
     created_at, updated_at)
VALUES
    (@p2, '고추 수확 1명 구합니다', '44', 'VEGETABLE', 'HARVEST', '충남 데모군 고추길 5', 36.605200, 126.712300, '07:00',
     '16:00', 60, 1, 130000, NULL, NULL, @today + INTERVAL 12 DAY, @today + INTERVAL 13 DAY,
     'CLOSED', @now - INTERVAL 4 DAY, @now - INTERVAL 2 DAY);
SET @job_closed = LAST_INSERT_ID();

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     headcount, daily_wage, description, work_detail, first_work_date, last_work_date, status,
     completed_at, created_at, updated_at)
VALUES
    (@p1, '감귤 수확 마무리 작업', '50', 'FRUIT', 'HARVEST', '제주 데모읍 감귤로 9', 33.499600, 126.531200, '08:00',
     3, 120000, NULL, NULL, @today - INTERVAL 6 DAY, @today - INTERVAL 4 DAY,
     'COMPLETED', @today - INTERVAL 3 DAY + INTERVAL 10 MINUTE, @now - INTERVAL 20 DAY,
     @today - INTERVAL 3 DAY + INTERVAL 10 MINUTE);
SET @job_completed = LAST_INSERT_ID();

INSERT INTO job_post
    (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude, start_time,
     headcount, daily_wage, description, work_detail, first_work_date, last_work_date, status,
     cancel_reason, created_at, updated_at)
VALUES
    (@p3, '마늘 파종 인력 모집', '48', 'VEGETABLE', 'SOW_PLANT', '경남 데모군 마늘길 2', 35.227100, 128.681100, '08:00',
     2, 110000, NULL, NULL, @today + INTERVAL 15 DAY, @today + INTERVAL 15 DAY,
     'CANCELED', '날씨 때문에 작업을 미룹니다.', @now - INTERVAL 5 DAY, @now - INTERVAL 1 DAY);
SET @job_canceled = LAST_INSERT_ID();

INSERT INTO job_post_date (job_post_id, work_date)
SELECT id, first_work_date + INTERVAL d.n DAY
FROM job_post
JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2) d
  ON first_work_date + INTERVAL d.n DAY <= last_work_date
WHERE id IN (@job_open, @job_open2, @job_open3, @job_hidden, @job_closed, @job_completed,
             @job_canceled);
