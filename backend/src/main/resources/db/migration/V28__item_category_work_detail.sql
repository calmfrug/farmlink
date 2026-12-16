ALTER TABLE job_post ADD COLUMN work_detail VARCHAR(30) NULL AFTER description;

INSERT INTO common_code (group_code, code, code_name, sort_order) VALUES
    ('CROP', 'FRUIT', '과수', 1),
    ('CROP', 'VEGETABLE', '채소', 2),
    ('CROP', 'GRAIN', '식량작물', 3),
    ('CROP', 'SPECIAL', '특용작물', 4),
    ('CROP', 'LIVESTOCK', '축산', 5),
    ('WORK_TYPE', 'PEST_CONTROL', '방제', 6),
    ('WORK_TYPE', 'MACHINE', '농기계·드론 작업', 7),
    ('WORK_TYPE', 'LIVESTOCK_CARE', '가축 관리', 8),
    ('WORK_TYPE', 'FACILITY', '시설 작업', 9);

UPDATE job_post j
JOIN common_code c ON c.group_code = 'CROP' AND c.code = j.crop_code
SET j.work_detail = c.code_name
WHERE j.crop_code IN ('APPLE', 'PEAR', 'TANGERINE', 'STRAWBERRY', 'PEPPER', 'CABBAGE', 'GARLIC',
                      'ONION', 'RICE');

UPDATE job_post
SET crop_code = CASE
    WHEN crop_code IN ('APPLE', 'PEAR', 'TANGERINE') THEN 'FRUIT'
    WHEN crop_code IN ('STRAWBERRY', 'PEPPER', 'CABBAGE', 'GARLIC', 'ONION') THEN 'VEGETABLE'
    ELSE 'GRAIN'
END
WHERE crop_code IN ('APPLE', 'PEAR', 'TANGERINE', 'STRAWBERRY', 'PEPPER', 'CABBAGE', 'GARLIC',
                    'ONION', 'RICE');

UPDATE common_code
SET use_yn = 'N'
WHERE group_code = 'CROP'
  AND code IN ('APPLE', 'PEAR', 'TANGERINE', 'STRAWBERRY', 'PEPPER', 'CABBAGE', 'GARLIC', 'ONION',
               'RICE');

UPDATE common_code_group SET group_name = '품목' WHERE group_code = 'CROP';

UPDATE common_code SET sort_order = 6 WHERE group_code = 'CROP' AND code = 'ETC';
UPDATE common_code SET sort_order = 10 WHERE group_code = 'WORK_TYPE' AND code = 'ETC';
