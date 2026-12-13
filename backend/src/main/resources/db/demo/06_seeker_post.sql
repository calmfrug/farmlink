INSERT INTO seeker_post
    (member_id, title, region_code, work_type_code, desired_wage, intro, first_available_date,
     last_available_date, status, created_at, updated_at)
VALUES
    (@w1, '주말 사과 수확 일 찾아요', '47', 'HARVEST', 120000, '사과 수확을 세 철 해 봤어요.',
     @today + INTERVAL 6 DAY, @today + INTERVAL 7 DAY, 'OPEN',
     @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY);
SET @seeker_w1 = LAST_INSERT_ID();

INSERT INTO seeker_post
    (member_id, title, region_code, work_type_code, desired_wage, intro, first_available_date,
     last_available_date, status, created_at, updated_at)
VALUES
    (@w4, '평일 선별·포장 가능해요', '46', 'PACKING', 100000, NULL,
     @today + INTERVAL 3 DAY, @today + INTERVAL 5 DAY, 'OPEN',
     @now - INTERVAL 1 DAY, @now - INTERVAL 1 DAY);
SET @seeker_w4 = LAST_INSERT_ID();

INSERT INTO seeker_post
    (member_id, title, region_code, work_type_code, desired_wage, intro, first_available_date,
     last_available_date, status, created_at, updated_at)
VALUES
    (@w5, '어떤 작업이든 할 수 있어요', '44', NULL, 110000, '처음이지만 체력에 자신 있어요.',
     @today + INTERVAL 10 DAY, @today + INTERVAL 10 DAY, 'OPEN',
     @now - INTERVAL 5 HOUR, @now - INTERVAL 5 HOUR);
SET @seeker_w5 = LAST_INSERT_ID();

INSERT INTO seeker_post_date (seeker_post_id, available_date)
SELECT id, first_available_date + INTERVAL d.n DAY
FROM seeker_post
JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2) d
  ON first_available_date + INTERVAL d.n DAY <= last_available_date
WHERE id IN (@seeker_w1, @seeker_w4, @seeker_w5);
